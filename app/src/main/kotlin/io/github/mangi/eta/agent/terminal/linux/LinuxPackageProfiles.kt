package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.agent.terminal.terminalEnvironment

internal enum class PackageProfileInstallStage {
    CHECKING,
    DOWNLOADING,
    INSTALLING,
    COMPLETE,
}

internal data class PackageProfileInstallProgress(
    val stage: PackageProfileInstallStage,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
)

internal sealed interface PackageProfileInstallResult {
    data object AlreadyReady : PackageProfileInstallResult
    data object EnvironmentNotReady : PackageProfileInstallResult

    /** 依赖的 profile 尚未安装，按依赖链先装它。 */
    data class DependencyMissing(val profileId: String) : PackageProfileInstallResult
    data object Installed : PackageProfileInstallResult
    data class Failed(val stage: PackageProfileInstallStage) : PackageProfileInstallResult
}

internal data class LinuxPackageSpec(
    val packages: List<String> = emptyList(),
    val managedTool: ManagedLinuxTool? = null,
    val setupScript: String? = null,
)

internal data class LinuxPackageProfile(
    val id: String,
    val markerName: String,
    val revision: Int,
    val specs: Map<LinuxDistribution, LinuxPackageSpec>,
    /** 安装前必须就绪的前置 profile。 */
    val dependsOn: LinuxPackageProfile? = null,
) {
    fun spec(distribution: LinuxDistribution): LinuxPackageSpec = requireNotNull(specs[distribution])
}

internal object LinuxPackageProfiles {
    val PYTHON = LinuxPackageProfile(
        id = "python",
        markerName = AlpineEnvironmentPaths.PYTHON_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.PYTHON_TOOLS_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(
                managedTool = ManagedLinuxTool.UV,
                setupScript = """
                    UV_PYTHON_INSTALL_DIR=/opt/eta/python UV_PYTHON_BIN_DIR=/usr/local/bin UV_PYTHON_INSTALL_BIN=1 uv python install --default --force
                """.trimIndent(),
            ),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(
                managedTool = ManagedLinuxTool.UV,
                setupScript = """
                    UV_PYTHON_INSTALL_DIR=/opt/eta/python UV_PYTHON_BIN_DIR=/usr/local/bin UV_PYTHON_INSTALL_BIN=1 uv python install --default --force
                """.trimIndent(),
            ),
        ),
    )
    val NODE = LinuxPackageProfile(
        id = "node",
        markerName = AlpineEnvironmentPaths.NODE_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.NODE_TOOLS_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(
                // 官方 musl 构建由 PinnedLinuxToolInstaller 安装到 /opt/eta/node，
                // 避免 apk 的 nodejs-current 版本落后于 REA 的 engines 要求。
                managedTool = ManagedLinuxTool.NODE,
            ),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(
                // Node 官方 arm64 二进制链接 libatomic.so.1，归档安装不含系统依赖，需补装。
                packages = listOf("libatomic1"),
                managedTool = ManagedLinuxTool.NODE,
            ),
        ),
    )
    val SSH = LinuxPackageProfile(
        id = "ssh",
        markerName = AlpineEnvironmentPaths.SSH_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.SSH_TOOLS_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(
                packages = listOf("openssh"),
                setupScript = "ssh-keygen -A >/dev/null 2>&1 || true",
            ),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(
                packages = listOf("openssh-client", "openssh-server"),
                setupScript = "ssh-keygen -A >/dev/null 2>&1 || true",
            ),
        ),
    )
    val GIT = LinuxPackageProfile(
        id = "git",
        markerName = AlpineEnvironmentPaths.GIT_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.GIT_TOOLS_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(packages = listOf("git", "git-lfs")),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(packages = listOf("git", "git-lfs")),
        ),
    )
    val COMPILER = LinuxPackageProfile(
        id = "compiler",
        markerName = AlpineEnvironmentPaths.COMPILER_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.COMPILER_TOOLS_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(
                packages = listOf(
                    "build-base", "cmake", "go", "rust", "cargo", "sqlite", "sqlite-dev",
                    "autoconf", "automake", "libtool", "pkgconf", "openssl-dev", "zlib-dev",
                ),
            ),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(
                packages = listOf(
                    "build-essential", "cmake", "golang-go", "rustc", "cargo", "sqlite3",
                    "libsqlite3-dev", "autoconf", "automake", "libtool", "pkg-config",
                    "libssl-dev", "zlib1g-dev",
                ),
            ),
        ),
    )
    val MEDIA = LinuxPackageProfile(
        id = "media",
        markerName = AlpineEnvironmentPaths.MEDIA_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.MEDIA_TOOLS_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(packages = listOf("ffmpeg", "imagemagick")),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(packages = listOf("ffmpeg", "imagemagick")),
        ),
    )
    val CLI = LinuxPackageProfile(
        id = "cli",
        markerName = AlpineEnvironmentPaths.CLI_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.CLI_TOOLS_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(
                packages = listOf(
                    "curl", "wget", "jq", "ripgrep", "fd", "zip", "unzip", "tar", "xz",
                    "tmux", "htop", "tree", "nano", "vim", "rsync", "nmap",
                ),
            ),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(
                packages = listOf(
                    "curl", "wget", "jq", "ripgrep", "fd-find", "zip", "unzip", "tar", "xz-utils",
                    "tmux", "htop", "tree", "nano", "vim", "rsync", "nmap",
                ),
                setupScript = "ln -sf /usr/bin/fdfind /usr/local/bin/fd",
            ),
        ),
    )
    val ALL = listOf(PYTHON, NODE, SSH, GIT, COMPILER, MEDIA, CLI)
}

