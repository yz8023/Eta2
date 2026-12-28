package io.github.mangi.eta.agent.mcp.rea

import android.content.Context
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

internal data class ReaRuntimeRelease(
    val version: String,
    val archiveUrl: String,
    val archiveName: String,
    val sha256: String,
    val sizeBytes: Long,
    val nodeEngine: String,
)

/** Retrieves and verifies the separately published REA runtime; no runtime bytes are APK assets. */
internal object ReaRuntimeReleaseClient {
    private const val RELEASES_URL = "https://api.github.com/repos/yz8023/Eta2/releases?per_page=100"
    private const val RELEASE_TAG_PREFIX = "rea-v"
    private const val MANIFEST_NAME = "rea-runtime-manifest.json"
    private const val CACHE_FILE_NAME = "rea/release-metadata.json"
    private const val CACHE_TTL_MS = 12L * 60 * 60 * 1000
    private const val MAX_RELEASES_JSON_BYTES = 4 * 1024 * 1024
    private const val MAX_MANIFEST_BYTES = 32 * 1024
    private const val MAX_ARCHIVE_BYTES = 256L * 1024 * 1024
    private const val RESERVE_BYTES = 8L * 1024 * 1024

    private val client by lazy {
        AgentHttpClient.client.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .callTimeout(15, TimeUnit.MINUTES)
            .retryOnConnectionFailure(true)
            .build()
    }

    suspend fun latest(context: Context, forceRefresh: Boolean = false): ReaRuntimeRelease =
        withContext(Dispatchers.IO) {
            val cacheFile = File(context.applicationContext.cacheDir, CACHE_FILE_NAME)
            if (!forceRefresh) {
                readCachedRelease(cacheFile)?.let { return@withContext it }
            }
            val release = runCatching { fetchLatestRelease() }.getOrElse { failure ->
                throw ReaRuntimeInstaller.ReaInstallException(
                    "REA_RELEASE_CHECK_FAILED",
                    "无法从 Eta2 GitHub 查询 REA 版本：${failure.message ?: failure.javaClass.simpleName}",
                )
            }
            writeCachedRelease(cacheFile, release)
            release
        }

