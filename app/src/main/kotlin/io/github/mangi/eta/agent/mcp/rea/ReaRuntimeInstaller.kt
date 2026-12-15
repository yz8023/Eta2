package io.github.mangi.eta.agent.mcp.rea

import android.content.Context
import io.github.mangi.eta.agent.terminal.linux.RootlessLinuxInstaller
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
     * 安装或升级运行时。解压在 App 进程内完成（rootfs 归 App UID 所有），
     * 先写入 staging 再原子替换，避免半成品被下次启动误判为可用。
     */
    suspend fun install(
        context: Context,
        rootfs: File,
        onProgress: suspend (installedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File {
        val archive = File(context.cacheDir, "rea/rea-runtime-$VERSION.tar.xz")
        copyArchive(context, archive, onProgress)
        val parent = File(rootfs, "opt/eta-rea")
        if (!parent.mkdirs() && !parent.isDirectory) {
            throw ReaInstallException("REA_INSTALL_FAILED", "无法创建 /opt/eta-rea")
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
