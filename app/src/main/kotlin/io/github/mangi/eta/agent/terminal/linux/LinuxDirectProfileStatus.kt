package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import java.io.File
import java.security.MessageDigest

/** Eta-local readiness metadata for profiles installed through a shared external rootfs symlink. */
internal object LinuxDirectProfileStatus {
    private const val PREFS_NAME = "linux_direct_profile_status"

    fun isReady(
        context: Context,
        rootfs: File,
        profileId: String,
        revision: Int,
    ): Boolean {
        val sourcePath = LinuxEnvironmentPaths.directRootfsTarget(rootfs.absolutePath) ?: return false
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(key(sourcePath, profileId), -1) == revision
    }

    fun markReady(
        context: Context,
        rootfs: File,
        profileId: String,
        revision: Int,
    ) {
        val sourcePath = LinuxEnvironmentPaths.directRootfsTarget(rootfs.absolutePath) ?: return
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(key(sourcePath, profileId), revision)
            .apply()
    }

    private fun key(sourcePath: String, profileId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(sourcePath.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        return "$digest:$profileId"
    }
}
