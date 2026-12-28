package io.github.mangi.eta.agent.mcp.artex

import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ArtexRuntimeReleaseClientTest {
    private val runtimeHash = "a".repeat(64)
    private val sourceHash = "b".repeat(64)
    private val runtimeName = "artex-runtime-0.3.15-linux-arm64.tar.xz"
    private val sourceName = "artex-source-0.3.15-eta2.zip"
    private val runtimeSize = 41_000_000L
    private val sourceSize = 7_535_924L

    @Test
    fun parsesArm64RuntimeAndAgplSourceAssetsFromMatchingRelease() {
        val release = ArtexRuntimeReleaseClient.parseRuntimeRelease(
            tag = "artex-v0.3.15",
            assets = assets(),
            manifest = manifest(),
        )

        assertEquals("0.3.15", release.version)
        assertEquals(runtimeName, release.archiveName)
        assertEquals(runtimeHash, release.sha256)
        assertEquals(runtimeSize, release.sizeBytes)
        assertEquals(sourceName, release.sourceArchiveName)
        assertEquals(sourceHash, release.sourceSha256)
        assertEquals(sourceSize, release.sourceSizeBytes)
    }

    @Test
    fun rejectsTagPlatformLicenseSourceOrAssetMismatch() {
        assertRejected("artex-v0.3.16", assets(), manifest())
        assertRejected("artex-v0.3.15", assets(), manifest().put("platform", "linux-amd64"))
        assertRejected("artex-v0.3.15", assets(), manifest().put("license", "MIT"))
        assertRejected("artex-v0.3.15", assets(runtimeSize = runtimeSize + 1), manifest())
        assertRejected("artex-v0.3.15", assets(sourceSize = sourceSize + 1), manifest())
        assertRejected(
            "artex-v0.3.15",
            assets(runtimeUrl = "https://example.invalid/artex.tar.xz"),
            manifest(),
        )
    }

    @Test
    fun comparesSemanticVersionNumbersByComponent() {
        assertTrue(ArtexRuntimeReleaseClient.compareVersions("0.3.9", "0.3.15") < 0)
        assertEquals(0, ArtexRuntimeReleaseClient.compareVersions("0.3.15", "0.3.15"))
        assertTrue(ArtexRuntimeReleaseClient.compareVersions("0.4.0", "0.3.15") > 0)
    }

    private fun assets(
        runtimeSize: Long = this.runtimeSize,
        sourceSize: Long = this.sourceSize,
        runtimeUrl: String = defaultRuntimeUrl(),
    ): JSONArray = JSONArray()
        .put(
            JSONObject()
                .put("name", runtimeName)
                .put("size", runtimeSize)
                .put("digest", "sha256:$runtimeHash")
                .put("browser_download_url", runtimeUrl),
        )
        .put(
            JSONObject()
                .put("name", sourceName)
                .put("size", sourceSize)
                .put("digest", "sha256:$sourceHash")
                .put("browser_download_url", sourceUrl()),
        )

    private fun manifest(): JSONObject = JSONObject()
        .put("schemaVersion", 1)
        .put("version", "0.3.15")
        .put("archive", runtimeName)
        .put("sha256", runtimeHash)
        .put("sizeBytes", runtimeSize)
        .put("platform", "linux-arm64")
        .put("license", "AGPL-3.0-only")
        .put("webLicense", "MIT")
        .put("database", "PostgreSQL")
        .put("sourceArchive", sourceName)
        .put("sourceSha256", sourceHash)
        .put("sourceSizeBytes", sourceSize)

    private fun defaultRuntimeUrl(): String =
        "https://github.com/yz8023/Eta2/releases/download/artex-v0.3.15/$runtimeName"

    private fun sourceUrl(): String =
        "https://github.com/yz8023/Eta2/releases/download/artex-v0.3.15/$sourceName"

    private fun assertRejected(tag: String, assets: JSONArray, manifest: JSONObject) {
        try {
            ArtexRuntimeReleaseClient.parseRuntimeRelease(tag, assets, manifest)
            fail("Expected invalid ARTEX release metadata to be rejected")
        } catch (_: IOException) {
            // Invalid tags or assets must be rejected before any archive download.
        }
    }
}
