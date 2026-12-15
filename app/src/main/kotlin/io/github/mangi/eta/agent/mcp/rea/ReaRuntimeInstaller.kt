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
import java.security.MessageDigest

/** 内置 REA 运行时：从 APK assets 解压到当前 Linux 环境的 /opt/eta-rea。 */
internal object ReaRuntimeInstaller {
    const val VERSION = "6.10.1"
    const val ASSET_ARCHIVE = "rea/rea-runtime-6.10.1.tar.xz"
    const val ASSET_LICENSE = "rea/LICENSE"
    const val RUNTIME_DIR = "opt/eta-rea/runtime"
    const val VERSION_FILE = "opt/eta-rea/version"
    const val LICENSE_FILE = "opt/eta-rea/LICENSE"

    private const val ARCHIVE_SHA256 =
        "b8f9e923d82fe7e2aeb4160eb3d63ddf28474db5b02da84e2143976a02d6cbc1"

    class ReaInstallException(val code: String, override val message: String) : IOException(message)

    /** 已安装且入口脚本存在时返回版本号；版本不符或目录不完整时返回 null。 */
    fun installedVersion(rootfs: File): String? {
        val version = File(rootfs, VERSION_FILE).takeIf { it.isFile }?.readText()?.trim()
        if (version != VERSION) return null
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
        force: Boolean = false,
        onProgress: suspend (installedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File {
        if (!force && installedVersion(rootfs) != null) return File(rootfs, RUNTIME_DIR)
        val archive = File(context.cacheDir, "rea/rea-runtime-$VERSION.tar.xz")
        copyArchive(context, archive, onProgress)
        return if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            installRootless(context, rootfs, archive)
        } else {
            installRootful(context, rootfs, archive)
        }
    }

    private suspend fun installRootless(context: Context, rootfs: File, archive: File): File {
        val parent = File(rootfs, "opt/eta-rea")
        if (!parent.mkdirs() && !parent.isDirectory) {
            throw ReaInstallException(
                "REA_INSTALL_FAILED",
                "无法创建 ${parent.absolutePath}（PRoot 环境目录不可写）",
            )
        }
        val target = File(rootfs, RUNTIME_DIR)
        val staging = File(parent, "runtime.installing")
        try {
            if (staging.exists() && !staging.deleteRecursively()) {
                throw ReaInstallException("REA_INSTALL_FAILED", "无法清理旧安装临时目录")
            }
            RootlessLinuxInstaller.extract(archive, staging, xz = true)
            if (!File(staging, "scripts/rea.mjs").isFile) {
                throw ReaInstallException("REA_ARCHIVE_INVALID", "REA 运行时缺少入口脚本")
            }
            if (target.exists() && !target.deleteRecursively()) {
                throw ReaInstallException("REA_INSTALL_FAILED", "无法替换旧版 REA 运行时")
            }
            if (!staging.renameTo(target)) {
                throw ReaInstallException("REA_INSTALL_FAILED", "无法写入 REA 运行时目录")
            }
            File(parent, "LICENSE").outputStream().use { output ->
                context.assets.open(ASSET_LICENSE).use { it.copyTo(output) }
            }
            File(rootfs, VERSION_FILE).writeText(VERSION)
            return target
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    private suspend fun installRootful(context: Context, rootfs: File, archive: File): File {
        if (!io.github.mangi.eta.agent.terminal.TerminalRuntime.rootAvailable) {
            throw ReaInstallException("ROOT_UNAVAILABLE", "Root 环境需要 Root 权限才能安装 REA")
        }
        val staging = File(context.cacheDir, "rea/runtime-$VERSION")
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
                command = rootfulInstallCommand(rootfs, staging, license),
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
    internal fun rootfulInstallCommand(rootfs: File, staging: File, license: File): String {
        val parent = File(rootfs, "opt/eta-rea").absolutePath
        val target = File(rootfs, RUNTIME_DIR).absolutePath
        val installing = File(rootfs, "opt/eta-rea/runtime.installing").absolutePath
        val versionFile = File(rootfs, VERSION_FILE).absolutePath
        val licenseTarget = File(rootfs, LICENSE_FILE).absolutePath
        return """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            "${'$'}eta_busybox" mkdir -p ${shellQuote(parent)} || exit 66
            "${'$'}eta_busybox" rm -rf ${shellQuote(installing)} || exit 66
            "${'$'}eta_busybox" cp -a ${shellQuote(staging.absolutePath)} ${shellQuote(installing)} || exit 67
            "${'$'}eta_busybox" rm -rf ${shellQuote(target)} || exit 68
            "${'$'}eta_busybox" mv ${shellQuote(installing)} ${shellQuote(target)} || exit 69
            "${'$'}eta_busybox" cp ${shellQuote(license.absolutePath)} ${shellQuote(licenseTarget)} || exit 70
            "${'$'}eta_busybox" chmod 0644 ${shellQuote(licenseTarget)} || exit 70
            printf '%s\n' ${shellQuote(VERSION)} > ${shellQuote(versionFile)} || exit 71
            "${'$'}eta_busybox" chmod 0644 ${shellQuote(versionFile)} || exit 71
        """.trimIndent()
    }

    private suspend fun copyArchive(
        context: Context,
        archive: File,
        onProgress: suspend (Long, Long) -> Unit,
    ) {
        if (archive.isFile && verifySha256(archive, ARCHIVE_SHA256)) {
            onProgress(archive.length(), archive.length())
            return
        }
        archive.parentFile?.mkdirs()
        val total = ARCHIVE_SIZE_BYTES
        onProgress(0, total)
        context.assets.open(ASSET_ARCHIVE).use { input ->
            archive.outputStream().buffered().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var copied = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    copied += count
                    onProgress(copied, total)
                }
            }
        }
        if (!verifySha256(archive, ARCHIVE_SHA256)) {
            archive.delete()
            throw ReaInstallException("REA_ARCHIVE_CORRUPTED", "内置 REA 运行时校验失败")
        }
    }

    private fun verifySha256(file: File, expected: String): Boolean = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) } == expected
    }.getOrDefault(false)

    private const val ARCHIVE_SIZE_BYTES = 20_024_248L
}
