package io.github.mangi.eta.agent.mcp.rea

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

/** 按需从 Eta2 GitHub Release 下载并安装 REA；完整运行时不进入 APK assets。 */
internal object ReaRuntimeInstaller {
    const val ASSET_LICENSE = "rea/LICENSE"
    const val RUNTIME_DIR = "opt/eta-rea/runtime"
    const val VERSION_FILE = "opt/eta-rea/version"
    const val LICENSE_FILE = "opt/eta-rea/LICENSE"

    class ReaInstallException(val code: String, override val message: String) : IOException(message)

    /** 已安装且入口脚本存在时返回版本号；目录不完整或版本格式无效时返回 null。 */
    fun installedVersion(rootfs: File): String? {
        val version = runCatching {
            File(rootfs, VERSION_FILE).takeIf { it.isFile }?.readText()?.trim()
        }.getOrNull()?.takeIf { Regex("^\\d+\\.\\d+\\.\\d+$").matches(it) } ?: return null
        return if (File(rootfs, "$RUNTIME_DIR/scripts/rea.mjs").isFile) version else null
    }

    fun isInstalled(rootfs: File): Boolean = installedVersion(rootfs) != null

    /**
     * 安装或升级运行时。
     *
     * PRoot 的 rootfs 归 App UID 所有，直接解压即可；Root/chroot 的 rootfs 由 root 解压，
     * App 无权写入，因此先在 App 缓存中解压，再通过 root shell 复制到 /opt/eta-rea。
     */
    suspend fun install(
        context: Context,
        rootfs: File,
        checkForUpdates: Boolean = false,
        onProgress: suspend (installedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File {
        val installed = installedVersion(rootfs)
        if (installed != null && !checkForUpdates) return File(rootfs, RUNTIME_DIR)
        val release = ReaRuntimeReleaseClient.latest(context, forceRefresh = checkForUpdates)
        if (installed != null && ReaRuntimeReleaseClient.compareVersions(installed, release.version) >= 0) {
            onProgress(1L, 1L)
            return File(rootfs, RUNTIME_DIR)
        }
        val archive = ReaRuntimeReleaseClient.download(context, release, onProgress)
        val runtime = if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            installRootless(context, rootfs, archive, release.version)
        } else {
            installRootful(context, rootfs, archive, release.version)
        }
        // 下载包只在安装失败时保留以便重试；成功后删除缓存，避免同时占用 APK 之外的 20 MiB。
        runCatching { archive.delete() }
        return runtime
    }

    private suspend fun installRootless(
        context: Context,
        rootfs: File,
        archive: File,
        version: String,
    ): File {
        val parent = File(rootfs, "opt/eta-rea")
        if (!parent.mkdirs() && !parent.isDirectory) {
            throw ReaInstallException(
                "REA_INSTALL_FAILED",
                "无法创建 ${parent.absolutePath}（PRoot 环境目录不可写）",
            )
        }
        val target = File(rootfs, RUNTIME_DIR)
        val staging = File(parent, "runtime.installing")
        val previous = File(parent, "runtime.previous")
        val versionFile = File(rootfs, VERSION_FILE)
        val previousVersion = File(parent, "version.previous")
        val versionStaging = File(parent, "version.installing")
        val licenseFile = File(rootfs, LICENSE_FILE)
        val previousLicense = File(parent, "LICENSE.previous")
        val licenseStaging = File(parent, "LICENSE.installing")
        var hadVersion = versionFile.isFile
        var hadLicense = licenseFile.isFile
        var oldRuntimeMoved = false
        var newRuntimeInstalled = false
        try {
            if (!target.exists() && previous.exists() && !previous.renameTo(target)) {
                throw ReaInstallException("REA_INSTALL_RECOVERY_FAILED", "无法恢复上次安装前的 REA 运行时")
            }
            if (!versionFile.exists() && previousVersion.isFile) {
                previousVersion.copyTo(versionFile, overwrite = true)
            }
            if (!licenseFile.exists() && previousLicense.isFile) {
                previousLicense.copyTo(licenseFile, overwrite = true)
            }
            hadVersion = versionFile.isFile
            hadLicense = licenseFile.isFile
            if (staging.exists() && !staging.deleteRecursively()) {
                throw ReaInstallException("REA_INSTALL_FAILED", "无法清理旧安装临时目录")
            }
            previous.deleteRecursively()
            RootlessLinuxInstaller.extract(archive, staging, xz = true)
            if (!File(staging, "scripts/rea.mjs").isFile) {
                throw ReaInstallException("REA_ARCHIVE_INVALID", "REA 运行时缺少入口脚本")
            }
            context.assets.open(ASSET_LICENSE).use { input ->
                licenseStaging.outputStream().use { input.copyTo(it) }
            }
            if (hadVersion && !versionFile.copyTo(previousVersion, overwrite = true).exists()) {
                throw ReaInstallException("REA_INSTALL_FAILED", "无法保留当前 REA 版本标记")
            }
            if (hadLicense && !licenseFile.copyTo(previousLicense, overwrite = true).exists()) {
                throw ReaInstallException("REA_INSTALL_FAILED", "无法保留当前 REA 许可文件")
            }
            if (target.exists()) {
                if (!target.renameTo(previous)) {
                    throw ReaInstallException("REA_INSTALL_FAILED", "无法暂存当前 REA 运行时")
                }
                oldRuntimeMoved = true
            }
            if (!staging.renameTo(target)) {
                throw ReaInstallException("REA_INSTALL_FAILED", "无法写入 REA 运行时目录")
            }
            newRuntimeInstalled = true
            replaceFile(licenseStaging, licenseFile, "无法写入 REA 许可文件")
            versionStaging.writeText(version)
            replaceFile(versionStaging, versionFile, "无法写入 REA 版本标记")
            previous.deleteRecursively()
            previousVersion.delete()
            previousLicense.delete()
            return target
        } catch (failure: Exception) {
            if (newRuntimeInstalled) target.deleteRecursively()
            if (oldRuntimeMoved && previous.exists()) previous.renameTo(target)
            if (hadVersion && previousVersion.isFile) {
                previousVersion.copyTo(versionFile, overwrite = true)
            } else if (!hadVersion) {
                versionFile.delete()
            }
            if (hadLicense && previousLicense.isFile) {
                previousLicense.copyTo(licenseFile, overwrite = true)
            } else if (!hadLicense) {
                licenseFile.delete()
            }
            if (failure is ReaInstallException) throw failure
            throw ReaInstallException(
                "REA_INSTALL_FAILED",
                "REA 运行时安装失败：${failure.message ?: failure.javaClass.simpleName}",
            )
        } finally {
            if (staging.exists()) staging.deleteRecursively()
            versionStaging.delete()
            licenseStaging.delete()
        }
    }

    private suspend fun installRootful(
        context: Context,
        rootfs: File,
        archive: File,
        version: String,
    ): File {
        if (!io.github.mangi.eta.agent.terminal.TerminalRuntime.rootAvailable) {
            throw ReaInstallException("ROOT_UNAVAILABLE", "Root 环境需要 Root 权限才能安装 REA")
        }
        val staging = File(context.cacheDir, "rea/runtime-$version")
        val license = File(context.cacheDir, "rea/LICENSE")
        try {
            if (staging.exists() && !staging.deleteRecursively()) {
                throw ReaInstallException("REA_INSTALL_FAILED", "无法清理 REA 解压临时目录")
            }
            RootlessLinuxInstaller.extract(archive, staging, xz = true)
            if (!File(staging, "scripts/rea.mjs").isFile) {
                throw ReaInstallException("REA_ARCHIVE_INVALID", "REA 运行时缺少入口脚本")
            }
            context.assets.open(ASSET_LICENSE).use { input ->
                license.outputStream().use { input.copyTo(it) }
            }
            val result = InstallerShellRunner.run(
                command = rootfulInstallCommand(rootfs, staging, license, version),
                timeoutSeconds = 180,
                environment = TerminalEnvironment.ANDROID,
            )
            if (result.exitCode != 0) {
                throw ReaInstallException(
                    "REA_INSTALL_FAILED",
                    "无法写入 /opt/eta-rea（Root 执行失败，exit=${result.exitCode}）",
                )
            }
            return File(rootfs, RUNTIME_DIR)
        } finally {
            staging.deleteRecursively()
            license.delete()
        }
    }

    /** Root/chroot 下由 su 执行的安装脚本；路径均为宿主路径。 */
    internal fun rootfulInstallCommand(
        rootfs: File,
        staging: File,
        license: File,
        version: String,
    ): String {
        val parent = File(rootfs, "opt/eta-rea").absolutePath
        val target = File(rootfs, RUNTIME_DIR).absolutePath
        val installing = File(rootfs, "opt/eta-rea/runtime.installing").absolutePath
        val previous = File(rootfs, "opt/eta-rea/runtime.previous").absolutePath
        val versionFile = File(rootfs, VERSION_FILE).absolutePath
        val versionStaging = File(rootfs, "opt/eta-rea/version.installing").absolutePath
        val previousVersion = File(rootfs, "opt/eta-rea/version.previous").absolutePath
        val licenseTarget = File(rootfs, LICENSE_FILE).absolutePath
        val licenseStaging = File(rootfs, "opt/eta-rea/LICENSE.installing").absolutePath
        val previousLicense = File(rootfs, "opt/eta-rea/LICENSE.previous").absolutePath
        return """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            "${'$'}eta_busybox" mkdir -p ${shellQuote(parent)} || exit 66
            if [ ! -e ${shellQuote(target)} ] && [ -e ${shellQuote(previous)} ]; then
                "${'$'}eta_busybox" mv ${shellQuote(previous)} ${shellQuote(target)} || exit 65
            fi
            if [ ! -f ${shellQuote(versionFile)} ] && [ -f ${shellQuote(previousVersion)} ]; then
                "${'$'}eta_busybox" cp ${shellQuote(previousVersion)} ${shellQuote(versionFile)} || exit 65
            fi
            if [ ! -f ${shellQuote(licenseTarget)} ] && [ -f ${shellQuote(previousLicense)} ]; then
                "${'$'}eta_busybox" cp ${shellQuote(previousLicense)} ${shellQuote(licenseTarget)} || exit 65
            fi
            "${'$'}eta_busybox" rm -rf ${shellQuote(previousVersion)} ${shellQuote(previousLicense)} || exit 65
            "${'$'}eta_busybox" rm -rf ${shellQuote(installing)} || exit 66
            "${'$'}eta_busybox" rm -rf ${shellQuote(previous)} || exit 66
            "${'$'}eta_busybox" cp -a ${shellQuote(staging.absolutePath)} ${shellQuote(installing)} || exit 67
            [ -f ${shellQuote("${installing}/scripts/rea.mjs")} ] || exit 67
            if [ -f ${shellQuote(versionFile)} ]; then
                "${'$'}eta_busybox" cp ${shellQuote(versionFile)} ${shellQuote(previousVersion)} || exit 68
            fi
            if [ -f ${shellQuote(licenseTarget)} ]; then
                "${'$'}eta_busybox" cp ${shellQuote(licenseTarget)} ${shellQuote(previousLicense)} || exit 68
            fi
            "${'$'}eta_busybox" cp ${shellQuote(license.absolutePath)} ${shellQuote(licenseStaging)} || exit 69
            printf '%s\n' ${shellQuote(version)} > ${shellQuote(versionStaging)} || exit 69
            "${'$'}eta_busybox" chmod 0644 ${shellQuote(licenseStaging)} ${shellQuote(versionStaging)} || exit 69
            if [ -e ${shellQuote(target)} ]; then
                "${'$'}eta_busybox" mv ${shellQuote(target)} ${shellQuote(previous)} || exit 70
            fi
            if ! "${'$'}eta_busybox" mv ${shellQuote(installing)} ${shellQuote(target)}; then
                [ ! -e ${shellQuote(previous)} ] || "${'$'}eta_busybox" mv ${shellQuote(previous)} ${shellQuote(target)}
                exit 71
            fi
            if ! "${'$'}eta_busybox" mv ${shellQuote(licenseStaging)} ${shellQuote(licenseTarget)} ||
                ! "${'$'}eta_busybox" mv ${shellQuote(versionStaging)} ${shellQuote(versionFile)}; then
                "${'$'}eta_busybox" rm -rf ${shellQuote(target)}
                [ ! -e ${shellQuote(previous)} ] || "${'$'}eta_busybox" mv ${shellQuote(previous)} ${shellQuote(target)}
                [ ! -f ${shellQuote(previousVersion)} ] || "${'$'}eta_busybox" cp ${shellQuote(previousVersion)} ${shellQuote(versionFile)}
                [ -f ${shellQuote(previousVersion)} ] || "${'$'}eta_busybox" rm -f ${shellQuote(versionFile)}
                [ ! -f ${shellQuote(previousLicense)} ] || "${'$'}eta_busybox" cp ${shellQuote(previousLicense)} ${shellQuote(licenseTarget)}
                [ -f ${shellQuote(previousLicense)} ] || "${'$'}eta_busybox" rm -f ${shellQuote(licenseTarget)}
                exit 72
            fi
            "${'$'}eta_busybox" rm -rf ${shellQuote(previous)} ${shellQuote(previousVersion)} ${shellQuote(previousLicense)}
        """.trimIndent()
    }

    private fun replaceFile(temporary: File, target: File, errorMessage: String) {
        if (target.exists() && !target.delete()) {
            throw ReaInstallException("REA_INSTALL_FAILED", errorMessage)
        }
        if (!temporary.renameTo(target)) {
            throw ReaInstallException("REA_INSTALL_FAILED", errorMessage)
        }
    }
}
