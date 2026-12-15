package io.github.mangi.eta.agent.mcp.rea

import android.content.Context
import io.github.mangi.eta.agent.mcp.McpStdioClient
import io.github.mangi.eta.agent.mcp.McpStdioException
import io.github.mangi.eta.agent.terminal.ShellProcessSupervisor
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.linux.InstallerShellRunner
import io.github.mangi.eta.agent.terminal.linux.ManagedLinuxTool
import io.github.mangi.eta.agent.terminal.linux.PinnedLinuxToolInstaller
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray

internal class ReaNotReadyException(val code: String, override val message: String) : IOException(message)

/**
 * 内置 REA 的进程管理器：懒启动、单例复用、空闲回收。
 *
 * REA 以 stdio MCP 方式运行在当前 Linux 环境中，工具目录在进程启动时读取一次并缓存。
 */
internal object ReaRuntimeManager {
    private const val IDLE_SHUTDOWN_MS = 10 * 60 * 1000L
    private const val NODE_CHECK_TTL_MS = 10 * 60 * 1000L
    private val RETRYABLE_EXIT_CODES = setOf("MCP_STDIO_CLOSED", "MCP_STDIO_FAILED")

    data class Status(
        val linuxReady: Boolean,
        val runtimeVersion: String?,
        val nodeReady: Boolean,
        val running: Boolean,
    )

    private val mutex = Mutex()
    private var client: McpStdioClient? = null
    private var clientJadxEnabled: Boolean = false
    private var cachedTools: JSONArray? = null

    @Volatile
    private var lastUsedAt: Long = 0L

    private var supervisor: ShellProcessSupervisor? = null
    private var nodeCheckRootfs: String? = null
    private var nodeCheckAt: Long = 0L

    fun status(context: Context): Status {
        val executionContext = runCatching { TerminalExecutionContext.capture(context) }.getOrNull()
        val rootfs = executionContext?.linuxRootfsPath?.let(::File)
        return Status(
            linuxReady = executionContext?.linuxReady == true,
            runtimeVersion = rootfs?.let(ReaRuntimeInstaller::installedVersion),
            nodeReady = rootfs?.let(::nodeAvailable) == true,
            running = client != null,
        )
    }

    /** 供设置页“安装/更新”使用：只准备文件与环境，不启动 MCP 进程。 */
    suspend fun prepare(context: Context): Status {
        val executionContext = captureContext(context)
        val rootfs = requireRootfs(executionContext)
        ReaRuntimeInstaller.install(context, rootfs, force = true)
        ensureNode(context, executionContext, rootfs)
        return status(context)
    }

    suspend fun acquire(context: Context, androidTools: Boolean = false): McpStdioClient = mutex.withLock {
        val now = System.currentTimeMillis()
        if (client != null && now - lastUsedAt > IDLE_SHUTDOWN_MS) {
            AndroidAgentLogger.info("REA runtime idle shutdown")
            closeLocked()
        }
        val executionContext = captureContext(context)
        val rootfs = requireRootfs(executionContext)
        ReaRuntimeInstaller.install(context, rootfs)
        ensureNode(context, executionContext, rootfs)
        val jadxReady = if (androidTools) {
            ReaJadxProvider.ensure(context, rootfs) != null
        } else {
            ReaJadxProvider.installed(rootfs) != null
        }
        var current = client
        if (current != null && androidTools && jadxReady && !clientJadxEnabled) {
            closeLocked()
            current = null
        }
        if (current == null) {
            current = start(executionContext, rootfs, jadxReady)
            client = current
            clientJadxEnabled = jadxReady
            cachedTools = null
        }
        lastUsedAt = now
        current
    }

    suspend fun tools(context: Context, androidTools: Boolean = false): JSONArray {
        val current = acquire(context, androidTools)
        cachedTools?.let { return it }
        val listed = try {
            current.listTools()
        } catch (throwable: Throwable) {
            closeQuietly()
            if (throwable !is McpStdioException || throwable.code !in RETRYABLE_EXIT_CODES) throw throwable
            AndroidAgentLogger.warn("REA process exited while listing tools (${throwable.code}), restarting once")
            acquire(context, androidTools).listTools()
        }
        val tools = listed.optJSONArray("tools") ?: JSONArray()
        cachedTools = tools
        return tools
    }

    suspend fun callTool(
        context: Context,
        name: String,
        arguments: org.json.JSONObject,
        androidTools: Boolean,
    ): org.json.JSONObject {
        lastUsedAt = System.currentTimeMillis()
        return try {
            callToolOnce(context, name, arguments, androidTools)
        } catch (throwable: McpStdioException) {
            if (throwable.code !in RETRYABLE_EXIT_CODES) throw throwable
            AndroidAgentLogger.warn("REA process exited (${throwable.code}), restarting once")
            closeQuietly()
            callToolOnce(context, name, arguments, androidTools)
        }
    }

    private suspend fun callToolOnce(
        context: Context,
        name: String,
        arguments: org.json.JSONObject,
        androidTools: Boolean,
    ): org.json.JSONObject {
        val current = acquire(context, androidTools)
        lastUsedAt = System.currentTimeMillis()
        return runCatching { current.callTool(name, arguments) }
            .getOrElse { throwable ->
                if (throwable is McpStdioException && throwable.code != "MCP_STDIO_ERROR") {
                    closeQuietly()
                }
                throw throwable
            }
    }

    fun shutdown() {
        runCatching {
            kotlinx.coroutines.runBlocking { mutex.withLock { closeLocked() } }
        }
    }

