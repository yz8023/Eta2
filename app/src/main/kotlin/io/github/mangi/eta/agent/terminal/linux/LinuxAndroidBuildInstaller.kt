package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import android.os.Build
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.agent.terminal.terminalEnvironment
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

internal enum class AndroidBuildInstallStage {
    CHECKING,
    DOWNLOADING,
    INSTALLING_JAVA,
    ACTIVATING,
    INSTALLING_SDK,
    VERIFYING,
    COMPLETE,
}

internal data class AndroidBuildInstallProgress(
    val stage: AndroidBuildInstallStage,
    val artifactName: String? = null,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
)

internal sealed interface AndroidBuildInstallResult {
    data object AlreadyReady : AndroidBuildInstallResult
    data object UnsupportedDistribution : AndroidBuildInstallResult
    data class UnsupportedAbi(val abi: String) : AndroidBuildInstallResult
    data object EnvironmentNotReady : AndroidBuildInstallResult
    data class InsufficientSpace(val requiredBytes: Long, val availableBytes: Long) : AndroidBuildInstallResult
    data object Installed : AndroidBuildInstallResult
    data class Failed(val stage: AndroidBuildInstallStage) : AndroidBuildInstallResult
}

internal fun linuxAndroidBuildReady(rootfs: File): Boolean {
    val marker = File(rootfs, AlpineEnvironmentPaths.ANDROID_BUILD_MARKER)
    if (!marker.isFile) return false
    val markerMatches = marker.useLines { lines ->
        lines.any { line -> line.trim() == "profile=${AlpineEnvironmentPaths.ANDROID_BUILD_REVISION}" }
    }
    if (!markerMatches) return false
    return listOf(
        "opt/eta/android-build/current/bin/android",
        "opt/eta/android-build/current/bin/android-launcher",
        "root/.android/bin/android-cli",
        "etc/profile.d/eta-android.sh",
        "root/Android/Sdk/platforms/${LinuxAndroidBuildInstaller.DEFAULT_SDK_PLATFORM_DIR}/android.jar",
        "root/Android/Sdk/build-tools/${LinuxAndroidBuildInstaller.DEFAULT_BUILD_TOOLS_DIR}/source.properties",
        "root/Android/Sdk/platform-tools/adb",
        "usr/lib/jvm/java-25-openjdk-arm64/bin/java",
        "usr/lib/jvm/java-25-openjdk-arm64/bin/javac",
    ).all { relativePath -> File(rootfs, relativePath).isFile }
}

/**
 * 为 Debian ARM64 环境安装官方 Android CLI 与最小 Android SDK。
 * Android CLI 自己在启动器内使用 JDK 25；SDK 环境变量写入 Linux profile，
 * Gradle 全局设置不改动，项目构建继续按 Wrapper / AGP 选择 Java。
 */
