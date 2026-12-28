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
            nodeReady = rootfs?.let { managedNodeVersion(it) != null || nodeAvailable(it) } == true,
            running = client != null,
        )
    }

    /** 供设置页“安装/更新”使用：只准备文件与环境，不启动 MCP 进程。 */
    suspend fun prepare(context: Context): Status {
        val executionContext = captureContext(context)
        val rootfs = requireRootfs(executionContext)
        ReaRuntimeInstaller.install(context, rootfs, checkForUpdates = true)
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
        if (ReaRuntimeInstaller.installedVersion(rootfs) == null) {
            throw ReaNotReadyException(
                "REA_RUNTIME_NOT_INSTALLED",
                "REA 运行时尚未安装。请到 MCP 设置的「REA 运行时」卡片点击「安装 / 更新」；运行时从 Eta2 GitHub 单独下载，不包含在 APK 中。",
            )
        }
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
        val now = System.currentTimeMillis()
        if (nodeCheckRootfs == rootfs.absolutePath && now - nodeCheckAt < NODE_CHECK_TTL_MS) return
        managedNodeVersion(rootfs)?.let { version ->
            if (ReaNodeRequirement.supports(version)) {
                cacheNodeCheck(rootfs)
                return
            }
        }
        val systemVersion = if (nodeAvailable(rootfs)) nodeVersion(executionContext) else null
        if (systemVersion != null && ReaNodeRequirement.supports(systemVersion)) {
            cacheNodeCheck(rootfs)
            return
        }
        val distribution = executionContext.linuxEnvironment.linuxDistribution
            ?: throw ReaNotReadyException("LINUX_ENVIRONMENT_NOT_INSTALLED", "无法识别当前 Linux 发行版")
        // 直接对当前 rootfs 安装，避免默认 rootfs 与导入的 rootfs 不一致时装错位置。
        if (distribution == LinuxDistribution.DEBIAN) {
            runCatching {
                InstallerShellRunner.run(
                    command = "/usr/local/bin/eta-apt install libatomic1 || " +
                        "(apt-get update && apt-get install -y libatomic1)",
                    timeoutSeconds = 300,
                    environment = executionContext.linuxEnvironment,
                    linuxRootfsPath = executionContext.linuxRootfsPath,
                )
            }.onFailure { AndroidAgentLogger.warn("REA libatomic install failed: ${it.message}") }
        }
        if (managedNodeVersion(rootfs) == null) {
            runCatching {
                PinnedLinuxToolInstaller(context).install(ManagedLinuxTool.NODE, distribution, rootfs) { _, _ -> }
            }.onFailure { AndroidAgentLogger.warn("REA managed Node install failed: ${it.message}") }
        }
        if (managedNodeVersion(rootfs) == null && distribution == LinuxDistribution.ALPINE) {
            runCatching {
                InstallerShellRunner.run(
                    command = "apk add --no-cache nodejs-current npm",
                    timeoutSeconds = 300,
                    environment = executionContext.linuxEnvironment,
                    linuxRootfsPath = executionContext.linuxRootfsPath,
                )
            }
        }
        managedNodeVersion(rootfs)?.let { version ->
            if (ReaNodeRequirement.supports(version)) {
                cacheNodeCheck(rootfs)
                return
            }
        }
        val installedVersion = if (nodeAvailable(rootfs)) nodeVersion(executionContext) else null
        if (installedVersion != null && ReaNodeRequirement.supports(installedVersion)) {
            cacheNodeCheck(rootfs)
            return
        }
        // engines 只是建议范围；Node 已存在时继续启动，由 REA 自己报告真实错误。
        if (managedNodeVersion(rootfs) != null || nodeAvailable(rootfs)) {
            AndroidAgentLogger.warn(
                "REA Node version below recommended range, continuing: " +
                    "system=$systemVersion installed=$installedVersion",
            )
            cacheNodeCheck(rootfs)
            return
        }
        throw ReaNotReadyException(
            "LINUX_TOOLS_NOT_INSTALLED",
            "当前 Linux 环境缺少 Node.js，且自动安装失败。请先在「Linux 环境」中安装 Node.js 工具后重试。",
        )
    }

    private fun nodeAvailable(rootfs: File): Boolean =
        listOf("usr/local/bin/node", "usr/bin/node").any { File(rootfs, it).canExecute() }

    private fun managedNodeVersion(rootfs: File): String? =
        File(rootfs, "opt/eta/node").listFiles()
            ?.filter { it.isDirectory && File(it, "bin/node").isFile }
            ?.maxByOrNull { it.name }
            ?.name

    private fun cacheNodeCheck(rootfs: File) {
        nodeCheckRootfs = rootfs.absolutePath
        nodeCheckAt = System.currentTimeMillis()
    }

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
            appendLine("for rea_node_bin in /opt/eta/node/*/bin; do")
            appendLine("  if [ -x \"\${'$'}rea_node_bin/node\" ]; then export PATH=\"\${'$'}rea_node_bin:\${'$'}PATH\"; fi")
            appendLine("done")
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
                val nodeHint = if (managedNodeVersion(rootfs) == null) {
                    "；未检测到符合 REA 引擎范围（Node 22.23.4、24.22.1 或 26.12.1+）的 Node.js，请检查「Linux 环境」中的 Node 工具"
                } else {
                    ""
                }
                throw ReaNotReadyException("REA_START_FAILED", "REA 启动失败：${throwable.message}$nodeHint")
            }
            throw throwable
        }
        AndroidAgentLogger.info(
            "REA runtime started version=${ReaRuntimeInstaller.installedVersion(rootfs) ?: "unknown"}",
        )
        return started
    }
}
