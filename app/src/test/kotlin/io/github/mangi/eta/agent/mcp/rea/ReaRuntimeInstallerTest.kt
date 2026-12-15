package io.github.mangi.eta.agent.mcp.rea

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReaRuntimeInstallerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun installedVersionRequiresMatchingVersionAndEntryScript() {
        val rootfs = temporaryFolder.newFolder("rootfs")
        assertNull(ReaRuntimeInstaller.installedVersion(rootfs))

        write(rootfs, ReaRuntimeInstaller.VERSION_FILE, "6.10.0")
        assertNull(ReaRuntimeInstaller.installedVersion(rootfs))

        write(rootfs, ReaRuntimeInstaller.VERSION_FILE, ReaRuntimeInstaller.VERSION)
        assertNull(ReaRuntimeInstaller.installedVersion(rootfs))

        write(rootfs, "${ReaRuntimeInstaller.RUNTIME_DIR}/scripts/rea.mjs", "#!/usr/bin/env node")
        assertEquals(ReaRuntimeInstaller.VERSION, ReaRuntimeInstaller.installedVersion(rootfs))
    }

    @Test
    fun rootfulInstallCommandQuotesHostPathsAndCopiesStaging() {
        val rootfs = temporaryFolder.newFolder("root fs")
        val staging = temporaryFolder.newFolder("staging dir")
        val license = temporaryFolder.newFile("LICENSE")

        val command = ReaRuntimeInstaller.rootfulInstallCommand(rootfs, staging, license)

        assertTrue(command.contains("mkdir -p"))
        assertTrue(command.contains("cp -a"))
        assertTrue(command.contains("chmod 0644"))
        assertTrue(command.contains("'${rootfs.absolutePath}/opt/eta-rea'"))
        assertTrue(command.contains("'${staging.absolutePath}'"))
        assertTrue(command.contains("'${license.absolutePath}'"))
    }

    private fun write(rootfs: java.io.File, relativePath: String, content: String) {
        val target = java.io.File(rootfs, relativePath)
        target.parentFile?.mkdirs()
        Files.write(target.toPath(), content.toByteArray(Charsets.UTF_8))
    }
}
