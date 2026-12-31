package io.github.mangi.eta.agent.terminal.linux

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxEnvironmentImporterSizeTest {
    @Test
    fun recognizesTheMelonSharedDebianRootfsAsAChrootSource() {
        assertTrue(
            LinuxEnvironmentImporter.isKnownMelonRootfs(
                "/data/adb/MelonCode/linux/debian/rootfs/",
            ),
        )
        assertFalse(
            LinuxEnvironmentImporter.isKnownMelonRootfs(
                "/data/adb/MelonCode/linux/debian/rootfs-old",
            ),
        )
    }

    @Test
    fun directRootfsSwitchLinksTheSourceInsteadOfCopyingIt() {
        val script = LinuxEnvironmentImporter.buildDirectRootfsSwitchScript(
            active = File("/eta/terminal/debian/rootfs"),
            localBackup = File("/eta/terminal/debian/rootfs.eta-current"),
            importedSlot = File("/eta/terminal/debian/rootfs.eta-imported"),
            temporaryLink = File("/eta/terminal/debian/rootfs.eta-importing"),
            directMarker = File("/eta/terminal/debian/${LinuxEnvironmentPaths.DIRECT_LINK_MARKER}"),
            sourcePath = "/data/adb/MelonCode/linux/debian/rootfs",
            activeImported = false,
            activeDirect = false,
        )

        assertTrue(script.contains("ln -s"))
        assertTrue(script.contains("/data/adb/MelonCode/linux/debian/rootfs"))
        assertFalse(script.contains("cp -a"))
    }

    @Test
    fun directRootfsSwitchQuotesExternalPathsWithSpacesAndApostrophes() {
        val script = LinuxEnvironmentImporter.buildDirectRootfsSwitchScript(
            active = File("/eta work/terminal/debian/rootfs"),
            localBackup = File("/eta work/terminal/debian/rootfs.eta-current"),
            importedSlot = File("/eta work/terminal/debian/rootfs.eta-imported"),
            temporaryLink = File("/eta work/terminal/debian/rootfs.eta-importing"),
            directMarker = File("/eta work/terminal/debian/${LinuxEnvironmentPaths.DIRECT_LINK_MARKER}"),
            sourcePath = "/data/other app/owner's rootfs",
            activeImported = false,
            activeDirect = false,
        )

        assertTrue(script.contains("ACTIVE='/eta work/terminal/debian/rootfs'"))
        assertTrue(script.contains("SOURCE='/data/other app/owner'\\''s rootfs'"))
    }

    @Test
    fun directSymlinkIsReadyOnlyWhenItsSidecarMatchesTheTarget() {
        val temp = Files.createTempDirectory("eta-direct-rootfs").toFile()
        val source = File(temp, "melon-rootfs").apply {
            File(this, "etc").mkdirs()
            File(this, "etc/os-release").writeText("ID=debian")
        }
        val environment = File(temp, "eta-environment").apply { mkdirs() }
        val active = File(environment, "rootfs")
        val marker = File(environment, LinuxEnvironmentPaths.DIRECT_LINK_MARKER)
        try {
            Files.createSymbolicLink(active.toPath(), source.toPath())
            marker.writeText(source.absolutePath)

            assertTrue(LinuxEnvironmentPaths.rootfsReady(active.absolutePath))

            marker.writeText(File(temp, "other-rootfs").absolutePath)
            assertFalse(LinuxEnvironmentPaths.rootfsReady(active.absolutePath))
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun normalizesDataDirectoryAliasesWithoutCollapsingSeparateRootfsInstances() {
        assertEquals(
            "/data/user/0/com.example/files/rootfs",
            LinuxEnvironmentImporter.normalizeRootfsPathAlias("/data/data/com.example/files/rootfs"),
        )
        assertEquals(
            "/data/user/0/com.example/files/rootfs_extra",
            LinuxEnvironmentImporter.normalizeRootfsPathAlias("/data/user/0/com.example/files/rootfs_extra"),
        )
    }

    @Test
    fun parsesUnquotedPathsWithSpacesAndConvertsKilobytesToBytes() {
        val sizes = LinuxEnvironmentImporter.parseRootfsAllocatedSizeOutput(
            "/data/user/0/com.example/files/rootfs with spaces|1536\n",
        )

        assertEquals(
            mapOf("/data/user/0/com.example/files/rootfs with spaces" to 1_572_864L),
            sizes,
        )
    }

    @Test
    fun ignoresMalformedRowsAndSaturatesOversizedValues() {
        val sizes = LinuxEnvironmentImporter.parseRootfsAllocatedSizeOutput(
            """
            not-a-row
            /path/without-size|
            /path/negative|-1
            /path/huge|9223372036854775807
            """.trimIndent(),
        )

        assertEquals(mapOf("/path/huge" to Long.MAX_VALUE), sizes)
    }
}
