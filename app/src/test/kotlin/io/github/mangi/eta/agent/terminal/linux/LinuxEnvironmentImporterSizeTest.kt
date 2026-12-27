package io.github.mangi.eta.agent.terminal.linux

import org.junit.Assert.assertEquals
import org.junit.Test

class LinuxEnvironmentImporterSizeTest {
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