/** Refresh package helpers and install only missing packages for partial/older environments. */
internal fun linuxEnsurePackagesCommand(
    distribution: LinuxDistribution,
    packages: List<String>,
): String {
    require(packages.isNotEmpty())
    val requested = packages.joinToString(" ", transform = ::shellQuote)
    val installedCheck = when (distribution) {
        LinuxDistribution.ALPINE -> "apk info -e \"\$eta_pkg\" >/dev/null 2>&1"
        LinuxDistribution.DEBIAN ->
            "dpkg-query -W -f='\${Status}' \"\$eta_pkg\" 2>/dev/null | grep -qx 'install ok installed'"
    }
    val helperPath = when (distribution) {
        LinuxDistribution.ALPINE -> "/usr/local/bin/eta-apk"
        LinuxDistribution.DEBIAN -> "/usr/local/bin/eta-apt"
    }
    val helperContents = when (distribution) {
        LinuxDistribution.ALPINE -> AlpineEnvironmentInstaller.apkMirrorScript()
        LinuxDistribution.DEBIAN -> DebianEnvironmentInstaller.aptMirrorScript()
    }
    return buildString {
        appendLine("set -e")
        appendLine("eta_missing=\"\"")
        appendLine("for eta_pkg in $requested; do")
        appendLine("  if ! $installedCheck; then eta_missing=\"\$eta_missing \$eta_pkg\"; fi")
        appendLine("done")
        appendLine("if [ -z \"\$eta_missing\" ]; then exit 0; fi")
        appendLine("mkdir -p /usr/local/bin")
        appendLine("cat > ${shellQuote("$helperPath.eta.tmp")} <<'ETA_PACKAGE_HELPER_EOF'")
        appendLine(helperContents.trimEnd())
        appendLine("ETA_PACKAGE_HELPER_EOF")
        appendLine("chmod 0755 ${shellQuote("$helperPath.eta.tmp")}")
        appendLine("mv ${shellQuote("$helperPath.eta.tmp")} ${shellQuote(helperPath)}")
        append("exec ${shellQuote(helperPath)} install \$eta_missing")
    }
}

internal fun linuxPackageProfileReady(rootfs: File, profile: LinuxPackageProfile): Boolean {
    val marker = File(rootfs, profile.markerName)
    if (!marker.isFile) return false
    return marker.useLines { lines ->
        lines.any { line -> line.trim() == "profile=${profile.revision}" }
    }
}

