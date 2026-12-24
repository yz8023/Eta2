package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.ExternalDataPaths
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.device.RootShell
import io.github.mangi.eta.agent.device.initMountNamespaceLauncher
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.TerminalPrivateStorage
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ExternalLinuxEnvironment(
    val packageName: String,
    val appLabel: String,
    val distribution: LinuxDistribution,
    val backend: LinuxExecutionBackend,
    val rootfsPath: String,
)

/** 从设备上其他 Eta 系应用复制现成的 Linux rootfs，避免每个应用重复下载配置。 */
internal object LinuxEnvironmentImporter {
    private const val SCAN_TIMEOUT_MILLIS = 15_000L
    private const val IMPORT_TIMEOUT_SECONDS = 900L

    suspend fun scan(context: Context): List<ExternalLinuxEnvironment> = withContext(Dispatchers.IO) {
        RootAccess.awaitOrRetryIfPreviouslyGranted(context)
        if (!RootAccess.isGranted) return@withContext emptyList()
        // 不同应用的 rootfs 位置不同：
        // - AiCode/AiVerse: files/rootfs 或 files/rootfs_<id>
        // - dsh-Go: files/runtime/rootfs
        // - 原版 Eta: files/terminal/<distro>/rootfs 或 files/terminal-user/proot/<distro>/rootfs
        // 通过 /etc 标记识别发行版，避免依赖目录名。
        val rootfsCandidates = ExternalDataPaths.rootsFor(null).flatMap { root ->
            listOf(
                "$root/files/rootfs",
                "$root/files/rootfs_*",
                "$root/files/terminal/*/rootfs",
                "$root/files/terminal-user/proot/*/rootfs",
                "$root/files/runtime/rootfs",
                "$root/files/dsh/rootfs",
            )
        }.joinToString(" ")
        val command = "for d in $rootfsCandidates; do " +
            "[ -d \"\$d\" ] || continue; " +
            "if [ -f \"\$d/etc/alpine-release\" ] || " +
            "grep -qi '^ID=alpine' \"\$d/etc/os-release\" 2>/dev/null; then " +
            "echo \"\$d|alpine\"; " +
            "elif [ -f \"\$d/etc/debian_version\" ] || " +
            "grep -qi '^ID=debian' \"\$d/etc/os-release\" 2>/dev/null; then " +
            "echo \"\$d|debian\"; fi; done; true"
        var output = runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                executor.execute(
                    command = command,
                    timeoutMillis = SCAN_TIMEOUT_MILLIS,
                    maxOutputBytes = 256 * 1024,
                    useInitMountNamespace = true,
                )
            }
        }.getOrNull()
        if (output?.ok == true && output.stdout.isBlank()) {
            output = runCatching {
                BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                    executor.execute(
                        command = "for d in \$(find /data/data/*/files /data/user/*/*/files " +
                            "/data/user_de/*/*/files -maxdepth 5 -type d -name rootfs 2>/dev/null); do " +
                            "[ -d \"\$d\" ] || continue; " +
                            "if [ -f \"\$d/etc/alpine-release\" ] || grep -qi '^ID=alpine' \"\$d/etc/os-release\" 2>/dev/null; then " +
                            "echo \"\$d|alpine\"; " +
                            "elif [ -f \"\$d/etc/debian_version\" ] || grep -qi '^ID=debian' \"\$d/etc/os-release\" 2>/dev/null; then " +
                            "echo \"\$d|debian\"; fi; done; true",
                        timeoutMillis = SCAN_TIMEOUT_MILLIS,
                        maxOutputBytes = 256 * 1024,
                        useInitMountNamespace = true,
                    )
                }
            }.getOrNull() ?: output
        }
        // 循环最后一个候选目录不存在会返回 1；有输出即视为扫描成功。
        if (output == null || (!output.ok && output.stdout.isBlank())) return@withContext emptyList()
        val ownPackage = context.packageName
        output.stdout.lineSequence()
            .map(String::trim)
            .filter { it.contains('|') }
            .mapNotNull { line ->
                val path = line.substringBefore('|').trim()
                val distributionName = line.substringAfter('|').trim()
                val rootfsName = path.substringAfterLast('/')
                val isRootfs = rootfsName == "rootfs" || rootfsName.startsWith("rootfs_")
                if (!ExternalDataPaths.isExternalDataPath(path) || !isRootfs) return@mapNotNull null
                val packageName = ExternalDataPaths.packageName(path) ?: return@mapNotNull null
                if (packageName == ownPackage) return@mapNotNull null
                val distribution = when (distributionName) {
                    "alpine" -> LinuxDistribution.ALPINE
                    "debian" -> LinuxDistribution.DEBIAN
                    else -> return@mapNotNull null
                }
                ExternalLinuxEnvironment(
                    packageName = packageName,
                    appLabel = appLabel(context, packageName),
                    distribution = distribution,
                    backend = backendFor(path),
                    rootfsPath = path,
                )
            }
            .distinctBy { "${it.packageName}:${it.distribution.wireName}:${it.backend.wireName}" }
            .toList()
    }

    suspend fun import(
        context: Context,
        source: ExternalLinuxEnvironment,
        destination: File,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!RootAccess.isGranted) return@withContext Result.failure(IllegalStateException("root required"))
        runCatching {
            destination.parentFile?.mkdirs()
            destination.mkdirs()
            if (!destination.isDirectory) error("destination unavailable")
            val script = buildString {
                append("cp -a '").append(escape(source.rootfsPath)).append("/.' '")
                append(escape(destination.absolutePath)).append("/' && ")
                append("chown -R ").append(Process.myUid()).append(':').append(Process.myUid())
                append(" '").append(escape(destination.absolutePath)).append("' && ")
                append("restorecon -R '").append(escape(destination.absolutePath))
                append("' 2>/dev/null || true")
            }
            val process = RootShell.start(
                initMountNamespaceLauncher(script),
                redirectErrorStream = true,
            )
                ?: error("su unavailable")
            val output = StringBuilder()
            val reader = Thread {
                runCatching {
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            synchronized(output) {
                                if (output.length < 8_192) output.append(line).append('\n')
                            }
                        }
                    }
                }
            }
            reader.isDaemon = true
            reader.start()
            val finished = process.waitFor(IMPORT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                error("import timed out")
            }
            if (process.exitValue() != 0) {
                error("root copy failed: ${synchronized(output) { output.toString().trim() }}")
            }
        }
    }

    private fun backendFor(path: String): LinuxExecutionBackend = when {
        "/terminal-user/proot/" in path || "/proot/" in path -> LinuxExecutionBackend.PROOT
        "/terminal/" in path -> LinuxExecutionBackend.CHROOT
        else -> LinuxExecutionBackend.PROOT
    }

    private fun appLabel(context: Context, packageName: String): String = runCatching {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info).toString()
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: packageName

    private fun escape(value: String): String = value.replace("'", "'\\''")
}
