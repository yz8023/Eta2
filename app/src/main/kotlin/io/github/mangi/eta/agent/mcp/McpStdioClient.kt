package io.github.mangi.eta.agent.mcp

import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.json.JSONObject

internal class McpStdioException(val code: String, override val message: String) : IOException(message)

/**
 * 最小 MCP stdio 客户端：JSON-RPC 2.0 + 换行分帧。
 *
 * 进程由调用方提供（通常是 Linux 环境里的 node），这里只负责收发、超时和关闭。
 * 请求 id 与响应按 [ConcurrentHashMap] 匹配，通知直接丢弃。
 */
internal class McpStdioClient(
    private val process: Process,
    private val clientName: String,
    private val clientVersion: String,
    private val protocolVersion: String = DEFAULT_PROTOCOL_VERSION,
    private val requestTimeoutMillis: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    private val onStderr: (String) -> Unit = { line ->
        AndroidAgentLogger.debug { "MCP stdio stderr: $line" }
    },
) : AutoCloseable {
    private val writeLock = Any()
    private val stderrLock = Any()
    private val pending = ConcurrentHashMap<Long, CompletableFuture<JSONObject>>()
    private val requestCounter = AtomicLong()
    private val stderrTailLines = ArrayDeque<String>()
    private val writer: BufferedWriter

    @Volatile
    private var closed = false

    private val readerThreads: List<Thread>

    init {
        writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
        readerThreads = listOf(
            thread(name = "mcp-stdio-stdout", isDaemon = true) { drainStdout() },
            thread(name = "mcp-stdio-stderr", isDaemon = true) { drainStderr() },
            thread(name = "mcp-stdio-exit", isDaemon = true) { awaitExit() },
        )
    }

    fun initialize(): JSONObject {
        val params = JSONObject()
            .put("protocolVersion", protocolVersion)
            .put("capabilities", JSONObject())
            .put("clientInfo", JSONObject().put("name", clientName).put("version", clientVersion))
            .put(
                "_meta",
                JSONObject()
                    .put("io.modelcontextprotocol/protocolVersion", protocolVersion)
                    .put(
                        "io.modelcontextprotocol/clientInfo",
                        JSONObject().put("name", clientName).put("version", clientVersion),
                    )
                    .put("io.modelcontextprotocol/clientCapabilities", JSONObject()),
            )
        val result = request("initialize", params)
        sendNotification("notifications/initialized", JSONObject())
        return result
    }

    fun listTools(): JSONObject = request("tools/list", JSONObject())

    fun callTool(name: String, arguments: JSONObject): JSONObject =
        request("tools/call", JSONObject().put("name", name).put("arguments", arguments))

    fun ping(): JSONObject = request("ping", JSONObject())

    /** 进程最近输出的 stderr，用于在 REA 启动失败或崩溃时给出可定位的原因。 */
    fun stderrTail(): String = synchronized(stderrLock) { stderrTailLines.joinToString("\n") }

    private fun request(method: String, params: JSONObject): JSONObject {
        if (closed) throw McpStdioException("MCP_STDIO_CLOSED", "MCP 连接已关闭")
        val id = requestCounter.incrementAndGet()
        val future = CompletableFuture<JSONObject>()
        pending[id] = future
        val payload = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("method", method)
            .put("params", params)
        try {
            writeLine(payload.toString())
            return future.get(requestTimeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            pending.remove(id)
            runCatching { close() }
            throw McpStdioException("MCP_STDIO_TIMEOUT", "MCP 服务响应超时，请缩小分析目标或分步执行")
        } catch (error: java.util.concurrent.ExecutionException) {
            throw error.cause as? McpStdioException
                ?: McpStdioException("MCP_STDIO_FAILED", error.cause?.message ?: "MCP 调用失败")
        } finally {
            pending.remove(id)
        }
    }

    private fun sendNotification(method: String, params: JSONObject) {
        runCatching {
            writeLine(
                JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("method", method)
                    .put("params", params)
                    .toString(),
            )
        }
    }

    private fun writeLine(value: String) {
        synchronized(writeLock) {
            writer.write(value)
            writer.write("\n")
            writer.flush()
        }
    }

    private fun drainStdout() {
        runCatching {
            BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).useLines { lines ->
                lines.forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) return@forEach
                    val message = runCatching { JSONObject(trimmed) }.getOrNull() ?: return@forEach
                    if (message.has("id")) {
                        val id = message.optLong("id", -1)
                        val future = pending.remove(id) ?: return@forEach
                        message.optJSONObject("error")?.let { error ->
                            future.completeExceptionally(
                                McpStdioException(
                                    error.optString("code").ifBlank { "MCP_STDIO_ERROR" },
                                    error.optString("message").ifBlank { "MCP 服务返回错误" },
                                ),
                            )
                        } ?: future.complete(message.optJSONObject("result") ?: JSONObject())
                    }
                }
            }
        }.onFailure { failPending(it) }
        failPending(processExitedFailure())
    }

    private fun drainStderr() {
        runCatching {
            BufferedReader(InputStreamReader(process.errorStream, Charsets.UTF_8)).useLines { lines ->
                lines.forEach { line ->
                    if (line.isNotBlank()) {
                        recordStderr(line)
                        onStderr(line)
                    }
                }
            }
        }
    }

    private fun awaitExit() {
        runCatching { process.waitFor() }
        closed = true
        failPending(processExitedFailure())
    }

    private fun recordStderr(line: String) {
        synchronized(stderrLock) {
            stderrTailLines.addLast(line)
            while (stderrTailLines.size > MAX_STDERR_TAIL_LINES) stderrTailLines.removeFirst()
        }
    }

    private fun processExitedFailure(): IOException {
        val tail = stderrTail().trim()
        return IOException(
            if (tail.isEmpty()) {
                "MCP 服务进程已退出"
            } else {
                "MCP 服务进程已退出：${tail.take(MAX_STDERR_TAIL_CHARS)}"
            },
        )
    }

    private fun failPending(cause: Throwable) {
        pending.values.forEach { it.completeExceptionally(cause) }
        pending.clear()
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { writer.close() }
        runCatching { process.outputStream.close() }
        runCatching { process.destroy() }
        runCatching {
            if (process.waitFor(2, TimeUnit.SECONDS).not()) process.destroyForcibly()
        }
        failPending(IOException("MCP 连接已关闭"))
    }

    companion object {
        const val DEFAULT_PROTOCOL_VERSION = "2026-07-28"
        const val DEFAULT_REQUEST_TIMEOUT_MS = 180_000L
        private const val MAX_STDERR_TAIL_LINES = 40
        private const val MAX_STDERR_TAIL_CHARS = 2_000
    }
}
