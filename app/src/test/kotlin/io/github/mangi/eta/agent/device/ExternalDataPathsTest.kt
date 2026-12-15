package io.github.mangi.eta.agent.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalDataPathsTest {
    @Test
    fun parsesLegacyDataPath() {
        assertEquals("com.example.app", ExternalDataPaths.packageName("/data/data/com.example.app/files/skills"))
        assertTrue(ExternalDataPaths.isExternalDataPath("/data/data/com.example.app/files/skills"))
    }

    @Test
    fun parsesMultiUserPaths() {
        assertEquals("com.example.app", ExternalDataPaths.packageName("/data/user/0/com.example.app/files/skills"))
        assertEquals("com.example.app", ExternalDataPaths.packageName("/data/user/10/com.example.app/databases/eta.db"))
        assertEquals("com.example.app", ExternalDataPaths.packageName("/data/user_de/0/com.example.app/files/rootfs"))
        assertTrue(ExternalDataPaths.isExternalDataPath("/data/user/0/com.example.app/files/skills"))
    }

    @Test
    fun rejectsUnrelatedPaths() {
        assertNull(ExternalDataPaths.packageName("/sdcard/Download/skills"))
        assertNull(ExternalDataPaths.packageName("/data/local/tmp"))
        assertFalse(ExternalDataPaths.isExternalDataPath("/storage/emulated/0"))
    }

    @Test
    fun expandsPackageRootsForAllCommonLocations() {
        assertEquals(
            listOf(
                "/data/data/com.example.app",
                "/data/user/*/com.example.app",
                "/data/user_de/*/com.example.app",
                "/storage/emulated/0/Android/data/com.example.app",
                "/sdcard/Android/data/com.example.app",
                "/data/media/0/Android/data/com.example.app",
            ),
            ExternalDataPaths.rootsFor("com.example.app"),
        )
        assertEquals(
            listOf(
                "/data/data/*",
                "/data/user/*/*",
                "/data/user_de/*/*",
                "/storage/emulated/0/Android/data/*",
                "/sdcard/Android/data/*",
                "/data/media/0/Android/data/*",
            ),
            ExternalDataPaths.rootsFor(null),
        )
    }

    @Test
    fun parsesPackageNameFromSharedStorage() {
        assertEquals(
            "com.example.app",
            ExternalDataPaths.packageName(
                "/storage/emulated/0/Android/data/com.example.app/files/skills/demo/SKILL.md",
            ),
        )
        assertEquals(
            "com.example.app",
            ExternalDataPaths.packageName(
                "/sdcard/Android/data/com.example.app/files/rootfs/etc/os-release",
            ),
        )
    }
}
