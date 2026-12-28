package io.github.mangi.eta.agent.mcp.artex

import android.content.Context
import io.github.mangi.eta.agent.terminal.BackgroundTerminalJobs
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.linux.AndroidBusyBox
import io.github.mangi.eta.agent.terminal.linux.InstallerCommandResult
import io.github.mangi.eta.agent.terminal.linux.InstallerShellRunner
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.linux.ManagedLinuxTool
import io.github.mangi.eta.agent.terminal.linux.PinnedLinuxToolInstaller
import io.github.mangi.eta.agent.terminal.shellQuote
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal object ArtexRuntimeManager {
    private const val PACKAGES_TIMEOUT_SECONDS = 900L
    private const val PROFILE_DIR = "opt/eta-artex"
    private const val PG_DATA_RELATIVE = "$PROFILE_DIR/postgres/data"
    private const val PG_SOCKET_RELATIVE = "$PROFILE_DIR/postgres/socket"
    private const val CONFIG_RELATIVE = "$PROFILE_DIR/config.json"
    private const val BOOTSTRAP_SQL_RELATIVE = "$PROFILE_DIR/bootstrap-role.sql"
    private const val STATE_RELATIVE = "$PROFILE_DIR/eta-state.json"
    private const val TEMP_SERVICE_POLICY_RELATIVE = "$PROFILE_DIR/.policy-rc.d-eta2"
    private const val SERVER_DESCRIPTION_PREFIX = "Eta ARTEX service "
    private const val POSTGRES_DESCRIPTION_PREFIX = "Eta ARTEX PostgreSQL "
    private const val LOOPBACK_HOST = "127.0.0.1"
    private const val DEFAULT_WEB_PORT = 8787
    private const val DEFAULT_POSTGRES_PORT = 5433
    private const val DEFAULT_PROXY_PORT = 8788

    class ArtexNotReadyException(val code: String, override val message: String) : IOException(message)

    data class Status(
        val linuxReady: Boolean,
        val supported: Boolean,
        val runtimeVersion: String?,
        val postgresInstalled: Boolean,
        val postgresRunning: Boolean = false,
        val running: Boolean = false,
        val webUrl: String? = null,
    )

    private data class LocalState(
        val profileId: String,
        val databasePassword: String,
        val postgresPort: Int,
        val webPort: Int,
        val proxyPort: Int,
    )

    fun status(context: Context): Status {
        val executionContext = runCatching { TerminalExecutionContext.capture(context) }.getOrNull()
        val rootfs = executionContext?.linuxRootfsPath?.let(::File)
        val distribution = executionContext?.linuxEnvironment?.linuxDistribution
        val supported = distribution == LinuxDistribution.DEBIAN || distribution == LinuxDistribution.ALPINE
        val runtimeVersion = rootfs?.let(ArtexRuntimeInstaller::installedVersion)
        val postgresInstalled = rootfs?.let(::hasPostgresPackages) == true
        val state = if (rootfs != null) readLocalState(context, rootfs) else null
        return Status(
            linuxReady = executionContext?.linuxReady == true,
            supported = supported,
            runtimeVersion = runtimeVersion,
            postgresInstalled = postgresInstalled,
            webUrl = state?.let(::panelUrl),
        )
    }

    suspend fun refreshStatus(context: Context): Status = withContext(Dispatchers.IO) {
        val initial = status(context)
        if (!initial.linuxReady || !initial.supported) return@withContext initial
        val executionContext = captureContext(context)
        val rootfs = requireSupportedRootfs(executionContext)
        if (initial.runtimeVersion == null) return@withContext initial
        val state = readLocalState(context, rootfs)
            ?: readLinuxState(executionContext, rootfs, profileId(rootfs))
                ?.also { saveLocalState(context, executionContext, rootfs, it) }
            ?: return@withContext initial
        val jobs = TerminalRuntime.backgroundJobs(context).also { it.resume() }
        val active = parseTasks(jobs.list(activeOnly = true))
        val postgresJob = active.firstOrNull { it.description == postgresDescription(state) }
        val serverJob = active.firstOrNull { it.description == serverDescription(state) }
        val postgresReady = postgresReady(executionContext, state)
        val liveVersion = serverVersion(executionContext, state)
        if (liveVersion != null && liveVersion != initial.runtimeVersion) {
            writeLinuxText(
                context,
                executionContext,
                rootfs,
                "${ArtexRuntimeInstaller.RUNTIME_DIR}/version",
                liveVersion,
                0b110000000,
            )
        }
        initial.copy(
            runtimeVersion = liveVersion ?: initial.runtimeVersion,
            postgresRunning = postgresReady || postgresJob != null,
            running = liveVersion != null || serverJob != null,
            webUrl = panelUrl(state),
        )
    }

    /** User-initiated: downloads/updates the runtime, installs Linux dependencies, and prepares private config. */
    suspend fun prepare(context: Context): Status = withContext(Dispatchers.IO) {
        val executionContext = captureContext(context)
        val rootfs = requireSupportedRootfs(executionContext)
        val currentVersion = ArtexRuntimeInstaller.installedVersion(rootfs)
        if (currentVersion != null) {
            val state = loadOrCreateLocalState(context, executionContext, rootfs)
            val jobs = TerminalRuntime.backgroundJobs(context).also { it.resume() }
            if (
                serverVersion(executionContext, state) != null ||
                activeTask(jobs, serverDescription(state)) != null
            ) {
                throw ArtexNotReadyException(
                    "ARTEX_RUNNING",
                    "ARTEX 正在运行。为避免中断当前任务，请先点“停止”，再安装或更新。",
                )
            }
        }
        ArtexRuntimeInstaller.install(
            context = context,
            rootfs = rootfs,
            checkForUpdates = true,
        )
        ensureLinuxPackages(executionContext)
        ensureNode(context, requireNotNull(executionContext.linuxEnvironment.linuxDistribution), rootfs)
        val state = loadOrCreateLocalState(context, executionContext, rootfs)
        saveLocalState(context, executionContext, rootfs, state)
        writeConfig(context, executionContext, rootfs, state)
        refreshStatus(context)
    }

    /** Starts PostgreSQL and ARTEX as tracked foreground background jobs; binds only to loopback. */
    suspend fun start(context: Context): Status = withContext(Dispatchers.IO) {
        val executionContext = captureContext(context)
        val rootfs = requireSupportedRootfs(executionContext)
        if (ArtexRuntimeInstaller.installedVersion(rootfs) == null) {
            throw ArtexNotReadyException(
                "ARTEX_RUNTIME_NOT_INSTALLED",
                "请先在 MCP 设置的 ARTEX 卡片中点击“安装 / 更新”。",
            )
        }
        if (!hasPostgresPackages(rootfs)) {
            ensureLinuxPackages(executionContext)
        }
        val state = loadOrCreateLocalState(context, executionContext, rootfs)
        saveLocalState(context, executionContext, rootfs, state)
        val jobs = TerminalRuntime.backgroundJobs(context).also { it.resume() }

        ensurePostgresCluster(executionContext, rootfs)
        if (!postgresReady(executionContext, state)) {
            val current = activeTask(jobs, postgresDescription(state))
            if (current == null) {
                val pgBin = postgresBinDirectory(executionContext)
                val command = buildPostgresStartCommand(
                    postgresBinDirectory = pgBin,
                    dataDirectory = "/$PG_DATA_RELATIVE",
                    socketDirectory = "/$PG_SOCKET_RELATIVE",
                    port = state.postgresPort,
                )
                startJob(
                    jobs = jobs,
                    command = command,
                    cwd = "/workspace",
                    identity = executionContext.linuxIdentity,
                    environment = executionContext.linuxEnvironment,
                    description = postgresDescription(state),
                )
            }
            waitForPostgres(executionContext, state, jobs)
        }

        ensureDatabaseRoleAndDatabase(context, executionContext, rootfs, state)
        writeConfig(context, executionContext, rootfs, state)

        if (serverVersion(executionContext, state) == null) {
            val current = activeTask(jobs, serverDescription(state))
            if (current == null) {
                val command = buildArtexStartCommand(state.webPort, state.proxyPort)
                startJob(
                    jobs = jobs,
                    command = command,
                    cwd = "$PROFILE_DIR/runtime",
                    identity = executionContext.linuxIdentity,
                    environment = executionContext.linuxEnvironment,
                    description = serverDescription(state),
                )
            }
            waitForServer(executionContext, state, jobs)
        }
        refreshStatus(context)
    }

    suspend fun stop(context: Context): Status = withContext(Dispatchers.IO) {
        val executionContext = captureContext(context)
        val rootfs = requireSupportedRootfs(executionContext)
        val state = loadOrCreateLocalState(context, executionContext, rootfs)
        serverVersion(executionContext, state)
            ?.takeIf { it != ArtexRuntimeInstaller.installedVersion(rootfs) }
            ?.let {
                writeLinuxText(
                    context,
                    executionContext,
                    rootfs,
                    "${ArtexRuntimeInstaller.RUNTIME_DIR}/version",
                    it,
                    0b110000000,
                )
            }
        val jobs = TerminalRuntime.backgroundJobs(context).also { it.resume() }
        activeTask(jobs, serverDescription(state))?.let { stopTask(jobs, it) }
        activeTask(jobs, postgresDescription(state))?.let { stopTask(jobs, it) }
        refreshStatus(context)
    }

    fun panelUrl(context: Context): String? {
        val executionContext = runCatching { TerminalExecutionContext.capture(context) }.getOrNull() ?: return null
        val rootfs = executionContext.linuxRootfsPath?.let(::File) ?: return null
        val state = readLocalState(context, rootfs) ?: return null
        return panelUrl(state)
    }

    private fun requireSupportedRootfs(executionContext: TerminalExecutionContext): File {
        if (!executionContext.linuxReady) {
            throw ArtexNotReadyException(
                "LINUX_ENVIRONMENT_NOT_INSTALLED",
                "请先在“Linux 环境”中安装并启用 Debian 或 Alpine。",
            )
        }
        val distribution = executionContext.linuxEnvironment.linuxDistribution
        if (
            distribution != LinuxDistribution.DEBIAN &&
            distribution != LinuxDistribution.ALPINE
        ) {
            throw ArtexNotReadyException(
                "ARTEX_LINUX_DISTRO_UNSUPPORTED",
                "ARTEX 目前支持 Debian 或 Alpine Linux 环境。",
            )
        }
        return File(checkNotNull(executionContext.linuxRootfsPath))
    }

    private fun captureContext(context: Context): TerminalExecutionContext =
        runCatching { TerminalExecutionContext.capture(context) }.getOrElse {
            throw ArtexNotReadyException("LINUX_ENVIRONMENT_NOT_INSTALLED", "未检测到可用的 Linux 环境")
        }

    private suspend fun ensureLinuxPackages(executionContext: TerminalExecutionContext) {
        val distribution = executionContext.linuxEnvironment.linuxDistribution
            ?: throw ArtexNotReadyException("ARTEX_LINUX_DISTRO_UNSUPPORTED", "未识别 Linux 发行版")
        val check = runShell(
            executionContext,
            if (distribution == LinuxDistribution.DEBIAN) {
                "command -v apt-get >/dev/null 2>&1"
            } else {
                "command -v apk >/dev/null 2>&1"
            },
            timeoutSeconds = 15,
        )
        if (check.exitCode != 0) {
            throw ArtexNotReadyException(
                "ARTEX_PACKAGE_MANAGER_MISSING",
                "当前 Linux 环境缺少可用包管理器，无法准备 ARTEX 数据库。",
            )
        }

        if (distribution == LinuxDistribution.DEBIAN) {
            val cleanup = runShell(
                executionContext,
                restoreTemporaryServicePolicyCommand(),
                timeoutSeconds = 10,
            )
            if (cleanup.exitCode != 0) {
                throw ArtexNotReadyException(
                    "ARTEX_POLICY_RESTORE_FAILED",
                    "无法恢复 Debian 服务启动策略；为避免改变系统服务状态，已停止 ARTEX 安装。",
                )
            }
        }
        val packageCheck = runShell(
            executionContext,
            "command -v psql >/dev/null 2>&1 && " +
                "(command -v runuser >/dev/null 2>&1 || command -v su >/dev/null 2>&1) && " +
                "command -v nmap >/dev/null 2>&1 && command -v curl >/dev/null 2>&1 && " +
                "command -v rg >/dev/null 2>&1 && command -v jq >/dev/null 2>&1 && " +
                "command -v dig >/dev/null 2>&1 && command -v whois >/dev/null 2>&1 && " +
                "command -v nc >/dev/null 2>&1",
            timeoutSeconds = 15,
        )
        if (packageCheck.exitCode == 0) return

        val installCommand = if (distribution == LinuxDistribution.DEBIAN) {
            debianPackagesInstallCommand()
        } else {
            "apk update && apk add --no-cache postgresql16 postgresql16-client util-linux " +
                "curl ripgrep jq nmap bind-tools whois netcat-openbsd"
        }
        val install = runShell(
            executionContext,
            installCommand,
            timeoutSeconds = PACKAGES_TIMEOUT_SECONDS,
        )
        if (install.exitCode != 0) {
            throw ArtexNotReadyException(
                "ARTEX_DEPENDENCY_INSTALL_FAILED",
                "无法在当前 Linux 环境中安装 PostgreSQL 和 ARTEX 基础命令（exit=${install.exitCode}）。${install.output.takeLast(2_000)}",
            )
        }
    }

    private fun restoreTemporaryServicePolicyCommand(): String {
        val policy = "/usr/sbin/policy-rc.d"
        val marker = "/$TEMP_SERVICE_POLICY_RELATIVE"
        return """
            set -e
            if [ -f ${shellQuote(marker)} ]; then
                if [ -f ${shellQuote(policy)} ] && cmp -s ${shellQuote(marker)} ${shellQuote(policy)}; then
                    rm -f ${shellQuote(policy)}
                fi
                rm -f ${shellQuote(marker)}
            fi
        """.trimIndent()
    }

    private fun debianPackagesInstallCommand(): String {
        val policy = "/usr/sbin/policy-rc.d"
        val marker = "/$TEMP_SERVICE_POLICY_RELATIVE"
        val packages = "postgresql postgresql-client util-linux curl ripgrep jq nmap dnsutils whois netcat-openbsd"
        return """
            set -e
            cleanup_policy() {
                if [ -f ${shellQuote(marker)} ]; then
                    if [ -f ${shellQuote(policy)} ] && cmp -s ${shellQuote(marker)} ${shellQuote(policy)}; then
                        rm -f ${shellQuote(policy)}
                    fi
                    rm -f ${shellQuote(marker)}
                fi
            }
            trap cleanup_policy EXIT HUP INT TERM
            if [ ! -e ${shellQuote(policy)} ] && [ ! -L ${shellQuote(policy)} ]; then
                printf '%s\n' '#!/bin/sh' '# Eta2 ARTEX temporary policy' 'exit 101' > ${shellQuote(marker)}
                cp ${shellQuote(marker)} ${shellQuote(policy)}
                chmod 0755 ${shellQuote(policy)}
            fi
            apt-get update
            DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends $packages
        """.trimIndent()
    }

    private suspend fun ensureNode(
        context: Context,
        distribution: LinuxDistribution,
        rootfs: File,
    ) {
        val hasNode = File(rootfs, "usr/bin/node").canExecute() ||
            File(rootfs, "usr/local/bin/node").canExecute() ||
            File(rootfs, "opt/eta/node").listFiles()?.any { File(it, "bin/node").canExecute() } == true
        if (hasNode) return
        try {
            PinnedLinuxToolInstaller(context).install(
                ManagedLinuxTool.NODE,
                distribution,
                rootfs,
            ) { _, _ -> }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // ARTEX Web/API remains usable; Node is only needed for optional local Skills/MCP tools.
            io.github.mangi.eta.core.AndroidAgentLogger.warn("ARTEX optional Node setup skipped: ${failure.javaClass.simpleName}")
        }
    }

    private suspend fun ensurePostgresCluster(
        executionContext: TerminalExecutionContext,
        rootfs: File,
    ) {
        val dataDir = "/$PG_DATA_RELATIVE"
        val socketDir = "/$PG_SOCKET_RELATIVE"
        val initialized = runShell(
            executionContext,
            "[ -s ${shellQuote("$dataDir/PG_VERSION")} ]",
            timeoutSeconds = 10,
        )
        if (initialized.exitCode == 0) return

        val pgBin = postgresBinDirectory(executionContext)
        val initdbCommand = runAsPostgresCommand(
            "${shellQuote("$pgBin/initdb")} " +
                "-D ${shellQuote(dataDir)} " +
                "--auth-local=trust --auth-host=scram-sha-256 --username=postgres",
        )
        val initialize = runShell(
            executionContext,
            """
                set -e
                mkdir -p ${shellQuote(dataDir)} ${shellQuote(socketDir)}
                chown -R postgres:postgres ${shellQuote("/$PROFILE_DIR/postgres")}
                $initdbCommand
            """.trimIndent(),
            timeoutSeconds = 300,
        )
        if (initialize.exitCode != 0) {
            throw ArtexNotReadyException(
                "ARTEX_POSTGRES_INIT_FAILED",
                "PostgreSQL 初始化失败（exit=${initialize.exitCode}）。${initialize.output.takeLast(2_000)}",
            )
        }
        if (!File(rootfs, "$PG_DATA_RELATIVE/PG_VERSION").isFile) {
            throw ArtexNotReadyException("ARTEX_POSTGRES_INIT_FAILED", "PostgreSQL 初始化后未生成 PG_VERSION")
        }
    }

    private suspend fun postgresBinDirectory(executionContext: TerminalExecutionContext): String {
        val command = """
            for candidate in \
                /usr/lib/postgresql/*/bin/postgres \
                /usr/lib/postgresql*/bin/postgres \
                /usr/lib/postgresql*/postgres \
                /usr/bin/postgres; do
                [ -x "${'$'}candidate" ] || continue
                dirname "${'$'}candidate"
            done | sort -V | tail -n 1
        """.trimIndent()
        val result = runShell(executionContext, command, timeoutSeconds = 15)
        val path = result.output.lineSequence().map(String::trim).lastOrNull(String::isNotEmpty)
        if (result.exitCode != 0 || path.isNullOrBlank()) {
            throw ArtexNotReadyException("ARTEX_POSTGRES_MISSING", "未找到 PostgreSQL server 二进制文件")
        }
        return path
    }

    private suspend fun ensureDatabaseRoleAndDatabase(
        context: Context,
        executionContext: TerminalExecutionContext,
        rootfs: File,
        state: LocalState,
    ) {
        val config = artexConfig(state)
        writeLinuxText(context, executionContext, rootfs, CONFIG_RELATIVE, config.toString(2), 0b110000000)

        val socketDir = "/$PG_SOCKET_RELATIVE"
        val checkRole = runShell(
            executionContext,
            "psql -h ${shellQuote(socketDir)} -p ${state.postgresPort} -U postgres -d postgres -tAc " +
                shellQuote("SELECT 1 FROM pg_roles WHERE rolname='eta_artex'"),
            timeoutSeconds = 15,
        )
        if (checkRole.exitCode != 0) {
            throw ArtexNotReadyException(
                "ARTEX_POSTGRES_ROLE_CHECK_FAILED",
                "无法通过 PostgreSQL 本机 socket 检查 ARTEX 数据库账号。${checkRole.output.takeLast(1_000)}",
            )
        }
        val roleExists = checkRole.output.lineSequence().any { it.trim() == "1" }
        val roleAction = if (roleExists) "ALTER ROLE" else "CREATE ROLE"
        val roleSql = "$roleAction eta_artex LOGIN PASSWORD '${state.databasePassword}';"
        writeLinuxText(context, executionContext, rootfs, BOOTSTRAP_SQL_RELATIVE, roleSql, 0b110000000)
        val applyRole = runShell(
            executionContext,
            "psql -h ${shellQuote(socketDir)} -p ${state.postgresPort} -U postgres -d postgres " +
                "-v ON_ERROR_STOP=1 -f ${shellQuote("/$BOOTSTRAP_SQL_RELATIVE")}",
            timeoutSeconds = 20,
        )
        deleteLinuxFile(executionContext, rootfs, BOOTSTRAP_SQL_RELATIVE)
        if (applyRole.exitCode != 0) {
            throw ArtexNotReadyException(
                "ARTEX_POSTGRES_ROLE_SETUP_FAILED",
                "无法创建 ARTEX PostgreSQL 账号。${applyRole.output.takeLast(1_000)}",
            )
        }

        val databaseCheck = runShell(
            executionContext,
            "psql -h ${shellQuote(socketDir)} -p ${state.postgresPort} -U postgres -d postgres -tAc " +
                shellQuote("SELECT 1 FROM pg_database WHERE datname='artex'"),
            timeoutSeconds = 15,
        )
        if (databaseCheck.exitCode != 0) {
            throw ArtexNotReadyException("ARTEX_POSTGRES_DATABASE_CHECK_FAILED", "无法检查 ARTEX 数据库")
        }
        if (databaseCheck.output.lineSequence().none { it.trim() == "1" }) {
            val createDatabase = runShell(
                executionContext,
                "createdb -h ${shellQuote(socketDir)} -p ${state.postgresPort} -U postgres -O eta_artex artex",
                timeoutSeconds = 20,
            )
            if (createDatabase.exitCode != 0) {
                throw ArtexNotReadyException(
                    "ARTEX_POSTGRES_DATABASE_CREATE_FAILED",
                    "无法创建 ARTEX PostgreSQL 数据库。${createDatabase.output.takeLast(1_000)}",
                )
            }
        }
    }

    private suspend fun waitForPostgres(
        executionContext: TerminalExecutionContext,
        state: LocalState,
        jobs: BackgroundTerminalJobs,
    ) {
        repeat(40) {
            if (postgresReady(executionContext, state)) return
            delay(500)
        }
        val task = activeTask(jobs, postgresDescription(state))
        val logs = task?.let {
            runCatching { JSONObject(jobs.read(it.id, 4_000)).optString("output") }.getOrNull()
        }
        val detail = logs.orEmpty().takeLast(1_500)
        throw ArtexNotReadyException(
            "ARTEX_POSTGRES_START_FAILED",
            "PostgreSQL 在 20 秒内没有启动。${detail.ifBlank { "检查 Debian PostgreSQL 安装和日志。" }}",
        )
    }

    private suspend fun waitForServer(
        executionContext: TerminalExecutionContext,
        state: LocalState,
        jobs: BackgroundTerminalJobs,
    ) {
        repeat(40) {
            if (serverVersion(executionContext, state) != null) return
            delay(500)
        }
        val task = activeTask(jobs, serverDescription(state))
        val logs = task?.let {
            runCatching { JSONObject(jobs.read(it.id, 4_000)).optString("output") }.getOrNull()
        }
        val detail = logs.orEmpty().takeLast(1_500)
        task?.let { stopTask(jobs, it) }
        throw ArtexNotReadyException(
            "ARTEX_START_FAILED",
            "ARTEX 未能在 20 秒内打开本机面板。${detail.ifBlank { "检查数据库连接和 Linux 环境日志。" }}",
        )
    }

    private suspend fun postgresReady(
        executionContext: TerminalExecutionContext,
        state: LocalState,
    ): Boolean {
        val result = runShell(
            executionContext,
            "pg_isready -h ${shellQuote("/$PG_SOCKET_RELATIVE")} -p ${state.postgresPort} -t 2",
            timeoutSeconds = 5,
        )
        return result.exitCode == 0
    }

    private suspend fun serverVersion(
        executionContext: TerminalExecutionContext,
        state: LocalState,
    ): String? {
        val result = runShell(
            executionContext,
            "curl --max-time 3 -fsS ${shellQuote("http://$LOOPBACK_HOST:${state.webPort}/api/health")}",
            timeoutSeconds = 5,
        )
        if (result.exitCode != 0) return null
        return runCatching {
            val payload = JSONObject(result.output)
            payload.optString("version").takeIf {
                payload.optString("service") == "artex" && Regex("^\\d+\\.\\d+\\.\\d+$").matches(it)
            }
        }.getOrNull()
    }

    private suspend fun startJob(
        jobs: BackgroundTerminalJobs,
        command: String,
        cwd: String,
        identity: String,
        environment: TerminalEnvironment,
        description: String,
    ) {
        val result = runCatching {
            JSONObject(jobs.start(command, cwd, identity, environment, description, 0L))
        }.getOrElse {
            throw ArtexNotReadyException("ARTEX_JOB_START_FAILED", it.message ?: "无法启动 ARTEX 后台进程")
        }
        if (!result.optBoolean("ok")) {
            throw ArtexNotReadyException(
                result.optString("code", "ARTEX_JOB_START_FAILED"),
                result.optString("message", "无法启动 ARTEX 后台进程"),
            )
        }
    }

    private fun activeTask(jobs: BackgroundTerminalJobs, description: String): ActiveJob? =
        runCatching {
            val tasks = JSONObject(jobs.list(activeOnly = true)).optJSONArray("tasks") ?: JSONArray()
            (0 until tasks.length())
                .mapNotNull(tasks::optJSONObject)
                .firstOrNull { it.optString("description") == description }
                ?.let { ActiveJob(it.optString("job_id"), it.optString("description")) }
                ?.takeIf { it.id.isNotBlank() }
        }.getOrNull()

    private fun parseTasks(encoded: String): List<ActiveJob> =
        runCatching {
            val tasks = JSONObject(encoded).optJSONArray("tasks") ?: JSONArray()
            (0 until tasks.length()).mapNotNull(tasks::optJSONObject).mapNotNull { item ->
                val id = item.optString("job_id")
                val description = item.optString("description")
                if (id.isBlank() || description.isBlank()) null else ActiveJob(id, description)
            }
        }.getOrDefault(emptyList())

    private fun stopTask(jobs: BackgroundTerminalJobs, task: ActiveJob) {
        runCatching { JSONObject(jobs.stop(task.id)) }
    }

    private suspend fun writeConfig(
        context: Context,
        executionContext: TerminalExecutionContext,
        rootfs: File,
        state: LocalState,
    ) {
        val config = artexConfig(state)
        writeLinuxText(context, executionContext, rootfs, CONFIG_RELATIVE, config.toString(2), 0b110000000)
    }

    private fun artexConfig(state: LocalState): JSONObject =
        JSONObject()
            .put(
                "database",
                JSONObject()
                    .put("host", LOOPBACK_HOST)
                    .put("port", state.postgresPort)
                    .put("user", "eta_artex")
                    .put("password", state.databasePassword)
                    .put("dbname", "artex")
                    .put("sslmode", "disable"),
            )
            .put("skill_dir", "/${ArtexRuntimeInstaller.RUNTIME_DIR}/skills")

    internal fun buildArtexStartCommand(webPort: Int, proxyPort: Int): String = buildString {
        appendLine("set -e")
        appendLine("for artex_node_bin in /opt/eta/node/*/bin; do")
        appendLine("  if [ -x \"\${'$'}artex_node_bin/node\" ]; then PATH=\"\${'$'}artex_node_bin:\${'$'}PATH\"; fi")
        appendLine("done")
        appendLine("export PATH")
        appendLine("export ARTEX_CONFIG=${shellQuote("/$CONFIG_RELATIVE")}")
        appendLine("export ARTEX_SKILL_DIR=${shellQuote("/${ArtexRuntimeInstaller.RUNTIME_DIR}/skills")}")
        appendLine(
            "exec ${shellQuote("/${ArtexRuntimeInstaller.RUNTIME_DIR}/bin/start.sh")} " +
                "-addr ${shellQuote("$LOOPBACK_HOST:$webPort")} " +
                "-proxy ${shellQuote("$LOOPBACK_HOST:$proxyPort")} " +
                "-data ${shellQuote("/$PROFILE_DIR/data")}",
        )
    }.trimIndent()

    internal fun buildPostgresStartCommand(
        postgresBinDirectory: String,
        dataDirectory: String,
        socketDirectory: String,
        port: Int,
    ): String = runAsPostgresCommand(
        "${shellQuote("$postgresBinDirectory/postgres")} " +
            "-D ${shellQuote(dataDirectory)} " +
            "-c listen_addresses=${shellQuote(LOOPBACK_HOST)} " +
            "-c port=$port " +
            "-c unix_socket_directories=${shellQuote(socketDirectory)}",
    )

    private fun runAsPostgresCommand(command: String): String =
        "if command -v runuser >/dev/null 2>&1; then " +
            "runuser -u postgres -- $command; " +
            "else su postgres -s /bin/sh -c ${shellQuote(command)}; fi"

    private suspend fun runShell(
        executionContext: TerminalExecutionContext,
        command: String,
        timeoutSeconds: Long,
    ): InstallerCommandResult =
        InstallerShellRunner.run(
            command = command,
            timeoutSeconds = timeoutSeconds,
            environment = executionContext.linuxEnvironment,
            linuxRootfsPath = executionContext.linuxRootfsPath,
        )

    private suspend fun writeLinuxText(
        context: Context,
        executionContext: TerminalExecutionContext,
        rootfs: File,
        relativePath: String,
        content: String,
        mode: Int,
    ) {
        val source = File(context.cacheDir, "artex-${java.util.UUID.randomUUID()}.tmp")
        source.writeText(content, Charsets.UTF_8)
        privateFile(source)
        try {
            if (executionContext.linuxBackend == io.github.mangi.eta.agent.terminal.LinuxExecutionBackend.PROOT) {
                val target = File(rootfs, relativePath)
                target.parentFile?.mkdirs()
                source.copyTo(target, overwrite = true)
                privateFile(target)
                return
            }
            if (!TerminalRuntime.rootAvailable) {
                throw ArtexNotReadyException("ROOT_UNAVAILABLE", "当前 Linux CHROOT 需要 Root 权限写入 ARTEX 配置")
            }
            val target = File(rootfs, relativePath).absolutePath
            val parent = File(target).parentFile?.absolutePath ?: throw IOException("ARTEX 配置路径无效")
            val command = """
                ${AndroidBusyBox.discoveryScript()}
                [ -n "${'$'}eta_busybox" ] || exit 127
                "${'$'}eta_busybox" mkdir -p ${shellQuote(parent)} || exit 65
                "${'$'}eta_busybox" cp ${shellQuote(source.absolutePath)} ${shellQuote(target)} || exit 66
                "${'$'}eta_busybox" chmod ${mode.toString(8)} ${shellQuote(target)} || exit 67
            """.trimIndent()
            val result = InstallerShellRunner.run(
                command = command,
                timeoutSeconds = 30,
                environment = TerminalEnvironment.ANDROID,
            )
            if (result.exitCode != 0) {
                throw ArtexNotReadyException("ARTEX_CONFIG_WRITE_FAILED", "无法写入 ARTEX Linux 配置文件")
            }
        } finally {
            source.delete()
        }
    }

    private suspend fun deleteLinuxFile(
        executionContext: TerminalExecutionContext,
        rootfs: File,
        relativePath: String,
    ) {
        if (executionContext.linuxBackend == io.github.mangi.eta.agent.terminal.LinuxExecutionBackend.PROOT) {
            val target = File(rootfs, relativePath)
            if (target.exists() && !target.delete()) {
                throw ArtexNotReadyException("ARTEX_TEMP_CLEANUP_FAILED", "无法清理 ARTEX 临时数据库脚本")
            }
            return
        }
        if (!TerminalRuntime.rootAvailable) {
            throw ArtexNotReadyException("ROOT_UNAVAILABLE", "Root/chroot 环境需要 Root 权限清理 ARTEX 临时文件")
        }
        val path = File(rootfs, relativePath).absolutePath
        val command = """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            "${'$'}eta_busybox" rm -f ${shellQuote(path)}
        """.trimIndent()
        val result = InstallerShellRunner.run(command, 15, TerminalEnvironment.ANDROID)
        if (result.exitCode != 0) {
            throw ArtexNotReadyException("ARTEX_TEMP_CLEANUP_FAILED", "无法清理 ARTEX 临时数据库脚本")
        }
    }

    private suspend fun loadOrCreateLocalState(
        context: Context,
        executionContext: TerminalExecutionContext,
        rootfs: File,
    ): LocalState {
        val profileId = profileId(rootfs)
        readLocalState(context, rootfs)?.let { return it }
        readLinuxState(executionContext, rootfs, profileId)?.let { recovered ->
            saveLocalState(context, executionContext, rootfs, recovered)
            return recovered
        }
        val postgresPort = availablePort(DEFAULT_POSTGRES_PORT)
        val webPort = availablePort(DEFAULT_WEB_PORT, setOf(postgresPort))
        val proxyPort = availablePort(DEFAULT_PROXY_PORT, setOf(postgresPort, webPort))
        val state = LocalState(
            profileId = profileId,
            databasePassword = randomSecret(),
            postgresPort = postgresPort,
            webPort = webPort,
            proxyPort = proxyPort,
        )
        saveLocalState(context, executionContext, rootfs, state)
        return state
    }

    private suspend fun readLinuxState(
        executionContext: TerminalExecutionContext,
        rootfs: File,
        profileId: String,
    ): LocalState? {
        val encoded = if (executionContext.linuxBackend == io.github.mangi.eta.agent.terminal.LinuxExecutionBackend.PROOT) {
            runCatching { File(rootfs, STATE_RELATIVE).takeIf { it.isFile }?.readText(Charsets.UTF_8) }.getOrNull()
        } else {
            if (!TerminalRuntime.rootAvailable) return null
            runCatching {
                runShell(executionContext, "cat ${shellQuote("/$STATE_RELATIVE")}", timeoutSeconds = 10)
                    .takeIf { it.exitCode == 0 }
                    ?.output
            }.getOrNull()
        } ?: return null
        return runCatching { parseState(JSONObject(encoded), profileId) }.getOrNull()
    }

    private fun readLocalState(context: Context, rootfs: File): LocalState? {
        val file = stateFile(context, profileId(rootfs))
        if (!file.isFile) return null
        return runCatching { parseState(JSONObject(file.readText(Charsets.UTF_8)), profileId(rootfs)) }.getOrNull()
    }

    private fun parseState(json: JSONObject, expectedProfileId: String): LocalState? {
        val state = LocalState(
            profileId = json.getString("profileId"),
            databasePassword = json.getString("databasePassword"),
            postgresPort = json.getInt("postgresPort"),
            webPort = json.getInt("webPort"),
            proxyPort = json.getInt("proxyPort"),
        )
        return state.takeIf {
            it.profileId == expectedProfileId &&
                it.databasePassword.matches(Regex("[a-f0-9]{48}")) &&
                it.postgresPort in 1024..65535 &&
                it.webPort in 1024..65535 &&
                it.proxyPort in 1024..65535
        }
    }

    private suspend fun saveLocalState(
        context: Context,
        executionContext: TerminalExecutionContext,
        rootfs: File,
        state: LocalState,
    ) {
        val file = stateFile(context, state.profileId)
        file.parentFile?.mkdirs()
        val encoded = JSONObject()
            .put("profileId", state.profileId)
            .put("databasePassword", state.databasePassword)
            .put("postgresPort", state.postgresPort)
            .put("webPort", state.webPort)
            .put("proxyPort", state.proxyPort)
            .toString()
        file.writeText(encoded, Charsets.UTF_8)
        privateFile(file)
        writeLinuxText(context, executionContext, rootfs, STATE_RELATIVE, encoded, 0b110000000)
    }

    private fun stateFile(context: Context, profileId: String): File =
        File(File(context.noBackupFilesDir, "artex"), "$profileId.json")

    private fun hasPostgresPackages(rootfs: File): Boolean =
        File(rootfs, "usr/lib/postgresql").isDirectory ||
            File(rootfs, "usr/lib").listFiles()?.any { it.name.startsWith("postgresql") } == true ||
            File(rootfs, "usr/bin/psql").canExecute() ||
            File(rootfs, "usr/bin/initdb").canExecute()

    private fun profileId(rootfs: File): String =
        MessageDigest.getInstance("SHA-256")
            .digest(rootfs.canonicalPath.toByteArray(Charsets.UTF_8))
            .take(8)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun randomSecret(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun privateFile(file: File) {
        file.setReadable(false, false)
        file.setWritable(false, false)
        file.setReadable(true, true)
        file.setWritable(true, true)
    }

    private fun availablePort(preferred: Int, excluded: Set<Int> = emptySet()): Int {
        for (port in preferred..(preferred + 200)) {
            if (port in excluded) continue
            val available = runCatching {
                ServerSocket().use { socket ->
                    socket.reuseAddress = false
                    socket.bind(java.net.InetSocketAddress(LOOPBACK_HOST, port))
                }
                true
            }.getOrDefault(false)
            if (available) return port
        }
        throw ArtexNotReadyException("ARTEX_PORT_UNAVAILABLE", "找不到可用的 ARTEX 本机端口")
    }

    private fun profileUrl(state: LocalState): String = "http://$LOOPBACK_HOST:${state.webPort}"
    private fun panelUrl(state: LocalState): String = "${profileUrl(state)}/setup"
    private fun postgresDescription(state: LocalState): String = "$POSTGRES_DESCRIPTION_PREFIX${state.profileId}"
    private fun serverDescription(state: LocalState): String = "$SERVER_DESCRIPTION_PREFIX${state.profileId}"

    private data class ActiveJob(val id: String, val description: String)
}
