package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.RootAccess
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
        if (!RootAccess.isGranted) return@withContext emptyList()
        val output = runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                executor.execute(
                    command = "ls -d /data/data/*/files/terminal/*/rootfs " +
                        "/data/data/*/files/terminal-user/proot/*/rootfs 2>/dev/null || true",
                    timeoutMillis = SCAN_TIMEOUT_MILLIS,
                    maxOutputBytes = 256 * 1024,
                )
            }
        }.getOrNull()
        if (output == null || !output.ok) return@withContext emptyList()
        val ownPackage = context.packageName
        output.stdout.lineSequence()
            .map(String::trim)
            .filter { it.startsWith("/data/data/") && it.endsWith("/rootfs") }
            .mapNotNull { path -> parse(context, path, ownPackage) }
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
            val process = ProcessBuilder("su", "-c", script)
                .redirectErrorStream(true)
                .start()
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

    private fun parse(
        context: Context,
        path: String,
        ownPackage: String,
    ): ExternalLinuxEnvironment? {
        val packageName = path.removePrefix("/data/data/").substringBefore('/')
        if (packageName.isBlank() || packageName == ownPackage) return null
        val proot = TerminalPrivateStorage.isProotPath(path)
        val distribution = when {
            path.contains("/alpine/") -> LinuxDistribution.ALPINE
            path.contains("/debian/") -> LinuxDistribution.DEBIAN
            else -> return null
        }
        return ExternalLinuxEnvironment(
            packageName = packageName,
            appLabel = appLabel(context, packageName),
            distribution = distribution,
            backend = if (proot) LinuxExecutionBackend.PROOT else LinuxExecutionBackend.CHROOT,
            rootfsPath = path,
        )
    }

    private fun appLabel(context: Context, packageName: String): String = runCatching {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info).toString()
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: packageName

    private fun escape(value: String): String = value.replace("'", "'\\''")
}
