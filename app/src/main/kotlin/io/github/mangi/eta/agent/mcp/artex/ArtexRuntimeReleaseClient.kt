package io.github.mangi.eta.agent.mcp.artex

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
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.json.JSONArray
import org.json.JSONObject

internal data class ArtexRuntimeRelease(
    val version: String,
    val archiveUrl: String,
    val archiveName: String,
    val sha256: String,
    val sizeBytes: Long,
    val sourceArchiveName: String,
    val sourceSha256: String,
    val sourceSizeBytes: Long,
)

/** Fetches only versioned ARM64 runtime releases; source and license remain separate assets. */
internal object ArtexRuntimeReleaseClient {
    private const val RELEASES_URL = "https://api.github.com/repos/yz8023/Eta2/releases?per_page=100"
    private const val RELEASES_ATOM_URL = "https://github.com/yz8023/Eta2/releases.atom"
    private const val RELEASE_TAG_PREFIX = "artex-v"
    private const val MANIFEST_NAME = "artex-runtime-manifest.json"
    private const val CACHE_FILE_NAME = "artex/release-metadata.json"
    private const val CACHE_TTL_MS = 12L * 60 * 60 * 1000
    private const val MAX_RELEASES_JSON_BYTES = 4 * 1024 * 1024
    private const val MAX_RELEASES_ATOM_BYTES = 512 * 1024
    private const val MAX_MANIFEST_BYTES = 32 * 1024
    private const val MAX_ARCHIVE_BYTES = 512L * 1024 * 1024
    private const val RESERVE_BYTES = 32L * 1024 * 1024

    private val client by lazy {
        AgentHttpClient.client.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .callTimeout(20, TimeUnit.MINUTES)
            .retryOnConnectionFailure(true)
            .build()
    }

    suspend fun latest(context: Context, forceRefresh: Boolean = false): ArtexRuntimeRelease =
        withContext(Dispatchers.IO) {
            val cacheFile = File(context.applicationContext.cacheDir, CACHE_FILE_NAME)
            if (!forceRefresh) readCachedRelease(cacheFile)?.let { return@withContext it }
            val release = runCatching { fetchLatestRelease() }.getOrElse { failure ->
                throw ArtexInstallException(
                    "ARTEX_RELEASE_CHECK_FAILED",
                    "无法从 Eta2 GitHub 查询 ARTEX 版本：${failure.message ?: failure.javaClass.simpleName}",
                )
            }
            writeCachedRelease(cacheFile, release)
            release
        }