    private fun closeQuietly() {
        runCatching {
            kotlinx.coroutines.runBlocking { mutex.withLock { closeLocked() } }
        }
    }

    private fun closeLocked() {
        client?.let { runCatching { it.close() } }
        client = null
        clientJadxEnabled = false
        cachedTools = null
        supervisor?.beginClosing()
        supervisor = null
    }

    private fun captureContext(context: Context): TerminalExecutionContext =
        runCatching { TerminalExecutionContext.capture(context) }.getOrElse {
            throw ReaNotReadyException("LINUX_ENVIRONMENT_NOT_INSTALLED", "未检测到可用的 Linux 环境")
        }

    private fun requireRootfs(executionContext: TerminalExecutionContext): File {
        if (!executionContext.linuxReady) {
            throw ReaNotReadyException(
                "LINUX_ENVIRONMENT_NOT_INSTALLED",
                "未安装 Linux 环境。请先在「Linux 环境」中安装 Debian 或 Alpine，再使用 REA 分析。",
            )
        }
        return File(checkNotNull(executionContext.linuxRootfsPath))
    }

    private suspend fun ensureNode(
        context: Context,
        executionContext: TerminalExecutionContext,
        rootfs: File,
    ) {
        if (nodeAvailable(rootfs)) {
            val now = System.currentTimeMillis()
            if (nodeCheckRootfs == rootfs.absolutePath && now - nodeCheckAt < NODE_CHECK_TTL_MS) return
            val version = nodeVersion(executionContext)
            // 读不到版本时按可用处理，避免 PRoot 下探测失败反而阻断 REA。
            if (version == null || ReaNodeRequirement.supports(version)) {
                nodeCheckRootfs = rootfs.absolutePath
                nodeCheckAt = now
                return
            }
        }
        nodeCheckRootfs = null
        val distribution = executionContext.linuxEnvironment.linuxDistribution
        if (distribution == LinuxDistribution.DEBIAN) {
            val installed = runCatching {
                PinnedLinuxToolInstaller(context).install(ManagedLinuxTool.NODE, distribution, rootfs) { _, _ -> }
            }.getOrDefault(false)
            if (installed && nodeAvailable(rootfs)) {
                val installedVersion = nodeVersion(executionContext)
                if (installedVersion == null || ReaNodeRequirement.supports(installedVersion)) {
                    nodeCheckRootfs = rootfs.absolutePath
                    nodeCheckAt = System.currentTimeMillis()
                    return
                }
            }
        }
        throw ReaNotReadyException(
            "LINUX_NODE_UNSUPPORTED",
            "当前 Linux 环境的 Node.js 不满足 REA 6.10.1 的要求（需要 ^22.23.4、^24.22.1 或 >=26.12.1）。" +
                "请先在「Linux 环境」中安装或更新 Node.js 工具。",
        )
    }

    private fun nodeAvailable(rootfs: File): Boolean =
        listOf("usr/local/bin/node", "usr/bin/node").any { File(rootfs, it).canExecute() }

    private suspend fun nodeVersion(executionContext: TerminalExecutionContext): String? =
        runCatching {
            InstallerShellRunner.run(
                command = "node --version",
                timeoutSeconds = 15,
                environment = executionContext.linuxEnvironment,
                linuxRootfsPath = executionContext.linuxRootfsPath,
            )
        }.getOrNull()
            ?.takeIf { it.exitCode == 0 }
            ?.output
            ?.trim()
            ?.removePrefix("v")

    private fun start(
        executionContext: TerminalExecutionContext,
        rootfs: File,
        jadxReady: Boolean,
    ): McpStdioClient {
        val jadxPath = ReaJadxProvider.installed(rootfs)?.absolutePath
        val command = buildString {
            appendLine("set -e")
            appendLine("mkdir -p /opt/eta-rea/tmp")
            appendLine("export TMPDIR=/opt/eta-rea/tmp")
            if (jadxReady && jadxPath != null) {
                appendLine("export REA_JADX_MCP_JAR=${shellQuote(jadxPath)}")
            }
            appendLine(
                "if [ -x /usr/bin/javac ]; then " +
                    "rea_java=\"\$(readlink -f /usr/bin/javac)\"; " +
                    "export JAVA_HOME=\"\${rea_java%/bin/javac}\"; " +
                    "fi",
            )
            appendLine("cd /workspace")
            append("exec node /opt/eta-rea/runtime/scripts/rea.mjs mcp")
        }
        val activeSupervisor = ShellProcessSupervisor().also { supervisor = it }
        val process = activeSupervisor.startShellProcess(
            identity = executionContext.linuxIdentity,
            command = command,
            mergeStderr = false,
            environment = executionContext.linuxEnvironment,
            linuxRootfsPath = executionContext.linuxRootfsPath,
            linuxSharedMounts = executionContext.sharedMounts,
        ) ?: throw ReaNotReadyException(
            code = "REA_START_FAILED",
            message = "无法在 Linux 环境中启动 REA。请确认已授予 Root，或 PRoot 环境已就绪。",
        )
        val started = McpStdioClient(
            process = process,
            clientName = "Eta2",
            clientVersion = io.github.mangi.eta.BuildConfig.VERSION_NAME,
        )
        try {
            started.initialize()
        } catch (throwable: Throwable) {
            runCatching { started.close() }
            if (throwable is McpStdioException) {
                throw ReaNotReadyException("REA_START_FAILED", "REA 启动失败：${throwable.message}")
            }
            throw throwable
        }
        AndroidAgentLogger.info("REA runtime started version=${ReaRuntimeInstaller.VERSION}")
        return started
    }
}
