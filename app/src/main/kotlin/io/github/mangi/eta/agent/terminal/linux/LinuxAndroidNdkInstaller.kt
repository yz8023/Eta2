package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import android.os.Build
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

internal enum class AndroidNdkInstallStage {
    CHECKING,
    INSTALLING,
    VERIFYING,
    COMPLETE,
}

internal data class AndroidNdkInstallProgress(
    val stage: AndroidNdkInstallStage,
)

internal sealed interface AndroidNdkInstallResult {
    data object AlreadyReady : AndroidNdkInstallResult
    data object UnsupportedDistribution : AndroidNdkInstallResult
    data class UnsupportedAbi(val abi: String) : AndroidNdkInstallResult
    data object AndroidBuildToolsRequired : AndroidNdkInstallResult
    data class InsufficientSpace(val requiredBytes: Long, val availableBytes: Long) : AndroidNdkInstallResult
    data object Installed : AndroidNdkInstallResult
    data class Failed(val stage: AndroidNdkInstallStage) : AndroidNdkInstallResult
}

internal fun linuxAndroidNdkReady(rootfs: File): Boolean {
    val marker = File(rootfs, LinuxAndroidNdkInstaller.MARKER_NAME)
    if (!marker.isFile) return false
    val expectedMarker = marker.useLines { lines ->
        lines.any { line -> line.trim() == "version=${LinuxAndroidNdkInstaller.NDK_VERSION}" }
    }
    return expectedMarker &&
        File(rootfs, LinuxAndroidNdkInstaller.clangRelativePath()).canExecute() &&
        File(rootfs, LinuxAndroidNdkInstaller.NDK_RELATIVE_PATH + "/source.properties").isFile
}

/** Optional NDK package, installed through the already verified Android CLI into the selected Debian rootfs. */
internal class LinuxAndroidNdkInstaller(
    context: Context,
    private val distribution: LinuxDistribution,
) {
    private val rootfs = LinuxEnvironmentPaths.rootfsDir(context.applicationContext, distribution)
    private val appContext = context.applicationContext

    fun isReady(): Boolean =
        distribution == LinuxDistribution.DEBIAN &&
            (linuxAndroidNdkReady(rootfs) ||
                LinuxDirectProfileStatus.isReady(appContext, rootfs, PROFILE_ID, PROFILE_REVISION))

    suspend fun install(
        onProgress: suspend (AndroidNdkInstallProgress) -> Unit = {},
    ): AndroidNdkInstallResult = withContext(Dispatchers.IO) {
        installMutex.lock()
        try {
            installLocked(onProgress)
        } finally {
            installMutex.unlock()
        }
    }

    private suspend fun installLocked(
        onProgress: suspend (AndroidNdkInstallProgress) -> Unit,
    ): AndroidNdkInstallResult {
        if (distribution != LinuxDistribution.DEBIAN) return AndroidNdkInstallResult.UnsupportedDistribution
        if ("arm64-v8a" !in Build.SUPPORTED_ABIS) {
            return AndroidNdkInstallResult.UnsupportedAbi(Build.SUPPORTED_ABIS.firstOrNull().orEmpty())
        }
        if (isReady()) return AndroidNdkInstallResult.AlreadyReady
        onProgress(AndroidNdkInstallProgress(AndroidNdkInstallStage.CHECKING))
        val androidBuildReady = linuxAndroidBuildReady(rootfs) ||
            LinuxDirectProfileStatus.isReady(
                appContext,
                rootfs,
                "android-build",
                AlpineEnvironmentPaths.ANDROID_BUILD_REVISION,
            )
        if (!androidBuildReady) return AndroidNdkInstallResult.AndroidBuildToolsRequired
        val availableBytes = rootfs.parentFile?.usableSpace ?: rootfs.usableSpace
        if (availableBytes < MIN_AVAILABLE_BYTES) {
            return AndroidNdkInstallResult.InsufficientSpace(MIN_AVAILABLE_BYTES, availableBytes)
        }

        onProgress(AndroidNdkInstallProgress(AndroidNdkInstallStage.INSTALLING))
        val installed = InstallerShellRunner.run(
            command = installCommand(),
            timeoutSeconds = INSTALL_TIMEOUT_SECONDS,
            environment = TerminalEnvironment.DEBIAN,
            linuxRootfsPath = rootfs.absolutePath,
        )
        if (installed.exitCode != 0) {
            AndroidAgentLogger.warn(
                "Android NDK action=install outcome=failed exitCode=${installed.exitCode} outputChars=${installed.output.length}",
            )
            return AndroidNdkInstallResult.Failed(AndroidNdkInstallStage.INSTALLING)
        }

        onProgress(AndroidNdkInstallProgress(AndroidNdkInstallStage.VERIFYING))
        val directRootfs = LinuxEnvironmentPaths.directRootfsTarget(rootfs.absolutePath) != null
        if (!directRootfs && !linuxAndroidNdkReady(rootfs)) {
            return AndroidNdkInstallResult.Failed(AndroidNdkInstallStage.VERIFYING)
        }
        LinuxDirectProfileStatus.markReady(appContext, rootfs, PROFILE_ID, PROFILE_REVISION)
        onProgress(AndroidNdkInstallProgress(AndroidNdkInstallStage.COMPLETE))
        return AndroidNdkInstallResult.Installed
    }

    companion object {
        const val NDK_VERSION = "30.0.16248370"
        const val MARKER_NAME = ".eta-android-ndk-ready"
        const val NDK_RELATIVE_PATH = "root/Android/Sdk/ndk/$NDK_VERSION"
        private const val PROFILE_ID = "android-ndk"
        private const val PROFILE_REVISION = 1
        private const val MIN_AVAILABLE_BYTES = 6L * 1024L * 1024L * 1024L
        private const val INSTALL_TIMEOUT_SECONDS = 1_800L
        private val installMutex = Mutex()

        internal fun clangRelativePath(): String =
            "$NDK_RELATIVE_PATH/toolchains/llvm/prebuilt/linux-aarch64/bin/clang"

        internal fun installCommand(): String = """
            set -e
            . /etc/profile.d/eta-android.sh
            ndk_root="${'$'}ANDROID_SDK_ROOT/ndk/$NDK_VERSION"
            if [ ! -x "${'$'}ndk_root/toolchains/llvm/prebuilt/linux-aarch64/bin/clang" ]; then
              /usr/local/bin/android --no-metrics sdk install ${shellQuote("ndk;$NDK_VERSION")}
            fi
            [ -r "${'$'}ndk_root/source.properties" ] || exit 81
            [ -x "${'$'}ndk_root/toolchains/llvm/prebuilt/linux-aarch64/bin/clang" ] || exit 82
            cat > /$MARKER_NAME <<'ETA_NDK_EOF'
            version=$NDK_VERSION
            ETA_NDK_EOF
            chmod 0644 /$MARKER_NAME
        """.trimIndent()
    }
}
