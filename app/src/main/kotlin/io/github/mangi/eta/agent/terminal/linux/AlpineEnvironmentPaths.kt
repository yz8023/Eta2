package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import java.io.File
import io.github.mangi.eta.agent.terminal.LinuxDistribution

/** Eta 管理的 Linux 工具环境路径；内部历史包名不参与对外展示。 */
internal object AlpineEnvironmentPaths {
    const val READY_MARKER = LinuxEnvironmentPaths.READY_MARKER
    const val COMMON_TOOLS_MARKER = ".eta-common-tools-ready"
    const val APK_ANALYSIS_MARKER = ".eta-apk-analysis-ready"
    const val ANDROID_BUILD_MARKER = ".eta-android-build-ready"
    const val PYTHON_TOOLS_MARKER = ".eta-python-tools-ready"
    const val NODE_TOOLS_MARKER = ".eta-node-tools-ready"
    const val SSH_TOOLS_MARKER = ".eta-ssh-tools-ready"
    const val GIT_TOOLS_MARKER = ".eta-git-tools-ready"
    const val COMPILER_TOOLS_MARKER = ".eta-compiler-tools-ready"
    const val MEDIA_TOOLS_MARKER = ".eta-media-tools-ready"
    const val CLI_TOOLS_MARKER = ".eta-cli-tools-ready"
    const val TOOLSET_REVISION = 1
    // Revision 2 bundles pinned ARM64 AAPT2 and enables Apktool resource rebuilding.
    const val APK_ANALYSIS_REVISION = 2
    const val ANDROID_BUILD_REVISION = 1
    const val PYTHON_TOOLS_REVISION = 1
    // revision 2：Debian 规格补装 libatomic1，已就绪环境需重走安装补齐依赖。
    const val NODE_TOOLS_REVISION = 2
    const val SSH_TOOLS_REVISION = 1
    const val GIT_TOOLS_REVISION = 1
    const val COMPILER_TOOLS_REVISION = 1
    const val MEDIA_TOOLS_REVISION = 1
    const val CLI_TOOLS_REVISION = 1

    fun environmentDir(context: Context): File =
        LinuxEnvironmentPaths.environmentDir(context, LinuxDistribution.ALPINE)

    fun rootfsDir(context: Context): File =
        LinuxEnvironmentPaths.rootfsDir(context, LinuxDistribution.ALPINE)

    fun artifactDir(context: Context): File =
        File(context.cacheDir, "linux-installer/artifacts")

    fun profileStagingDir(context: Context, profile: String): File =
        File(context.cacheDir, "linux-installer/profiles/$profile.installing")

    fun rootfsReady(rootfsPath: String?): Boolean {
        return LinuxEnvironmentPaths.rootfsReady(rootfsPath)
    }

    fun commonToolsReady(rootfsPath: String?): Boolean {
        if (!rootfsReady(rootfsPath)) return false
        val marker = File(rootfsPath, COMMON_TOOLS_MARKER)
        if (!marker.isFile) return false
        return runCatching {
            marker.useLines { lines ->
                lines.any { line -> line.trim() == "toolset=$TOOLSET_REVISION" }
            }
        }.getOrDefault(false)
    }

}