internal class LinuxAndroidBuildInstaller(
    private val context: Context,
    private val distribution: LinuxDistribution,
    private val artifactDownloader: VerifiedArtifactDownloader = VerifiedArtifactDownloader(),
) {
    private val rootfs = LinuxEnvironmentPaths.rootfsDir(context, distribution)

    fun isReady(): Boolean =
        distribution == LinuxDistribution.DEBIAN &&
            (linuxAndroidBuildReady(rootfs) ||
                LinuxDirectProfileStatus.isReady(
                    context,
                    rootfs,
                    PROFILE_ID,
                    AlpineEnvironmentPaths.ANDROID_BUILD_REVISION,
                ))

    suspend fun install(
        onProgress: suspend (AndroidBuildInstallProgress) -> Unit = {},
    ): AndroidBuildInstallResult {
        installMutex.lock()
        return try {
            installLocked(onProgress)
        } finally {
            installMutex.unlock()
        }
    }

    private suspend fun installLocked(
        onProgress: suspend (AndroidBuildInstallProgress) -> Unit,
    ): AndroidBuildInstallResult = withContext(Dispatchers.IO) {
        if (distribution != LinuxDistribution.DEBIAN) {
            return@withContext AndroidBuildInstallResult.UnsupportedDistribution
        }
        val abis = Build.SUPPORTED_ABIS.toList()
        val artifacts = artifactsFor(distribution, abis)
            ?: return@withContext AndroidBuildInstallResult.UnsupportedAbi(
                abis.firstOrNull().orEmpty().ifBlank { "unknown" },
            )
        if (isReady()) return@withContext AndroidBuildInstallResult.AlreadyReady
        onProgress(AndroidBuildInstallProgress(AndroidBuildInstallStage.CHECKING))
        val directRootfs = LinuxEnvironmentPaths.directRootfsTarget(rootfs.absolutePath) != null
        if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath) ||
            (!directRootfs && !File(rootfs, AlpineEnvironmentPaths.COMMON_TOOLS_MARKER).isFile)
        ) {
            return@withContext AndroidBuildInstallResult.EnvironmentNotReady
        }
        recoverInterruptedInstall(rootfs)
        val availableBytes = rootfs.parentFile?.usableSpace ?: context.filesDir.usableSpace
        if (availableBytes < MIN_AVAILABLE_BYTES) {
            return@withContext AndroidBuildInstallResult.InsufficientSpace(
                requiredBytes = MIN_AVAILABLE_BYTES,
                availableBytes = availableBytes,
            )
        }

        val downloadedArtifacts = linkedMapOf<VerifiedArtifact, File>()
        for (artifact in artifacts) {
            coroutineContext.ensureActive()
            val target = File(AlpineEnvironmentPaths.artifactDir(context), artifact.fileName)
            onProgress(
                AndroidBuildInstallProgress(
                    stage = AndroidBuildInstallStage.DOWNLOADING,
                    artifactName = artifact.id,
                    totalBytes = artifact.sizeBytes,
                ),
            )
            val downloaded = artifactDownloader.download(artifact, target) { downloadedBytes, totalBytes ->
                onProgress(
                    AndroidBuildInstallProgress(
                        stage = AndroidBuildInstallStage.DOWNLOADING,
                        artifactName = artifact.id,
                        downloadedBytes = downloadedBytes,
                        totalBytes = totalBytes,
                    ),
                )
            }
            if (!downloaded) {
                return@withContext AndroidBuildInstallResult.Failed(AndroidBuildInstallStage.DOWNLOADING)
            }
            downloadedArtifacts[artifact] = target
        }

        coroutineContext.ensureActive()
        onProgress(AndroidBuildInstallProgress(AndroidBuildInstallStage.INSTALLING_JAVA))
        if (!installJava(rootfs)) {
            return@withContext AndroidBuildInstallResult.Failed(AndroidBuildInstallStage.INSTALLING_JAVA)
        }

        coroutineContext.ensureActive()
        onProgress(AndroidBuildInstallProgress(AndroidBuildInstallStage.ACTIVATING))
        val staging = AlpineEnvironmentPaths.profileStagingDir(context, PROFILE_ID)
        if (!prepareStaging(staging, downloadedArtifacts) || !activateStaging(rootfs, staging)) {
            staging.deleteRecursively()
            return@withContext AndroidBuildInstallResult.Failed(AndroidBuildInstallStage.ACTIVATING)
        }

        coroutineContext.ensureActive()
        onProgress(AndroidBuildInstallProgress(AndroidBuildInstallStage.INSTALLING_SDK))
        if (!installSdkAndConfigure(rootfs)) {
            rollback(rootfs)
            return@withContext AndroidBuildInstallResult.Failed(AndroidBuildInstallStage.INSTALLING_SDK)
        }

        coroutineContext.ensureActive()
        onProgress(AndroidBuildInstallProgress(AndroidBuildInstallStage.VERIFYING))
        if (!verifyAndMark(rootfs)) {
            rollback(rootfs)
            return@withContext AndroidBuildInstallResult.Failed(AndroidBuildInstallStage.VERIFYING)
        }
        LinuxDirectProfileStatus.markReady(
            context,
            rootfs,
            PROFILE_ID,
            AlpineEnvironmentPaths.ANDROID_BUILD_REVISION,
        )

        cleanupAfterSuccess(rootfs, downloadedArtifacts.values)
        onProgress(AndroidBuildInstallProgress(AndroidBuildInstallStage.COMPLETE))
        AndroidBuildInstallResult.Installed
    }

    private suspend fun recoverInterruptedInstall(rootfs: File) {
        if (File(rootfs, AlpineEnvironmentPaths.ANDROID_BUILD_MARKER).exists()) return
        val profilePrevious = File(rootfs, "opt/eta/android-build/previous")
        val cliPrevious = File(rootfs, "root/.android/bin/android-cli.previous")
        if (profilePrevious.exists() || cliPrevious.exists()) {
            rollback(rootfs)
        }
    }

    private fun prepareStaging(
        staging: File,
        artifacts: Map<VerifiedArtifact, File>,
    ): Boolean = try {
        staging.deleteRecursively()
        val binDir = File(staging, "bin").apply { check(mkdirs()) }
        artifacts.getValue(ANDROID_CLI_LAUNCHER_ARTIFACT)
            .copyTo(File(binDir, "android-launcher"), overwrite = true)
        File(binDir, "android").writeText(ANDROID_CLI_WRAPPER)
        artifacts.getValue(ANDROID_CLI_RUNTIME_ARTIFACT)
            .copyTo(File(staging, "android-cli"), overwrite = true)
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (throwable: Throwable) {
        AndroidAgentLogger.warn(
            "Android build profile action=prepare outcome=failed errorType=${throwable.safeLogType()}",
        )
        staging.deleteRecursively()
        false
    }

    private suspend fun installJava(rootfs: File): Boolean {
        val result = InstallerShellRunner.run(
            command = linuxApkJavaInstallCommand(LinuxDistribution.DEBIAN),
            timeoutSeconds = INSTALL_TIMEOUT_SECONDS,
            environment = LinuxDistribution.DEBIAN.terminalEnvironment,
            linuxRootfsPath = rootfs.absolutePath,
        )
        val launchFailure = LinuxLaunchDiagnostics.extractFailureTag(result.exitCode, result.output)
        AndroidAgentLogger.info(
            "Android build profile action=install_java " +
                "outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} outputChars=${result.output.length}" +
                (launchFailure?.let { " failure=$it" }.orEmpty()),
        )
        return result.exitCode == 0
    }

    private suspend fun activateStaging(rootfs: File, staging: File): Boolean {
        if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            return activateRootless(rootfs, staging)
        }
        val profileRoot = File(rootfs, "opt/eta/android-build")
        val current = File(profileRoot, "current")
        val installing = File(profileRoot, "current.installing")
        val previous = File(profileRoot, "previous")
        val cliCacheBin = File(rootfs, "root/.android/bin")
        val cliCacheBinary = File(cliCacheBin, "android-cli")
        val cliCacheBackup = File(cliCacheBin, "android-cli.previous")
        val localBin = File(rootfs, "usr/local/bin")
        val command = """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            "${'$'}eta_busybox" mkdir -p ${shellQuote(profileRoot.absolutePath)} ${shellQuote(cliCacheBin.absolutePath)} ${shellQuote(localBin.absolutePath)} || exit 70
            eta_android_link=${shellQuote(File(localBin, "android").absolutePath)}
            if [ -e "${'$'}eta_android_link" ] || [ -L "${'$'}eta_android_link" ]; then
              [ -L "${'$'}eta_android_link" ] || exit 77
              [ "${'$'}("${'$'}eta_busybox" readlink "${'$'}eta_android_link" 2>/dev/null)" = "$ANDROID_SYMLINK_TARGET" ] || exit 77
            fi
            "${'$'}eta_busybox" rm -rf ${shellQuote(installing.absolutePath)} ${shellQuote(previous.absolutePath)}
            "${'$'}eta_busybox" rm -f ${shellQuote(cliCacheBackup.absolutePath)}
            "${'$'}eta_busybox" mv ${shellQuote(staging.absolutePath)} ${shellQuote(installing.absolutePath)} || exit 71
            "${'$'}eta_busybox" chmod 0755 \
              ${shellQuote(File(installing, "bin/android-launcher").absolutePath)} \
              ${shellQuote(File(installing, "bin/android").absolutePath)} \
              ${shellQuote(File(installing, "android-cli").absolutePath)} || exit 72
            if [ -f ${shellQuote(cliCacheBinary.absolutePath)} ]; then
              "${'$'}eta_busybox" mv ${shellQuote(cliCacheBinary.absolutePath)} ${shellQuote(cliCacheBackup.absolutePath)} || exit 73
            fi
            "${'$'}eta_busybox" mv ${shellQuote(File(installing, "android-cli").absolutePath)} ${shellQuote(cliCacheBinary.absolutePath)} || {
              if [ -f ${shellQuote(cliCacheBackup.absolutePath)} ]; then
                "${'$'}eta_busybox" mv ${shellQuote(cliCacheBackup.absolutePath)} ${shellQuote(cliCacheBinary.absolutePath)}
              fi
              exit 73
            }
            eta_link_commands() {
              "${'$'}eta_busybox" rm -f "${'$'}eta_android_link"
              "${'$'}eta_busybox" ln -s "$ANDROID_SYMLINK_TARGET" "${'$'}eta_android_link" || return 1
            }
            eta_restore_previous() {
              "${'$'}eta_busybox" rm -rf ${shellQuote(current.absolutePath)}
              if [ -f ${shellQuote(cliCacheBackup.absolutePath)} ]; then
                "${'$'}eta_busybox" rm -f ${shellQuote(cliCacheBinary.absolutePath)}
                "${'$'}eta_busybox" mv ${shellQuote(cliCacheBackup.absolutePath)} ${shellQuote(cliCacheBinary.absolutePath)} || true
              elif [ ! -d ${shellQuote(previous.absolutePath)} ]; then
                "${'$'}eta_busybox" rm -f ${shellQuote(cliCacheBinary.absolutePath)}
              fi
              if [ -d ${shellQuote(previous.absolutePath)} ]; then
                "${'$'}eta_busybox" mv ${shellQuote(previous.absolutePath)} ${shellQuote(current.absolutePath)}
                eta_link_commands || true
              elif [ -L "${'$'}eta_android_link" ] && \
                [ "${'$'}("${'$'}eta_busybox" readlink "${'$'}eta_android_link" 2>/dev/null)" = "$ANDROID_SYMLINK_TARGET" ]; then
                "${'$'}eta_busybox" rm -f "${'$'}eta_android_link"
              fi
            }
            if [ -d ${shellQuote(current.absolutePath)} ]; then
              "${'$'}eta_busybox" mv ${shellQuote(current.absolutePath)} ${shellQuote(previous.absolutePath)} || exit 74
            fi
            "${'$'}eta_busybox" mv ${shellQuote(installing.absolutePath)} ${shellQuote(current.absolutePath)} || {
              eta_restore_previous
              exit 75
            }
            eta_link_commands || {
              eta_restore_previous
              exit 76
            }
            "${'$'}eta_busybox" rm -f ${shellQuote(File(rootfs, AlpineEnvironmentPaths.ANDROID_BUILD_MARKER).absolutePath)}
        """.trimIndent()
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = 60,
            environment = TerminalEnvironment.ANDROID,
        )
        AndroidAgentLogger.info(
            "Android build profile action=activate " +
                "outcome=${if (result.exitCode == 0) "succeeded" else "failed"} exitCode=${result.exitCode}",
        )
        return result.exitCode == 0
    }

    private fun activateRootless(rootfs: File, staging: File): Boolean {
        val profileRoot = File(rootfs, "opt/eta/android-build").apply { mkdirs() }
        val current = File(profileRoot, "current")
        val previous = File(profileRoot, "previous")
        val cliCacheBin = File(rootfs, "root/.android/bin").apply { mkdirs() }
        val cliCacheBinary = File(cliCacheBin, "android-cli")
        val cliCacheBackup = File(cliCacheBin, "android-cli.previous")
        val localBin = File(rootfs, "usr/local/bin").apply { mkdirs() }
        val linkPath = File(localBin, "android").toPath()
        val managedLink = Paths.get(ANDROID_SYMLINK_TARGET)
        if (
            Files.exists(linkPath, java.nio.file.LinkOption.NOFOLLOW_LINKS) &&
            (!Files.isSymbolicLink(linkPath) || Files.readSymbolicLink(linkPath) != managedLink)
        ) {
            return false
        }
        if (previous.exists() && !previous.deleteRecursively()) return false
        if (current.exists() && !current.renameTo(previous)) return false
        try {
            val stagedCli = File(staging, "android-cli")
            check(stagedCli.setExecutable(true, false))
            if (cliCacheBackup.exists()) check(cliCacheBackup.delete())
            if (cliCacheBinary.exists()) check(cliCacheBinary.renameTo(cliCacheBackup))
            if (!stagedCli.renameTo(cliCacheBinary)) {
                stagedCli.copyTo(cliCacheBinary, overwrite = true)
                stagedCli.delete()
            }
            check(cliCacheBinary.setExecutable(true, false))
            if (!staging.renameTo(current)) throw java.io.IOException("无法激活 Android 构建工具目录")
            listOf("bin/android-launcher", "bin/android").forEach {
                if (!File(current, it).setExecutable(true, false)) throw java.io.IOException("无法设置工具权限")
            }
            Files.deleteIfExists(linkPath)
            Files.createSymbolicLink(linkPath, managedLink)
            File(rootfs, AlpineEnvironmentPaths.ANDROID_BUILD_MARKER).delete()
            return true
        } catch (_: Throwable) {
            val hadPreviousProfile = previous.exists()
            current.deleteRecursively()
            if (cliCacheBackup.exists()) {
                cliCacheBinary.delete()
                cliCacheBackup.renameTo(cliCacheBinary)
            } else if (!hadPreviousProfile) {
                cliCacheBinary.delete()
            }
            if (previous.exists()) {
                previous.renameTo(current)
                if (Files.isSymbolicLink(linkPath) && Files.readSymbolicLink(linkPath) == managedLink) {
                    Files.deleteIfExists(linkPath)
                }
                Files.createSymbolicLink(linkPath, managedLink)
            } else if (Files.isSymbolicLink(linkPath) && Files.readSymbolicLink(linkPath) == managedLink) {
                Files.deleteIfExists(File(localBin, "android").toPath())
            }
            return false
        }
    }

    private suspend fun installSdkAndConfigure(rootfs: File): Boolean {
        val command = installSdkAndConfigureCommand()
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = INSTALL_TIMEOUT_SECONDS,
            environment = LinuxDistribution.DEBIAN.terminalEnvironment,
            linuxRootfsPath = rootfs.absolutePath,
        )
        val launchFailure = LinuxLaunchDiagnostics.extractFailureTag(result.exitCode, result.output)
        AndroidAgentLogger.info(
            "Android build profile action=install_sdk " +
                "outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} outputChars=${result.output.length}" +
                (launchFailure?.let { " failure=$it" }.orEmpty()),
        )
        return result.exitCode == 0
    }

    private suspend fun verifyAndMark(rootfs: File): Boolean {
        val result = InstallerShellRunner.run(
            command = verifyAndMarkCommand(),
            timeoutSeconds = 120,
            environment = LinuxDistribution.DEBIAN.terminalEnvironment,
            linuxRootfsPath = rootfs.absolutePath,
        )
        AndroidAgentLogger.info(
            "Android build profile action=verify " +
                "outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} outputChars=${result.output.length}",
        )
        return result.exitCode == 0
    }

    private suspend fun rollback(rootfs: File) {
        val profileRoot = File(rootfs, "opt/eta/android-build")
        val current = File(profileRoot, "current")
        val previous = File(profileRoot, "previous")
        val cliCacheBinary = File(rootfs, "root/.android/bin/android-cli")
        val cliCacheBackup = File(rootfs, "root/.android/bin/android-cli.previous")
        val localAndroid = File(rootfs, "usr/local/bin/android")
        if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            val hadPreviousProfile = previous.exists()
            current.deleteRecursively()
            File(rootfs, AlpineEnvironmentPaths.ANDROID_BUILD_MARKER).delete()
            if (cliCacheBackup.exists()) {
                cliCacheBinary.delete()
                cliCacheBackup.renameTo(cliCacheBinary)
            } else if (!hadPreviousProfile) {
                cliCacheBinary.delete()
            }
            if (previous.exists()) {
                previous.renameTo(current)
            } else if (Files.isSymbolicLink(localAndroid.toPath()) &&
                Files.readSymbolicLink(localAndroid.toPath()) == Paths.get(ANDROID_SYMLINK_TARGET)
            ) {
                Files.deleteIfExists(localAndroid.toPath())
            }
            return
        }
        val command = """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            "${'$'}eta_busybox" rm -rf ${shellQuote(current.absolutePath)}
            "${'$'}eta_busybox" rm -f ${shellQuote(File(rootfs, AlpineEnvironmentPaths.ANDROID_BUILD_MARKER).absolutePath)}
            if [ -f ${shellQuote(cliCacheBackup.absolutePath)} ]; then
              "${'$'}eta_busybox" rm -f ${shellQuote(cliCacheBinary.absolutePath)}
              "${'$'}eta_busybox" mv ${shellQuote(cliCacheBackup.absolutePath)} ${shellQuote(cliCacheBinary.absolutePath)}
            elif [ ! -d ${shellQuote(previous.absolutePath)} ]; then
              "${'$'}eta_busybox" rm -f ${shellQuote(cliCacheBinary.absolutePath)}
            fi
            if [ -d ${shellQuote(previous.absolutePath)} ]; then
              "${'$'}eta_busybox" mv ${shellQuote(previous.absolutePath)} ${shellQuote(current.absolutePath)}
            elif [ -L ${shellQuote(localAndroid.absolutePath)} ] && \
              [ "${'$'}("${'$'}eta_busybox" readlink ${shellQuote(localAndroid.absolutePath)} 2>/dev/null)" = "$ANDROID_SYMLINK_TARGET" ]; then
              "${'$'}eta_busybox" rm -f ${shellQuote(localAndroid.absolutePath)}
            fi
        """.trimIndent()
        InstallerShellRunner.run(command, 30, TerminalEnvironment.ANDROID)
    }

    private suspend fun cleanupAfterSuccess(rootfs: File, artifacts: Collection<File>) {
        artifacts.forEach(File::delete)
        val previous = File(rootfs, "opt/eta/android-build/previous")
        val cliCacheBackup = File(rootfs, "root/.android/bin/android-cli.previous")
        if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            previous.deleteRecursively()
            cliCacheBackup.delete()
            return
        }
        val command = """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            "${'$'}eta_busybox" rm -rf ${shellQuote(previous.absolutePath)}
            "${'$'}eta_busybox" rm -f ${shellQuote(cliCacheBackup.absolutePath)}
        """.trimIndent()
        InstallerShellRunner.run(command, 30, TerminalEnvironment.ANDROID)
    }

    companion object {
        private const val PROFILE_ID = "android-build"
        private const val INSTALL_TIMEOUT_SECONDS = 900L

        internal const val ANDROID_CLI_VERSION = "1.1.17205650"
        internal const val DEFAULT_SDK_PLATFORM = "platforms/android-37.2"
        internal const val DEFAULT_SDK_PLATFORM_DIR = "android-37.2"
        internal const val DEFAULT_BUILD_TOOLS = "build-tools/36.0.0"
        internal const val DEFAULT_BUILD_TOOLS_DIR = "36.0.0"
        internal const val ANDROID_SDK_ROOT = "/root/Android/Sdk"
        internal const val JAVA_25_HOME = "/usr/lib/jvm/java-25-openjdk-arm64"
        internal const val MIN_AVAILABLE_BYTES = 1536L * 1024L * 1024L
        internal const val ANDROID_SYMLINK_TARGET =
            "../../../opt/eta/android-build/current/bin/android"

        private val installMutex = Mutex()

        internal val ANDROID_CLI_LAUNCHER_ARTIFACT = VerifiedArtifact(
            id = "android-cli-launcher",
            version = ANDROID_CLI_VERSION,
            fileName = "android-cli-launcher-$ANDROID_CLI_VERSION-linux_arm64",
            url = "https://dl.google.com/android/cli/$ANDROID_CLI_VERSION/linux_arm64/android",
            sha256 = "5445dc858cd1f92ffb6c1dfed8e24c99f60784f8fb9fd94992b7b93681b9149b",
            sizeBytes = 5_546_048L,
        )

        internal val ANDROID_CLI_RUNTIME_ARTIFACT = VerifiedArtifact(
            id = "android-cli",
            version = ANDROID_CLI_VERSION,
            fileName = "android-cli-$ANDROID_CLI_VERSION-linux_arm64",
            url = "https://dl.google.com/android/cli/$ANDROID_CLI_VERSION/linux_arm64/android-cli",
            sha256 = "689c8f9ea8ea8d98bd62840ae5e18268aa332ba8219b0156514828d293ae185a",
            sizeBytes = 65_230_776L,
        )

        internal val ARTIFACTS = listOf(
            ANDROID_CLI_LAUNCHER_ARTIFACT,
            ANDROID_CLI_RUNTIME_ARTIFACT,
        )

        internal fun artifactsFor(
            distribution: LinuxDistribution,
            abis: List<String>,
        ): List<VerifiedArtifact>? {
            if (distribution != LinuxDistribution.DEBIAN) return null
            if ("arm64-v8a" !in abis) return null
            return ARTIFACTS
        }

        internal val ANDROID_ENV_PROFILE_SCRIPT = """
            export ANDROID_HOME="${'$'}{ANDROID_HOME:-$ANDROID_SDK_ROOT}"
            export ANDROID_SDK_ROOT="${'$'}{ANDROID_SDK_ROOT:-${'$'}ANDROID_HOME}"
            export PATH="${'$'}ANDROID_HOME/platform-tools:${'$'}PATH"
        """.trimIndent() + "\n"

        internal val ANDROID_CLI_WRAPPER = """
            #!/bin/sh
            export ANDROID_HOME="${'$'}{ANDROID_HOME:-$ANDROID_SDK_ROOT}"
            export ANDROID_SDK_ROOT="${'$'}{ANDROID_SDK_ROOT:-${'$'}ANDROID_HOME}"
            # Android CLI uses its own JDK. This is intentionally scoped to this launcher;
            # Gradle in the user's project keeps the Java version selected for that project.
            export JAVA_HOME="$JAVA_25_HOME"
            export PATH="${'$'}JAVA_HOME/bin:${'$'}PATH"
            exec /opt/eta/android-build/current/bin/android-launcher "${'$'}@"
        """.trimIndent() + "\n"

        internal fun installSdkAndConfigureCommand(): String {
            return buildString {
                appendLine("set -e")
                appendLine("mkdir -p /etc/profile.d $ANDROID_SDK_ROOT")
                appendLine("cat > /etc/profile.d/eta-android.sh <<'ETA_ANDROID_PROFILE_EOF'")
                appendLine(ANDROID_ENV_PROFILE_SCRIPT.trimEnd())
                appendLine("ETA_ANDROID_PROFILE_EOF")
                appendLine("chmod 0644 /etc/profile.d/eta-android.sh")
                appendLine("if [ ! -f /root/.bashrc ] || ! grep -Fq '/etc/profile.d/eta-android.sh' /root/.bashrc; then")
                appendLine("  printf '\\n[ -r /etc/profile.d/eta-android.sh ] && . /etc/profile.d/eta-android.sh\\n' >> /root/.bashrc")
                appendLine("fi")
                appendLine(". /etc/profile.d/eta-android.sh")
                appendLine("eta_sdk_missing=\"\"")
                appendLine("if [ ! -f $ANDROID_SDK_ROOT/platforms/$DEFAULT_SDK_PLATFORM_DIR/android.jar ]; then")
                appendLine("  eta_sdk_missing=\"\$eta_sdk_missing $DEFAULT_SDK_PLATFORM\"")
                appendLine("fi")
                appendLine("if [ ! -f $ANDROID_SDK_ROOT/build-tools/$DEFAULT_BUILD_TOOLS_DIR/source.properties ]; then")
                appendLine("  eta_sdk_missing=\"\$eta_sdk_missing $DEFAULT_BUILD_TOOLS\"")
                appendLine("fi")
                appendLine("if [ ! -x $ANDROID_SDK_ROOT/platform-tools/adb ]; then")
                appendLine("  eta_sdk_missing=\"\$eta_sdk_missing platform-tools\"")
                appendLine("fi")
                appendLine("if [ -n \"\$eta_sdk_missing\" ]; then")
                appendLine("  (yes 2>/dev/null || true) | /usr/local/bin/android --no-metrics sdk install \$eta_sdk_missing")
                append("fi")
            }
        }

        internal fun verifyAndMarkCommand(): String = """
            rm -f /${AlpineEnvironmentPaths.ANDROID_BUILD_MARKER}
            [ -r /etc/profile.d/eta-android.sh ] || exit 80
            . /etc/profile.d/eta-android.sh
            [ -x $JAVA_25_HOME/bin/java ] || exit 81
            [ -x $JAVA_25_HOME/bin/javac ] || exit 82
            $JAVA_25_HOME/bin/java -version >/dev/null 2>&1 || exit 81
            $JAVA_25_HOME/bin/javac -version >/dev/null 2>&1 || exit 82
            /usr/local/bin/android --no-metrics info >/dev/null 2>&1 || exit 83
            [ -f $ANDROID_SDK_ROOT/platforms/$DEFAULT_SDK_PLATFORM_DIR/android.jar ] || exit 84
            [ -f $ANDROID_SDK_ROOT/build-tools/$DEFAULT_BUILD_TOOLS_DIR/source.properties ] || exit 85
            [ -x $ANDROID_SDK_ROOT/platform-tools/adb ] || exit 86
            cat > /${AlpineEnvironmentPaths.ANDROID_BUILD_MARKER} <<'ETA_ANDROID_BUILD_EOF'
            profile=${AlpineEnvironmentPaths.ANDROID_BUILD_REVISION}
            cli=$ANDROID_CLI_VERSION
            platform=$DEFAULT_SDK_PLATFORM_DIR
            build_tools=$DEFAULT_BUILD_TOOLS_DIR
            ETA_ANDROID_BUILD_EOF
            chmod 0644 /${AlpineEnvironmentPaths.ANDROID_BUILD_MARKER} || exit 87
        """.trimIndent()
    }
}
