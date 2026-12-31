package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository
import java.io.File
import java.nio.file.Files
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.TerminalPrivateStorage

/** 两个 Linux rootfs 共用的磁盘布局和就绪判定。 */
internal object LinuxEnvironmentPaths {
    const val READY_MARKER = ".eta-environment-ready"
    const val DIRECT_LINK_MARKER = ".eta-direct-rootfs"

    fun environmentDir(context: Context, distribution: LinuxDistribution): File =
        environmentDir(context, distribution, LinuxEnvironmentSettingsRepository.backend(context, distribution))

    fun environmentDir(context: Context, distribution: LinuxDistribution, backend: LinuxExecutionBackend): File =
        if (backend == LinuxExecutionBackend.CHROOT) {
            File(context.filesDir, "terminal/${distribution.wireName}")
        } else {
            TerminalPrivateStorage.prootEnvironment(context.filesDir, distribution)
        }

    fun rootfsDir(context: Context, distribution: LinuxDistribution): File =
        File(environmentDir(context, distribution), "rootfs")

    fun rootfsDir(context: Context, distribution: LinuxDistribution, backend: LinuxExecutionBackend): File =
        File(environmentDir(context, distribution, backend), "rootfs")

    fun legacyRootfsDir(context: Context, distribution: LinuxDistribution): File =
        rootfsDir(context, distribution, LinuxExecutionBackend.CHROOT)

    fun backendOf(rootfsPath: String?): LinuxExecutionBackend =
        if (TerminalPrivateStorage.isProotPath(rootfsPath)) LinuxExecutionBackend.PROOT else LinuxExecutionBackend.CHROOT

    fun rootfsReady(rootfsPath: String?): Boolean {
        if (rootfsPath.isNullOrBlank()) return false
        val rootfs = File(rootfsPath)
        if (File(rootfs, READY_MARKER).isFile) return true
        return directRootfsTarget(rootfsPath) != null
    }

    fun directRootfsTarget(rootfsPath: String?): String? {
        if (rootfsPath.isNullOrBlank()) return null
        val rootfs = File(rootfsPath)
        if (!runCatching { Files.isSymbolicLink(rootfs.toPath()) }.getOrDefault(false)) return null
        val parent = rootfs.parentFile ?: return null
        val marker = File(parent, DIRECT_LINK_MARKER)
        if (!marker.isFile) return null
        val recordedTarget = runCatching { marker.readText().trim() }.getOrNull()
            ?.takeIf(String::isNotBlank)
            ?: return null
        val linkTarget = runCatching { Files.readSymbolicLink(rootfs.toPath()).toString() }.getOrNull()
            ?: return null
        return recordedTarget.takeIf { linkTarget == it }
    }
}
