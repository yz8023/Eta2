package io.github.mangi.eta.agent.mcp.rea

import android.content.Context
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.linux.AndroidBusyBox
import io.github.mangi.eta.agent.terminal.linux.InstallerShellRunner
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.VerifiedArtifact
import io.github.mangi.eta.agent.terminal.linux.VerifiedArtifactDownloader
import io.github.mangi.eta.agent.terminal.shellQuote
import java.io.File

/** REA 的 Android 分析依赖 jadx-headless-mcp，按需下载并校验。 */
internal object ReaJadxProvider {
    const val VERSION = "0.7.1"
    const val FILE_NAME = "jadx-headless-mcp-0.7.1-all.jar"
    const val INSTALL_PATH = "opt/eta-rea/providers/$FILE_NAME"

    private const val SHA256 = "6e5eacf500b64292bfb73c49797c1958f6ee44646e43e868039ae7feb573ff75"
    private const val SIZE_BYTES = 42_619_858L
    private const val DOWNLOAD_URL =
        "https://github.com/1013503897/jadx-headless-mcp/releases/download/v0.7.1/$FILE_NAME"

    fun installed(rootfs: File): File? =
        File(rootfs, INSTALL_PATH).takeIf { it.isFile && it.length() == SIZE_BYTES }

    /** 返回已就绪的 jar；下载失败返回 null，由 REA 自行报告 provider 缺失。 */
    suspend fun ensure(context: Context, rootfs: File): File? {
        installed(rootfs)?.let { return it }
        val artifact = VerifiedArtifact(
            id = "rea-jadx",
            version = VERSION,
            fileName = FILE_NAME,
            url = DOWNLOAD_URL,
            sha256 = SHA256,
            sizeBytes = SIZE_BYTES,
        )
        val cacheFile = File(context.cacheDir, "rea/$FILE_NAME")
        val downloader = VerifiedArtifactDownloader()
        if (!downloader.download(artifact, cacheFile)) return null
        val target = File(rootfs, INSTALL_PATH)
        return if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            installRootless(cacheFile, target)
        } else {
            installRootful(cacheFile, target)
        }
    }

    private fun installRootless(cacheFile: File, target: File): File? = runCatching {
        target.parentFile?.mkdirs()
        if (target.exists()) target.delete()
        if (!cacheFile.renameTo(target)) {
            cacheFile.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            cacheFile.delete()
        }
        target
    }.getOrNull()

    /** Root/chroot 的 rootfs 归 root 所有，必须通过 su 复制。 */
    private suspend fun installRootful(cacheFile: File, target: File): File? {
        val command = """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            "${'$'}eta_busybox" mkdir -p ${shellQuote(target.parentFile!!.absolutePath)} || exit 66
            "${'$'}eta_busybox" cp ${shellQuote(cacheFile.absolutePath)} ${shellQuote(target.absolutePath)} || exit 67
            "${'$'}eta_busybox" chmod 0644 ${shellQuote(target.absolutePath)} || exit 68
        """.trimIndent()
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = 120,
            environment = TerminalEnvironment.ANDROID,
        )
        return target.takeIf { result.exitCode == 0 && it.isFile && it.length() == SIZE_BYTES }
    }
}