    suspend fun download(
        context: Context,
        release: ReaRuntimeRelease,
        onProgress: suspend (Long, Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val directory = File(appContext.cacheDir, "rea/downloads")
        if (!directory.mkdirs() && !directory.isDirectory) {
            throw ReaRuntimeInstaller.ReaInstallException(
                "REA_DOWNLOAD_FAILED",
                "无法创建 REA 下载缓存目录",
            )
        }
        val target = File(directory, release.archiveName)
        if (target.isFile && target.length() == release.sizeBytes && verifySha256(target, release.sha256)) {
            onProgress(release.sizeBytes, release.sizeBytes)
            return@withContext target
        }
        if (directory.usableSpace < release.sizeBytes + RESERVE_BYTES) {
            throw ReaRuntimeInstaller.ReaInstallException(
                "REA_INSUFFICIENT_STORAGE",
                "存储空间不足，REA 运行时需要约 ${release.sizeBytes / (1024 * 1024)} MiB 可用空间",
            )
        }
        val temporary = File(directory, "${release.archiveName}.part")
        temporary.delete()
        onProgress(0L, release.sizeBytes)
        try {
            val request = Request.Builder()
                .url(release.archiveUrl)
                .header("User-Agent", "Eta2-REA-Runtime-Installer")
                .header("Accept", "application/octet-stream")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ReaRuntimeInstaller.ReaInstallException(
                        "REA_DOWNLOAD_FAILED",
                        "REA 下载失败（HTTP ${response.code}）",
                    )
                }
                val body = response.body
                    ?: throw ReaRuntimeInstaller.ReaInstallException("REA_DOWNLOAD_FAILED", "REA 下载内容为空")
                if (body.contentLength() >= 0L && body.contentLength() != release.sizeBytes) {
                    throw ReaRuntimeInstaller.ReaInstallException(
                        "REA_ARCHIVE_CORRUPTED",
                        "GitHub 返回的 REA 文件大小与清单不一致",
                    )
                }
                body.byteStream().use { input ->
                    temporary.outputStream().buffered().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var copied = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            copied += count
                            if (copied > release.sizeBytes || copied > MAX_ARCHIVE_BYTES) {
                                throw ReaRuntimeInstaller.ReaInstallException(
                                    "REA_ARCHIVE_CORRUPTED",
                                    "REA 下载文件超过清单大小上限",
                                )
                            }
                            output.write(buffer, 0, count)
                            onProgress(copied, release.sizeBytes)
                        }
                        output.flush()
                    }
                }
            }
            if (temporary.length() != release.sizeBytes || !verifySha256(temporary, release.sha256)) {
                throw ReaRuntimeInstaller.ReaInstallException(
                    "REA_ARCHIVE_CORRUPTED",
                    "REA 运行时 SHA-256 校验失败，已丢弃下载文件",
                )
            }
            if (target.exists() && !target.delete()) {
                throw ReaRuntimeInstaller.ReaInstallException(
                    "REA_DOWNLOAD_FAILED",
                    "无法替换旧的 REA 下载缓存",
                )
            }
            if (!temporary.renameTo(target)) {
                throw ReaRuntimeInstaller.ReaInstallException(
                    "REA_DOWNLOAD_FAILED",
                    "无法保存已校验的 REA 下载文件",
                )
            }
            target
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            temporary.delete()
            throw cancelled
        } catch (failure: Exception) {
            temporary.delete()
            if (failure is ReaRuntimeInstaller.ReaInstallException) throw failure
            throw ReaRuntimeInstaller.ReaInstallException(
                "REA_DOWNLOAD_FAILED",
                "REA 下载失败：${failure.message ?: failure.javaClass.simpleName}",
            )
        }
    }

    private fun fetchLatestRelease(): ReaRuntimeRelease {
        val responseText = getText(RELEASES_URL, MAX_RELEASES_JSON_BYTES)
        val releases = JSONArray(responseText)
        val latest = buildList {
            for (index in 0 until releases.length()) {
                val release = releases.optJSONObject(index) ?: continue
                if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
                val tag = release.optString("tag_name")
                val version = tag.removePrefix(RELEASE_TAG_PREFIX)
                if (!tag.startsWith(RELEASE_TAG_PREFIX) || parseVersion(version) == null) continue
                add(ReleaseCandidate(tag = tag, version = version, json = release))
            }
        }.maxWithOrNull(Comparator { left, right -> compareVersions(left.version, right.version) })
            ?: throw IOException("未找到 rea-v<版本号> 发布")

        val assets = latest.json.optJSONArray("assets") ?: JSONArray()
        val manifestAsset = findAsset(assets, MANIFEST_NAME)
            ?: throw IOException("REA 发布缺少 $MANIFEST_NAME")
        val manifestUrl = checkedAssetUrl(manifestAsset.optString("browser_download_url"), latest.tag)
        val manifest = JSONObject(getText(manifestUrl, MAX_MANIFEST_BYTES))
        return parseRuntimeRelease(latest.tag, assets, manifest)
    }

    internal fun parseRuntimeRelease(
        tag: String,
        assets: JSONArray,
        manifest: JSONObject,
    ): ReaRuntimeRelease {
        val version = tag.removePrefix(RELEASE_TAG_PREFIX)
        if (
            !tag.startsWith(RELEASE_TAG_PREFIX) ||
            parseVersion(version) == null ||
            manifest.optInt("schemaVersion") != 1 ||
            manifest.optString("version") != version
        ) {
            throw IOException("REA 发布标签与运行时清单版本不匹配")
        }
        val archiveName = manifest.optString("archive")
        val expectedArchiveName = "rea-runtime-$version.tar.xz"
        if (archiveName != expectedArchiveName) throw IOException("REA 归档文件名无效")
        val archiveAsset = findAsset(assets, archiveName) ?: throw IOException("REA 发布缺少 $archiveName")
        val archiveUrl = checkedAssetUrl(archiveAsset.optString("browser_download_url"), tag)
        val sha256 = manifest.optString("sha256").lowercase()
        val sizeBytes = manifest.optLong("sizeBytes", -1L)
        val nodeEngine = manifest.optString("nodeEngine")
        if (!sha256.matches(Regex("[a-f0-9]{64}")) ||
            sizeBytes !in 1..MAX_ARCHIVE_BYTES ||
            archiveAsset.optLong("size", -1L) != sizeBytes ||
            nodeEngine.isBlank()
        ) {
            throw IOException("REA 运行时清单字段无效")
        }
        val apiDigest = archiveAsset.optString("digest")
        if (apiDigest.startsWith("sha256:") && apiDigest.removePrefix("sha256:") != sha256) {
            throw IOException("REA 清单与 GitHub 归档 SHA-256 不一致")
        }
        return ReaRuntimeRelease(version, archiveUrl, archiveName, sha256, sizeBytes, nodeEngine)
    }

    private fun findAsset(assets: JSONArray, name: String): JSONObject? =
        (0 until assets.length())
            .mapNotNull(assets::optJSONObject)
            .firstOrNull { it.optString("name") == name }

    private fun checkedAssetUrl(raw: String, tag: String): String {
        val uri = runCatching { URI(raw) }.getOrNull()
            ?: throw IOException("REA GitHub 资源地址无效")
        if (
            uri.scheme != "https" ||
            uri.host != "github.com" ||
            !uri.path.startsWith("/yz8023/Eta2/releases/download/$tag/")
        ) {
            throw IOException("REA 资源必须来自 Eta2 的对应 GitHub Release")
        }
        return uri.toASCIIString()
    }

    private fun getText(url: String, maxBytes: Int): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Eta2-REA-Runtime-Installer")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub HTTP ${response.code}")
            val body = response.body ?: throw IOException("GitHub 返回空响应")
            if (body.contentLength() > maxBytes) throw IOException("REA 发布元数据超过大小限制")
            val bytes = body.byteStream().use { it.readNBytes(maxBytes + 1) }
            if (bytes.size > maxBytes) throw IOException("REA 发布元数据超过大小限制")
            return bytes.toString(Charsets.UTF_8)
        }
    }

    private fun readCachedRelease(file: File): ReaRuntimeRelease? {
        if (!file.isFile || System.currentTimeMillis() - file.lastModified() !in 0 until CACHE_TTL_MS) return null
        return runCatching {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            ReaRuntimeRelease(
                version = json.getString("version"),
                archiveUrl = checkedAssetUrl(json.getString("archiveUrl"), "$RELEASE_TAG_PREFIX${json.getString("version")}"),
                archiveName = json.getString("archiveName"),
                sha256 = json.getString("sha256"),
                sizeBytes = json.getLong("sizeBytes"),
                nodeEngine = json.getString("nodeEngine"),
            )
        }.getOrNull()?.takeIf {
            parseVersion(it.version) != null &&
                it.sha256.matches(Regex("[a-f0-9]{64}")) &&
                it.sizeBytes in 1..MAX_ARCHIVE_BYTES &&
                it.archiveName == "rea-runtime-${it.version}.tar.xz"
        }
    }

    private fun writeCachedRelease(file: File, release: ReaRuntimeRelease) {
        val json = JSONObject()
            .put("version", release.version)
            .put("archiveUrl", release.archiveUrl)
            .put("archiveName", release.archiveName)
            .put("sha256", release.sha256)
            .put("sizeBytes", release.sizeBytes)
            .put("nodeEngine", release.nodeEngine)
        val temporary = File(file.parentFile, "${file.name}.tmp")
        runCatching {
            file.parentFile?.mkdirs()
            temporary.writeText(json.toString(), Charsets.UTF_8)
            if (!temporary.renameTo(file)) {
                temporary.copyTo(file, overwrite = true)
                temporary.delete()
            }
            file.setLastModified(System.currentTimeMillis())
        }.onFailure {
            temporary.delete()
        }
    }

    private fun verifySha256(file: File, expected: String): Boolean = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) } == expected
    }.getOrDefault(false)

    private data class ReleaseCandidate(
        val tag: String,
        val version: String,
        val json: JSONObject,
    )

    private data class ParsedVersion(val major: Int, val minor: Int, val patch: Int)

    private fun parseVersion(raw: String): ParsedVersion? {
        val match = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)$").matchEntire(raw) ?: return null
        val (major, minor, patch) = match.destructured
        return ParsedVersion(major.toIntOrNull() ?: return null, minor.toIntOrNull() ?: return null, patch.toIntOrNull() ?: return null)
    }

    internal fun compareVersions(left: String, right: String): Int {
        val a = parseVersion(left) ?: return -1
        val b = parseVersion(right) ?: return 1
        return compareValuesBy(a, b, ParsedVersion::major, ParsedVersion::minor, ParsedVersion::patch)
    }
}
