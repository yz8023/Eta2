package io.github.mangi.eta.agent.mcp.artex

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArtexRuntimeInstallerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun installedVersionRequiresVersionMarkerAndExecutableServer() {
        val rootfs = temporaryFolder.newFolder("rootfs")
        assertNull(ArtexRuntimeInstaller.installedVersion(rootfs))

        write(rootfs, "${ArtexRuntimeInstaller.RUNTIME_DIR}/version", "0.3.15")
        assertNull(ArtexRuntimeInstaller.installedVersion(rootfs))

        val executable = write(rootfs, "${ArtexRuntimeInstaller.RUNTIME_DIR}/bin/artex", "binary")
        executable.setExecutable(true, true)
        assertEquals("0.3.15", ArtexRuntimeInstaller.installedVersion(rootfs))

        write(rootfs, "${ArtexRuntimeInstaller.RUNTIME_DIR}/version", "invalid")
        assertNull(ArtexRuntimeInstaller.installedVersion(rootfs))
    }

    @Test
    fun rootfulInstallCommandStagesAndRetainsPreviousRuntimeUntilSwap() {
        val rootfs = temporaryFolder.newFolder("root fs")
        val staging = temporaryFolder.newFolder("staging dir")

        val command = ArtexRuntimeInstaller.rootfulInstallCommand(rootfs, staging, "0.3.15")

        assertTrue(command.contains("runtime.installing"))
        assertTrue(command.contains("runtime.previous"))
        assertTrue(command.contains("bin/artex"))
        assertTrue(command.contains("'${File(rootfs, ArtexRuntimeInstaller.RUNTIME_DIR).absolutePath}'"))
        assertTrue(command.contains("'0.3.15'"))
    }

    private fun write(rootfs: File, relativePath: String, content: String): File {
        val target = File(rootfs, relativePath)
        target.parentFile?.mkdirs()
        Files.write(target.toPath(), content.toByteArray(Charsets.UTF_8))
        return target
    }
}
