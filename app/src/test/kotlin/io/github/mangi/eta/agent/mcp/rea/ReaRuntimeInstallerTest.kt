package io.github.mangi.eta.agent.mcp.rea

import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

        write(rootfs, ReaRuntimeInstaller.VERSION_FILE, "not-a-version")
        assertNull(ReaRuntimeInstaller.installedVersion(rootfs))

        write(rootfs, ReaRuntimeInstaller.VERSION_FILE, "6.10.1")
        assertNull(ReaRuntimeInstaller.installedVersion(rootfs))

        write(rootfs, "${ReaRuntimeInstaller.RUNTIME_DIR}/scripts/rea.mjs", "#!/usr/bin/env node")
        assertEquals("6.10.1", ReaRuntimeInstaller.installedVersion(rootfs))
    }

    @Test
    fun rootfulInstallCommandQuotesHostPathsAndCopiesStaging() {
        val rootfs = temporaryFolder.newFolder("root fs")
        val staging = temporaryFolder.newFolder("staging dir")
        val license = temporaryFolder.newFile("LICENSE")

        val command = ReaRuntimeInstaller.rootfulInstallCommand(rootfs, staging, license, "6.10.1")

        assertTrue(command.contains("mkdir -p"))
        assertTrue(command.contains("cp -a"))
        assertTrue(command.contains("chmod 0644"))
        assertTrue(command.contains("runtime.previous"))
        assertTrue(command.contains("'${rootfs.absolutePath}/opt/eta-rea'"))
        assertTrue(command.contains("'${staging.absolutePath}'"))
        assertTrue(command.contains("'${license.absolutePath}'"))
        assertTrue(command.contains("'6.10.1'"))
    }

    @Test
    fun releaseManifestMustMatchTagAssetSizeAndDigest() {
        val archiveName = "rea-runtime-6.10.1.tar.xz"
        val sha256 = "b8f9e923d82fe7e2aeb4160eb3d63ddf28474db5b02da84e2143976a02d6cbc1"
        val size = 20_024_248L
        val assets = JSONArray()
            .put(
                JSONObject()
                    .put("name", archiveName)
                    .put("size", size)
                    .put("digest", "sha256:$sha256")
                    .put(
                        "browser_download_url",
                        "https://github.com/yz8023/Eta2/releases/download/rea-v6.10.1/$archiveName",
                    ),
            )
        val manifest = JSONObject()
            .put("schemaVersion", 1)
            .put("version", "6.10.1")
            .put("archive", archiveName)
            .put("sha256", sha256)
            .put("sizeBytes", size)
            .put("nodeEngine", "^22.23.4 || ^24.22.1 || >=26.12.1")

        val release = ReaRuntimeReleaseClient.parseRuntimeRelease("rea-v6.10.1", assets, manifest)

        assertEquals("6.10.1", release.version)
        assertEquals(archiveName, release.archiveName)
        assertEquals(sha256, release.sha256)
        assertEquals(size, release.sizeBytes)
        assertEquals("^22.23.4 || ^24.22.1 || >=26.12.1", release.nodeEngine)
    }

    @Test
    fun releaseManifestRejectsTagAssetSizeDigestAndUrlMismatch() {
        val archiveName = "rea-runtime-6.10.1.tar.xz"
        val sha256 = "b8f9e923d82fe7e2aeb4160eb3d63ddf28474db5b02da84e2143976a02d6cbc1"
        val size = 20_024_248L
        fun assets(
            assetSize: Long = size,
            digest: String = "sha256:$sha256",
            url: String = "https://github.com/yz8023/Eta2/releases/download/rea-v6.10.1/$archiveName",
        ) = JSONArray().put(
            JSONObject()
                .put("name", archiveName)
                .put("size", assetSize)
                .put("digest", digest)
                .put("browser_download_url", url),
        )
        fun manifest() = JSONObject()
            .put("schemaVersion", 1)
            .put("version", "6.10.1")
            .put("archive", archiveName)
            .put("sha256", sha256)
            .put("sizeBytes", size)
            .put("nodeEngine", "^24.22.1")
        fun assertRejected(tag: String, releaseAssets: JSONArray, releaseManifest: JSONObject) {
            try {
                ReaRuntimeReleaseClient.parseRuntimeRelease(tag, releaseAssets, releaseManifest)
                fail("Expected invalid REA release metadata to be rejected")
            } catch (_: java.io.IOException) {
                // Expected: a mismatched asset must fail before it can be downloaded or extracted.
            }
        }

        assertRejected("rea-v6.10.2", assets(), manifest())
        assertRejected("rea-v6.10.1", assets(assetSize = size + 1), manifest())
        assertRejected("rea-v6.10.1", assets(digest = "sha256:${"0".repeat(64)}"), manifest())
        assertRejected(
            "rea-v6.10.1",
            assets(url = "https://example.com/rea-runtime.tar.xz"),
            manifest(),
        )
    }

    @Test
    fun releaseVersionComparisonUsesNumericComponents() {
        assertTrue(ReaRuntimeReleaseClient.compareVersions("6.9.9", "6.10.1") < 0)
        assertEquals(0, ReaRuntimeReleaseClient.compareVersions("6.10.1", "6.10.1"))
        assertTrue(ReaRuntimeReleaseClient.compareVersions("6.10.2", "6.10.1") > 0)
    }

    private fun write(rootfs: java.io.File, relativePath: String, content: String) {
        val target = java.io.File(rootfs, relativePath)
        target.parentFile?.mkdirs()
        Files.write(target.toPath(), content.toByteArray(Charsets.UTF_8))
    }
}