/** 为当前选中的发行版按需安装单个工具 profile；成功后只写对应完成标记。 */
internal class LinuxPackageProfileInstaller(
    private val context: Context,
    private val distribution: LinuxDistribution,
    private val profile: LinuxPackageProfile,
) {
    private val rootfs = LinuxEnvironmentPaths.rootfsDir(context, distribution)
    private val managedToolInstaller = PinnedLinuxToolInstaller(context)

    fun isReady(): Boolean {
        if (linuxPackageProfileReady(rootfs, profile)) return true
        return LinuxDirectProfileStatus.isReady(context, rootfs, profile.id, profile.revision)
    }

    suspend fun install(
        onProgress: suspend (PackageProfileInstallProgress) -> Unit = {},
    ): PackageProfileInstallResult {
        installMutex.lock()
        return try {
            installLocked(onProgress)
        } finally {
            installMutex.unlock()
        }
    }

    private suspend fun installLocked(
        onProgress: suspend (PackageProfileInstallProgress) -> Unit,
    ): PackageProfileInstallResult = withContext(Dispatchers.IO) {
        if (isReady()) return@withContext PackageProfileInstallResult.AlreadyReady
        onProgress(PackageProfileInstallProgress(PackageProfileInstallStage.CHECKING))
        val directRootfs = LinuxEnvironmentPaths.directRootfsTarget(rootfs.absolutePath) != null
        if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath) ||
            (!directRootfs && !File(rootfs, AlpineEnvironmentPaths.COMMON_TOOLS_MARKER).isFile)
        ) {
            return@withContext PackageProfileInstallResult.EnvironmentNotReady
        }
        profile.dependsOn?.let { dependency ->
            if (!linuxPackageProfileReady(rootfs, dependency)) {
                return@withContext PackageProfileInstallResult.DependencyMissing(dependency.id)
            }
        }

        val spec = profile.spec(distribution)
        spec.managedTool?.let { tool ->
            val installed = managedToolInstaller.install(
                tool = tool,
                distribution = distribution,
                rootfs = rootfs,
            ) { downloadedBytes, totalBytes ->
                onProgress(
                    PackageProfileInstallProgress(
                        stage = PackageProfileInstallStage.DOWNLOADING,
                        downloadedBytes = downloadedBytes,
                        totalBytes = totalBytes,
                    ),
                )
            }
            if (!installed) {
                return@withContext PackageProfileInstallResult.Failed(
                    PackageProfileInstallStage.DOWNLOADING,
                )
            }
        }

        onProgress(PackageProfileInstallProgress(PackageProfileInstallStage.INSTALLING))
        if (spec.packages.isNotEmpty()) {
            val installResult = InstallerShellRunner.run(
                command = linuxEnsurePackagesCommand(distribution, spec.packages),
                timeoutSeconds = INSTALL_TIMEOUT_SECONDS,
                environment = distribution.terminalEnvironment,
                linuxRootfsPath = rootfs.absolutePath,
            )
            if (installResult.exitCode != 0) {
                val launchFailure = LinuxLaunchDiagnostics.extractFailureTag(installResult.exitCode, installResult.output)
                AndroidAgentLogger.info(
                    "Package profile action=install_packages distribution=${distribution.wireName} profile=${profile.id} " +
                        "outcome=failed exitCode=${installResult.exitCode} outputChars=${installResult.output.length}" +
                        (launchFailure?.let { " failure=$it" }.orEmpty()),
                )
                return@withContext PackageProfileInstallResult.Failed(
                    PackageProfileInstallStage.INSTALLING,
                )
            }
        }

        val activateCommand = buildString {
            append("set -e\n")
            spec.setupScript?.let { script -> append(script).append('\n') }
            append("cat > /").append(profile.markerName).append(" <<'ETA_PROFILE_EOF'\n")
            append("profile=").append(profile.revision).append('\n')
            append("ETA_PROFILE_EOF\n")
            append("chmod 0644 /").append(profile.markerName).append(" || exit 71")
        }
        val result = InstallerShellRunner.run(
            command = activateCommand,
            timeoutSeconds = INSTALL_TIMEOUT_SECONDS,
            environment = distribution.terminalEnvironment,
            linuxRootfsPath = rootfs.absolutePath,
        )
        val launchFailure = LinuxLaunchDiagnostics.extractFailureTag(result.exitCode, result.output)
        AndroidAgentLogger.info(
            "Package profile action=activate distribution=${distribution.wireName} profile=${profile.id} " +
                "outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} outputChars=${result.output.length}" +
                (launchFailure?.let { " failure=$it" }.orEmpty()),
        )
        if (result.exitCode != 0) {
            return@withContext PackageProfileInstallResult.Failed(PackageProfileInstallStage.INSTALLING)
        }

        onProgress(PackageProfileInstallProgress(PackageProfileInstallStage.COMPLETE))
        LinuxDirectProfileStatus.markReady(context, rootfs, profile.id, profile.revision)
        PackageProfileInstallResult.Installed
    }

    companion object {
        private const val INSTALL_TIMEOUT_SECONDS = 600L
        private val installMutex = Mutex()
    }
}
