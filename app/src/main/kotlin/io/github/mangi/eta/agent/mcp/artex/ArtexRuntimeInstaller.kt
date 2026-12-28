package io.github.mangi.eta.agent.mcp.artex

import android.content.Context
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.linux.AndroidBusyBox
import io.github.mangi.eta.agent.terminal.linux.InstallerShellRunner
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.RootlessLinuxInstaller
import io.github.mangi.eta.agent.terminal.shellQuote
import java.io.File
import java.io.IOException

internal class ArtexInstallException(val code: String, override val message: String) : IOException(message)

/** ARTEX server binaries are installed from a separate Eta2 GitHub Release, never from APK assets. */
internal object ArtexRuntimeInstaller {
    const val RUNTIME_DIR = "opt/eta-artex/runtime"
    const val ARTEX_HOME = "opt/eta-artex"

    fun installedVersion(rootfs: File): String? {
        val runtime = File(rootfs, RUNTIME_DIR)
        val version = runCatching { File(runtime, "version").takeIf { it.isFile }?.readText()?.trim() }
            .getOrNull()
            ?.takeIf { Regex("^\\d+\\.\\d+\\.\\d+$").matches(it) }
            ?: return null
        val executable = File(runtime, "bin/artex")
        return version.takeIf { executable.isFile && executable.canExecute() }
    }

    suspend fun install(
        context: Context,
        rootfs: File,
        checkForUpdates: Boolean = false,
        onProgress: suspend (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): File {
        val installed = installedVersion(rootfs)
        if (installed != null && !checkForUpdates) return File(rootfs, RUNTIME_DIR)

        val release = ArtexRuntimeReleaseClient.latest(context, forceRefresh = checkForUpdates)
        if (installed != null && ArtexRuntimeReleaseClient.compareVersions(installed, release.version) >= 0) {
            onProgress(1L, 1L)
            return File(rootfs, RUNTIME_DIR)
        }

        val archive = ArtexRuntimeReleaseClient.download(context, release, onProgress)
        val runtime = if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            installRootless(rootfs, archive, release.version)
        } else {
            installRootful(context, rootfs, archive, release.version)
        }
        runCatching { archive.delete() }
        return runtime
    }