    suspend fun download(
        context: Context,
        release: ArtexRuntimeRelease,
        onProgress: suspend (Long, Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val directory = File(context.applicationContext.cacheDir, "artex/downloads")
        if (!directory.mkdirs() && !directory.isDirectory) {
            throw ArtexInstallException("ARTEX_DOWNLOAD_FAILED", "无法创建 ARTEX 下载缓存目录")
        }
        val target = File(directory, release.archiveName)
        if (target.isFile && target.length() == release.sizeBytes && verifySha256(target, release.sha256)) {
            onProgress(release.sizeBytes, release.sizeBytes)
            return@withContext target
        }
        if (directory.usableSpace < release.sizeBytes + RESERVE_BYTES) {
            throw ArtexInstallException(
                "ARTEX_INSUFFICIENT_STORAGE",
                "可用空间不足，ARTEX 运行包需要约 ${release.sizeBytes / (1024 * 1024)} MiB",
            )
        }

        val temporary = File(directory, "${release.archiveName}.part")
        temporary.delete()
        onProgress(0L, release.sizeBytes)
        try {
            val request = Request.Builder()
                .url(release.archiveUrl)
                .header("User-Agent", "Eta2-ARTEX-Runtime-Installer")
                .header("Accept", "application/octet-stream")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ArtexInstallException("ARTEX_DOWNLOAD_FAILED", "ARTEX 下载失败（HTTP ${response.code}）")
                }
                val body = response.body
                    ?: throw ArtexInstallException("ARTEX_DOWNLOAD_FAILED", "ARTEX 下载内容为空")
                if (body.contentLength() >= 0L && body.contentLength() != release.sizeBytes) {
                    throw ArtexInstallException("ARTEX_ARCHIVE_CORRUPTED", "ARTEX 文件大小与发布清单不一致")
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
                                throw ArtexInstallException("ARTEX_ARCHIVE_CORRUPTED", "ARTEX 下载文件超过清单大小")
                            }
                            output.write(buffer, 0, count)
                            onProgress(copied, release.sizeBytes)
                        }
                        output.flush()
                    }
                }
            }
            if (temporary.length() != release.sizeBytes || !verifySha256(temporary, release.sha256)) {
                throw ArtexInstallException("ARTEX_ARCHIVE_CORRUPTED", "ARTEX 运行包 SHA-256 校验失败，已丢弃")
            }
            if (target.exists() && !target.delete()) {
                throw ArtexInstallException("ARTEX_DOWNLOAD_FAILED", "无法替换旧的 ARTEX 下载缓存")
            }
            if (!temporary.renameTo(target)) {
                throw ArtexInstallException("ARTEX_DOWNLOAD_FAILED", "无法保存已校验的 ARTEX 运行包")
            }
            target
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            temporary.delete()
            throw cancelled
        } catch (failure: Exception) {
            temporary.delete()
            if (failure is ArtexInstallException) throw failure
            throw ArtexInstallException(
                "ARTEX_DOWNLOAD_FAILED",
                "ARTEX 下载失败：${failure.message ?: failure.javaClass.simpleName}",
            )
        }
    }

    private fun fetchLatestRelease(): ArtexRuntimeRelease {
        val apiResult = runCatching { fetchLatestReleaseFromApi() }
        apiResult.getOrNull()?.let { return it }
        val apiFailure = apiResult.exceptionOrNull()
            ?: throw IOException("GitHub Releases API 未返回 ARTEX 版本")
        return runCatching { fetchLatestReleaseFromAtom() }.getOrElse { feedFailure ->
            throw IOException(
                "GitHub Releases API 查询失败（${apiFailure.message ?: apiFailure.javaClass.simpleName}），" +
                    "备用 Releases Feed 也失败（${feedFailure.message ?: feedFailure.javaClass.simpleName}）",
                apiFailure,
            )
        }
    }

    private fun fetchLatestReleaseFromApi(): ArtexRuntimeRelease {
        val releases = JSONArray(getText(RELEASES_URL, MAX_RELEASES_JSON_BYTES))
        val latest = buildList {
            for (index in 0 until releases.length()) {
                val release = releases.optJSONObject(index) ?: continue
                if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
                val tag = release.optString("tag_name")
                val version = tag.removePrefix(RELEASE_TAG_PREFIX)
                if (tag.startsWith(RELEASE_TAG_PREFIX) && parseVersion(version) != null) {
                    add(ReleaseCandidate(tag, version, release))
                }
            }
        }.maxWithOrNull(Comparator { left, right -> compareVersions(left.version, right.version) })
            ?: throw IOException("未找到 artex-v<版本号> 发布")

        val assets = latest.json.optJSONArray("assets") ?: JSONArray()
        val manifestAsset = findAsset(assets, MANIFEST_NAME)
            ?: throw IOException("ARTEX 发布缺少 $MANIFEST_NAME")
        val manifestUrl = checkedAssetUrl(manifestAsset.optString("browser_download_url"), latest.tag)
        val manifest = JSONObject(getText(manifestUrl, MAX_MANIFEST_BYTES))
        return parseRuntimeRelease(latest.tag, assets, manifest)
    }

    private fun fetchLatestReleaseFromAtom(): ArtexRuntimeRelease {
        val feed = getText(
            url = RELEASES_ATOM_URL,
            maxBytes = MAX_RELEASES_ATOM_BYTES,
            accept = "application/atom+xml, application/xml;q=0.9",
        )
        val tag = latestArtexTagFromAtom(feed)
        val manifestUrl = releaseAssetUrl(tag, MANIFEST_NAME)
        val manifest = JSONObject(
            getText(
                url = manifestUrl,
                maxBytes = MAX_MANIFEST_BYTES,
                accept = "application/json, application/octet-stream;q=0.9",
            ),
        )
        return parseRuntimeReleaseFromAtom(tag, manifest)
    }

    internal fun parseRuntimeReleaseFromAtom(
        tag: String,
        manifest: JSONObject,
    ): ArtexRuntimeRelease {
        val archiveName = manifest.optString("archive")
        val sourceArchiveName = manifest.optString("sourceArchive")
        val assets = JSONArray()
            .put(
                JSONObject()
                    .put("name", archiveName)
                    .put("size", manifest.optLong("sizeBytes", -1L))
                    .put("digest", "sha256:${manifest.optString("sha256")}")
                    .put("browser_download_url", releaseAssetUrl(tag, archiveName)),
            )
            .put(
                JSONObject()
                    .put("name", sourceArchiveName)
                    .put("size", manifest.optLong("sourceSizeBytes", -1L))
                    .put("digest", "sha256:${manifest.optString("sourceSha256")}")
                    .put("browser_download_url", releaseAssetUrl(tag, sourceArchiveName)),
            )
        return parseRuntimeRelease(tag, assets, manifest)
    }

    /** Parses only release links from the repository's public Atom feed; unrelated tags are ignored. */
    internal fun latestArtexTagFromAtom(feedXml: String): String {
        val document = Jsoup.parse(feedXml, "", Parser.xmlParser())
        val matchingTags = document.select("entry link[rel=alternate]")
            .mapNotNull { link ->
                val uri = runCatching { URI(link.attr("href")) }.getOrNull() ?: return@mapNotNull null
                if (uri.scheme != "https" || uri.host != "github.com") return@mapNotNull null
                val pathPrefix = "/yz8023/Eta2/releases/tag/"
                if (!uri.path.startsWith(pathPrefix)) return@mapNotNull null
                val tag = uri.path.removePrefix(pathPrefix).substringBefore('/')
                if (tag.startsWith(RELEASE_TAG_PREFIX) && parseVersion(tag.removePrefix(RELEASE_TAG_PREFIX)) != null) {
                    tag
                } else {
                    null
                }
            }
            .distinct()
        return matchingTags.maxWithOrNull(
            Comparator { left, right ->
                compareVersions(
                    left.removePrefix(RELEASE_TAG_PREFIX),
                    right.removePrefix(RELEASE_TAG_PREFIX),
                )
            },
        ) ?: throw IOException("备用 Releases Feed 中没有有效的 ARTEX 版本")
    }

    private fun releaseAssetUrl(tag: String, name: String): String =
        "https://github.com/yz8023/Eta2/releases/download/$tag/$name"

    internal fun parseRuntimeRelease(
        tag: String,
        assets: JSONArray,
        manifest: JSONObject,
    ): ArtexRuntimeRelease {
        val version = tag.removePrefix(RELEASE_TAG_PREFIX)
        if (
            !tag.startsWith(RELEASE_TAG_PREFIX) ||
            parseVersion(version) == null ||
            manifest.optInt("schemaVersion") != 1 ||
            manifest.optString("version") != version ||
            manifest.optString("platform") != "linux-arm64" ||
            manifest.optString("license") != "AGPL-3.0-only" ||
            manifest.optString("webLicense") != "MIT" ||
            manifest.optString("database") != "PostgreSQL"
        ) {
            throw IOException("ARTEX 标签、平台、许可证或运行清单不匹配")
        }

        val archiveName = manifest.optString("archive")
        val expectedArchiveName = "artex-runtime-$version-linux-arm64.tar.xz"
        if (archiveName != expectedArchiveName) throw IOException("ARTEX 运行包文件名无效")
        val runtimeAsset = findAsset(assets, archiveName) ?: throw IOException("ARTEX 发布缺少 $archiveName")
        val archiveUrl = checkedAssetUrl(runtimeAsset.optString("browser_download_url"), tag)
        val sha256 = manifest.optString("sha256").lowercase()
        val sizeBytes = manifest.optLong("sizeBytes", -1L)
        val sourceArchiveName = manifest.optString("sourceArchive")
        val expectedSourceName = "artex-source-$version-eta2.zip"
        if (sourceArchiveName != expectedSourceName) throw IOException("ARTEX 源码文件名无效")
        val sourceAsset = findAsset(assets, sourceArchiveName) ?: throw IOException("ARTEX 发布缺少对应源码包")
        val sourceSha256 = manifest.optString("sourceSha256").lowercase()
        val sourceSizeBytes = manifest.optLong("sourceSizeBytes", -1L)
        if (
            !sha256.matches(Regex("[a-f0-9]{64}")) ||
            sizeBytes !in 1..MAX_ARCHIVE_BYTES ||
            runtimeAsset.optLong("size", -1L) != sizeBytes ||
            !sourceSha256.matches(Regex("[a-f0-9]{64}")) ||
            sourceSizeBytes !in 1..MAX_ARCHIVE_BYTES ||
            sourceAsset.optLong("size", -1L) != sourceSizeBytes
        ) {
            throw IOException("ARTEX 发布清单中的大小或摘要字段无效")
        }
        runtimeAsset.optString("digest").takeIf { it.startsWith("sha256:") }?.let {
            if (it.removePrefix("sha256:") != sha256) throw IOException("ARTEX 清单与 GitHub 归档摘要不一致")
        }
        sourceAsset.optString("digest").takeIf { it.startsWith("sha256:") }?.let {
            if (it.removePrefix("sha256:") != sourceSha256) throw IOException("ARTEX 源码摘要与 GitHub 不一致")
        }
        return ArtexRuntimeRelease(
            version = version,
            archiveUrl = archiveUrl,
            archiveName = archiveName,
            sha256 = sha256,
            sizeBytes = sizeBytes,
            sourceArchiveName = sourceArchiveName,
            sourceSha256 = sourceSha256,
            sourceSizeBytes = sourceSizeBytes,
        )
    }

    private fun findAsset(assets: JSONArray, name: String): JSONObject? =
        (0 until assets.length())
            .mapNotNull(assets::optJSONObject)
            .firstOrNull { it.optString("name") == name }

    private fun checkedAssetUrl(raw: String, tag: String): String {
        val uri = runCatching { URI(raw) }.getOrNull() ?: throw IOException("ARTEX GitHub 资源地址无效")
        if (
            uri.scheme != "https" ||
            uri.host != "github.com" ||
            !uri.path.startsWith("/yz8023/Eta2/releases/download/$tag/")
        ) {
            throw IOException("ARTEX 资源必须来自 Eta2 的对应 GitHub Release")
        }
        return uri.toASCIIString()
    }

    private fun getText(
        url: String,
        maxBytes: Int,
        accept: String = "application/vnd.github+json",
    ): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Eta2-ARTEX-Runtime-Installer")
            .header("Accept", accept)
            .apply {
                if (runCatching { URI(url).host == "api.github.com" }.getOrDefault(false)) {
                    header("X-GitHub-Api-Version", "2022-11-28")
                }
            }
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val rateLimitRemaining = response.header("X-RateLimit-Remaining")
                val rateLimitNote = if (response.code == 403 && rateLimitRemaining == "0") {
                    "（GitHub API 未认证请求额度已用尽）"
                } else {
                    ""
                }
                throw IOException("GitHub HTTP ${response.code}$rateLimitNote")
            }
            val body = response.body ?: throw IOException("GitHub 返回空响应")
            if (body.contentLength() > maxBytes) throw IOException("ARTEX 发布元数据超过大小限制")
            val bytes = body.byteStream().use { it.readNBytes(maxBytes + 1) }
            if (bytes.size > maxBytes) throw IOException("ARTEX 发布元数据超过大小限制")
            return bytes.toString(Charsets.UTF_8)
        }
    }

    private fun readCachedRelease(file: File): ArtexRuntimeRelease? {
        if (!file.isFile || System.currentTimeMillis() - file.lastModified() !in 0 until CACHE_TTL_MS) return null
        return runCatching {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val version = json.getString("version")
            val tag = "$RELEASE_TAG_PREFIX$version"
            ArtexRuntimeRelease(
                version = version,
                archiveUrl = checkedAssetUrl(json.getString("archiveUrl"), tag),
                archiveName = json.getString("archiveName"),
                sha256 = json.getString("sha256"),
                sizeBytes = json.getLong("sizeBytes"),
                sourceArchiveName = json.getString("sourceArchiveName"),
                sourceSha256 = json.getString("sourceSha256"),
                sourceSizeBytes = json.getLong("sourceSizeBytes"),
            )
        }.getOrNull()?.takeIf {
            parseVersion(it.version) != null &&
                it.archiveName == "artex-runtime-${it.version}-linux-arm64.tar.xz" &&
                it.sourceArchiveName == "artex-source-${it.version}-eta2.zip" &&
                it.sha256.matches(Regex("[a-f0-9]{64}")) &&
                it.sourceSha256.matches(Regex("[a-f0-9]{64}")) &&
                it.sizeBytes in 1..MAX_ARCHIVE_BYTES &&
                it.sourceSizeBytes in 1..MAX_ARCHIVE_BYTES
        }
    }

    private fun writeCachedRelease(file: File, release: ArtexRuntimeRelease) {
        val json = JSONObject()
            .put("version", release.version)
            .put("archiveUrl", release.archiveUrl)
            .put("archiveName", release.archiveName)
            .put("sha256", release.sha256)
            .put("sizeBytes", release.sizeBytes)
            .put("sourceArchiveName", release.sourceArchiveName)
            .put("sourceSha256", release.sourceSha256)
            .put("sourceSizeBytes", release.sourceSizeBytes)
        val temporary = File(file.parentFile, "${file.name}.tmp")
        runCatching {
            file.parentFile?.mkdirs()
            temporary.writeText(json.toString(), Charsets.UTF_8)
            if (!temporary.renameTo(file)) {
                temporary.copyTo(file, overwrite = true)
                temporary.delete()
            }
            file.setLastModified(System.currentTimeMillis())
        }.onFailure { temporary.delete() }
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

    internal fun compareVersions(left: String, right: String): Int {
        val a = parseVersion(left) ?: return -1
        val b = parseVersion(right) ?: return 1
        return compareValuesBy(a, b, Version::major, Version::minor, Version::patch)
    }

    private fun parseVersion(raw: String): Version? {
        val match = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)$").matchEntire(raw) ?: return null
        val (major, minor, patch) = match.destructured
        return Version(major.toIntOrNull() ?: return null, minor.toIntOrNull() ?: return null, patch.toIntOrNull() ?: return null)
    }

    private data class Version(val major: Int, val minor: Int, val patch: Int)
    private data class ReleaseCandidate(val tag: String, val version: String, val json: JSONObject)
}