    private suspend fun installRootless(rootfs: File, archive: File, version: String): File {
        val parent = File(rootfs, ARTEX_HOME)
        if (!parent.mkdirs() && !parent.isDirectory) {
            throw ArtexInstallException("ARTEX_INSTALL_FAILED", "无法创建 ${parent.absolutePath}")
        }
        val target = File(rootfs, RUNTIME_DIR)
        val staging = File(parent, "runtime.installing")
        val previous = File(parent, "runtime.previous")
        var oldRuntimeMoved = false
        var newRuntimeInstalled = false
        try {
            if (!target.exists() && previous.exists() && !previous.renameTo(target)) {
                throw ArtexInstallException("ARTEX_INSTALL_RECOVERY_FAILED", "无法恢复上一次安装前的 ARTEX 版本")
            }
            if (staging.exists() && !staging.deleteRecursively()) {
                throw ArtexInstallException("ARTEX_INSTALL_FAILED", "无法清理旧安装临时目录")
            }
            if (previous.exists() && !previous.deleteRecursively()) {
                throw ArtexInstallException("ARTEX_INSTALL_FAILED", "无法清理旧运行时备份")
            }
            RootlessLinuxInstaller.extract(archive, staging, xz = true)
            validateStagedRuntime(staging, version)
            if (target.exists()) {
                if (!target.renameTo(previous)) {
                    throw ArtexInstallException("ARTEX_INSTALL_FAILED", "无法暂存当前 ARTEX 运行时")
                }
                oldRuntimeMoved = true
            }
            if (!staging.renameTo(target)) {
                throw ArtexInstallException("ARTEX_INSTALL_FAILED", "无法写入 ARTEX 运行时目录")
            }
            newRuntimeInstalled = true
            previous.deleteRecursively()
            return target
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (newRuntimeInstalled) target.deleteRecursively()
            if (oldRuntimeMoved && previous.exists()) previous.renameTo(target)
            if (failure is ArtexInstallException) throw failure
            throw ArtexInstallException(
                "ARTEX_INSTALL_FAILED",
                "ARTEX 安装失败：${failure.message ?: failure.javaClass.simpleName}",
            )
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    private suspend fun installRootful(context: Context, rootfs: File, archive: File, version: String): File {
        if (!io.github.mangi.eta.agent.terminal.TerminalRuntime.rootAvailable) {
            throw ArtexInstallException("ROOT_UNAVAILABLE", "Root/chroot 环境需要 Root 权限安装 ARTEX")
        }
        val staging = File(context.cacheDir, "artex/runtime-$version")
        try {
            if (staging.exists() && !staging.deleteRecursively()) {
                throw ArtexInstallException("ARTEX_INSTALL_FAILED", "无法清理 ARTEX 解压临时目录")
            }
            RootlessLinuxInstaller.extract(archive, staging, xz = true)
            validateStagedRuntime(staging, version)
            val result = InstallerShellRunner.run(
                command = rootfulInstallCommand(rootfs, staging, version),
                timeoutSeconds = 240,
                environment = TerminalEnvironment.ANDROID,
            )
            if (result.exitCode != 0) {
                throw ArtexInstallException(
                    "ARTEX_INSTALL_FAILED",
                    "无法写入 ${File(rootfs, RUNTIME_DIR).absolutePath}（Root 执行失败，exit=${result.exitCode}）",
                )
            }
            return File(rootfs, RUNTIME_DIR)
        } finally {
            staging.deleteRecursively()
        }
    }

    internal fun rootfulInstallCommand(rootfs: File, staging: File, version: String): String {
        val parent = File(rootfs, ARTEX_HOME).absolutePath
        val target = File(rootfs, RUNTIME_DIR).absolutePath
        val installing = File(rootfs, "$ARTEX_HOME/runtime.installing").absolutePath
        val previous = File(rootfs, "$ARTEX_HOME/runtime.previous").absolutePath
        val stagedEntry = File(installing, "bin/artex").absolutePath
        return """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            "${'$'}eta_busybox" mkdir -p ${shellQuote(parent)} || exit 66
            if [ ! -e ${shellQuote(target)} ] && [ -e ${shellQuote(previous)} ]; then
                "${'$'}eta_busybox" mv ${shellQuote(previous)} ${shellQuote(target)} || exit 65
            fi
            "${'$'}eta_busybox" rm -rf ${shellQuote(installing)} || exit 66
            "${'$'}eta_busybox" cp -a ${shellQuote(staging.absolutePath)} ${shellQuote(installing)} || exit 67
            [ -x ${shellQuote(stagedEntry)} ] || exit 67
            [ "${'$'}(cat ${shellQuote(File(installing, "version").absolutePath)})" = ${shellQuote(version)} ] || exit 67
            "${'$'}eta_busybox" rm -rf ${shellQuote(previous)} || exit 68
            if [ -e ${shellQuote(target)} ]; then
                "${'$'}eta_busybox" mv ${shellQuote(target)} ${shellQuote(previous)} || exit 69
            fi
            if ! "${'$'}eta_busybox" mv ${shellQuote(installing)} ${shellQuote(target)}; then
                [ ! -e ${shellQuote(previous)} ] || "${'$'}eta_busybox" mv ${shellQuote(previous)} ${shellQuote(target)}
                exit 70
            fi
            "${'$'}eta_busybox" rm -rf ${shellQuote(previous)}
        """.trimIndent()
    }

    private fun validateStagedRuntime(staging: File, version: String) {
        val executable = File(staging, "bin/artex")
        val supervisor = File(staging, "bin/start.sh")
        val stagedVersion = runCatching { File(staging, "version").readText().trim() }.getOrNull()
        if (
            !executable.isFile ||
            !executable.canExecute() ||
            !supervisor.isFile ||
            !supervisor.canExecute() ||
            stagedVersion != version
        ) {
            throw ArtexInstallException("ARTEX_ARCHIVE_INVALID", "ARTEX 运行包缺少 ARM64 服务程序、守护脚本或版本标记")
        }
        if (
            !File(staging, "LICENSE").isFile ||
            !File(staging, "ARTEX-WEB-MIT-LICENSE.txt").isFile ||
            !File(staging, "skills").isDirectory
        ) {
            throw ArtexInstallException("ARTEX_ARCHIVE_INVALID", "ARTEX 运行包缺少许可证或内置 Skills")
        }
    }
}
