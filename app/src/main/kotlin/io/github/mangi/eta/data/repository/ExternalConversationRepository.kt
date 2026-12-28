package io.github.mangi.eta.data.repository

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import com.github.luben.zstd.ZstdInputStream
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.ExternalDataPaths
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.model.ProjectWorkingDirKind
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class ExternalHistoryKind { ETA, MELON_CODE, AICODE, AIVERSE, RIKKAHUB, DSH_GO, DSH_TAVERN }

internal data class ExternalHistorySource(
    val id: String,
    val label: String,
    val packageName: String,
    val databasePath: String,
    val kind: ExternalHistoryKind = ExternalHistoryKind.ETA,
)

internal data class ExternalHistorySourcesCache(
    val sources: List<ExternalHistorySource>,
    val scannedAtMillis: Long,
    val isFresh: Boolean,
)

internal data class ExternalHistoryConversationsCache(
    val conversations: List<ExternalConversationRow>,
    val scannedAtMillis: Long,
    val isFresh: Boolean,
)

internal data class ExternalConversationRow(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val projectId: String? = null,
)

internal data class ExternalMessageRow(
    val id: String,
    val role: String,
    val content: String,
    val toolName: String? = null,
    val authorName: String? = null,
)

internal data class ImportedConversationOrigin(
    val sourceId: String,
    val sourceLabel: String,
    val packageName: String,
    val kind: ExternalHistoryKind,
    val databasePath: String,
    val externalConversationId: String,
    val workspacePath: String?,
)

private data class DshSessionLog(
    val id: String,
    val path: String,
    val updatedAt: Long,
    val version: Int,
    val compressed: Boolean,
)

private data class DshSessionLogsCache(
    val sessions: List<DshSessionLog>,
    val scannedAtMillis: Long,
    val isFresh: Boolean,
)

private class DshMessageAccumulator(
    private val sessionId: String,
    private val maxMessages: Int,
    private val maxMessageChars: Int,
    private val maxTextChars: Int,
    private val textOf: (Any?) -> String,
) {
    private val messages = LinkedHashMap<String, ExternalMessageRow>()
    private var messageChars = 0

    fun add(
        rawId: String,
        fallbackId: String,
        roleValue: String,
        contentValue: Any?,
        toolName: String? = null,
    ) {
        val role = when (roleValue.trim().lowercase()) {
            "user" -> "user"
            "assistant", "character", "narrator" -> "assistant"
            "tool", "tool_result", "function" -> "tool"
            else -> return
        }
        val content = textOf(contentValue).take(maxMessageChars)
        if (content.isBlank()) return
        val id = "$sessionId:${rawId.ifBlank { fallbackId }}"
        val previous = messages.put(
            id,
            ExternalMessageRow(
                id = id,
                role = role,
                content = content,
                toolName = toolName?.takeIf(String::isNotBlank),
            ),
        )
        messageChars += content.length - (previous?.content?.length ?: 0)
        while (messages.size > maxMessages || messageChars > maxTextChars) {
            val iterator = messages.entries.iterator()
            if (!iterator.hasNext()) break
            messageChars -= iterator.next().value.content.length
            iterator.remove()
        }
    }

    fun rows(): List<ExternalMessageRow> = messages.values.toList()
}

/**
 * 只读读取设备上其他 AI 应用的历史对话。
 *
 * 支持：
 * - Eta / Eta2 系：`databases/eta.db`
 * - AiCode / AiVerse：`databases/aicode_agent_db`、`databases/aiverse_agent_db`
 * - Melon Code（AiCode fork，`com.acaicode.app`）：Eta 系 `eta.db`，只读 SQLite 兼容读取
 * - Rikkahub：`databases/rikka_hub`
 * - DSH-Go：`files/runtime/rootfs/root/.dsh/sessions` 下的 JSONL / Zstandard 会话
 *
 * Root 扫描与数据库/WAL/SHM 快照均使用 PID 1 的挂载命名空间，避免 Eta App 命名空间看不到其他应用数据；
 * 快照复制到本应用私有目录后只读打开，避免直接操作其他应用的数据库。
 */
internal object ExternalConversationRepository {
    private const val MAX_SOURCES = 32
    private const val MAX_SCAN_OUTPUT_BYTES = 1024 * 1024
    private const val SOURCE_CACHE_PREFS = "external_history_source_index"
    private const val SOURCE_CACHE_KEY = "sources"
    private const val SOURCE_CACHE_TIME_KEY = "scanned_at"
    private const val SOURCE_CACHE_VERSION_KEY = "version"
    private const val SOURCE_CACHE_VERSION = 1
    private const val SOURCE_CACHE_TTL_MS = 5 * 60 * 1000L
    private const val CONVERSATION_CACHE_VERSION = 2
    private const val CONVERSATION_CACHE_TTL_MS = 5 * 60 * 1000L
    private const val DATABASE_SNAPSHOT_TTL_MS = 10 * 60 * 1000L
    private const val DSH_SESSION_CACHE_TTL_MS = 5 * 60 * 1000L
    private const val DSH_MESSAGE_CACHE_TTL_MS = 60 * 1000L
    private const val DSH_SESSION_CACHE_VERSION = 1
    private const val IMPORTED_ORIGIN_PREFIX = "origin_"
    private const val MAX_CONVERSATIONS = 500
    private const val MAX_MESSAGES = 500
    private const val MAX_TEXT_CHUNKS = 2_000
    private const val MAX_EXTERNAL_MESSAGE_CHARS = 500_000
    private const val MAX_EXTERNAL_AGENT_NAME_CHARS = 80
    private const val MAX_DSH_SESSION_FILE_BYTES = 64L * 1024 * 1024
    private const val MAX_DSH_SESSION_SCAN_BYTES = 512 * 1024
    private const val MAX_DSH_SESSION_TEXT_CHARS = 2_000_000
    private const val MELON_CHUNK_REFERENCE_PREFIX = "@eta:chunks:v1:"
    private val knownMelonCodePackages = setOf("com.acaicode.app")
    private val knownAiCodePackages = setOf(
        "com.acaicode.app",
        "com.aicode",
        "com.aicode.app",
        "com.aicode.beta",
        "com.aicode.debug",
    )
    private val knownAiVersePackages = setOf(
        "com.aiverse",
        "com.aiverse.app",
        "com.aiverse.beta",
        "com.aiverse.debug",
    )
    private val knownRikkahubPackages = setOf(
        "me.rerere.rikkahub",
        "me.rerere.rikkahub.debug",
    )
    private val knownDshPackages = setOf(
        "io.github.ccch1mneyyy.dsh_app",
        "io.github.ccch1mneyyy.dsh_app.debug",
        "io.github.ccch1mneyyy.dsh_app.test",
        "io.github.ccch1mneyyy.dsh_app.run",
    )
    private val knownAgentPackages =
        knownMelonCodePackages + knownAiCodePackages + knownAiVersePackages + knownRikkahubPackages + knownDshPackages
    private val sourceScanMutex = Mutex()
    private val conversationScanMutexes = ConcurrentHashMap<String, Mutex>()
    private val sourceDatabaseMutexes = ConcurrentHashMap<String, Mutex>()

    /** Cached source index is shown immediately while a stale index is refreshed in the background. */
    fun cachedSources(context: Context): ExternalHistorySourcesCache? {
        val prefs = context.applicationContext.getSharedPreferences(SOURCE_CACHE_PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(SOURCE_CACHE_VERSION_KEY, 0) != SOURCE_CACHE_VERSION) return null
        val raw = prefs.getString(SOURCE_CACHE_KEY, null) ?: return null
        val scannedAt = prefs.getLong(SOURCE_CACHE_TIME_KEY, 0L)
        if (scannedAt <= 0L) return null
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val sources = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").takeIf(String::isNotBlank) ?: continue
                val packageName = item.optString("packageName").takeIf(String::isNotBlank) ?: continue
                val path = item.optString("databasePath").takeIf(ExternalDataPaths::isExternalDataPath) ?: continue
                val kind = runCatching {
                    ExternalHistoryKind.valueOf(item.optString("kind"))
                }.getOrNull() ?: continue
                add(
                    ExternalHistorySource(
                        id = id,
                        label = item.optString("label").ifBlank { packageName },
                        packageName = packageName,
                        databasePath = path,
                        kind = kind,
                    ),
                )
            }
        }.take(MAX_SOURCES)
        val age = System.currentTimeMillis() - scannedAt
        return ExternalHistorySourcesCache(
            sources = sources,
            scannedAtMillis = scannedAt,
            isFresh = age in 0 until SOURCE_CACHE_TTL_MS,
        )
    }

    suspend fun sources(
        context: Context,
        forceRefresh: Boolean = false,
    ): List<ExternalHistorySource> = withContext(Dispatchers.IO) {
        RootAccess.awaitOrRetryIfPreviouslyGranted(context)
        if (!RootAccess.isGranted) return@withContext emptyList()

        val appContext = context.applicationContext
        cachedSources(appContext)?.let { cache ->
            if (cache.isFresh && !forceRefresh) return@withContext cache.sources
        }

        sourceScanMutex.withLock {
            val latestCache = cachedSources(appContext)
            if (latestCache?.isFresh == true && !forceRefresh) return@withLock latestCache.sources
            val scanStartedAt = SystemClock.elapsedRealtime()
            val result = runCatching {
                BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                    executor.execute(
                        command = buildDatabaseScanCommand(),
                        timeoutMillis = 20_000L,
                        maxOutputBytes = MAX_SCAN_OUTPUT_BYTES,
                        useInitMountNamespace = true,
                    )
                }
            }.getOrNull()
            if (result == null || (!result.ok && result.stdout.isBlank())) {
                AndroidAgentLogger.warn("External history scan failed; keeping the previous source index")
                return@withLock latestCache?.sources.orEmpty()
            }
            val paths = result.stdout.lineSequence()
                .map(String::trim)
                .filter { ExternalDataPaths.isExternalDataPath(it) }
                .filterNot(::isSqliteSidecar)
                .map(::canonicalizeExternalPath)
                .distinct()
                .toList()
            val ownPackage = appContext.packageName
            val discovered = paths.mapNotNull { path ->
                val packageName = ExternalDataPaths.packageName(path) ?: return@mapNotNull null
                if (packageName == ownPackage) return@mapNotNull null
                val kind: ExternalHistoryKind? = kindForSource(packageName, path)
                    ?: if (isLikelyHistoryDatabase(path)) detectKindBySchema(appContext, path) else null
                if (kind == null) return@mapNotNull null
                ExternalHistorySource(
                    id = "$packageName:${kind.name}",
                    label = labelFor(appContext, packageName, kind),
                    packageName = packageName,
                    databasePath = path,
                    kind = kind,
                )
            }.distinctBy { it.id }.take(MAX_SOURCES)
            writeSourceCache(appContext, discovered)
            AndroidAgentLogger.debug {
                "External history scan completed: duration_ms=${SystemClock.elapsedRealtime() - scanStartedAt} " +
                    "paths=${paths.size} sources=${discovered.size} truncated=${result.truncated}"
            }
            discovered
        }
    }

    private fun writeSourceCache(context: Context, sources: List<ExternalHistorySource>) {
        val array = JSONArray()
        sources.forEach { source ->
            array.put(
                JSONObject()
                    .put("id", source.id)
                    .put("label", source.label)
                    .put("packageName", source.packageName)
                    .put("databasePath", source.databasePath)
                    .put("kind", source.kind.name),
            )
        }
        context.applicationContext
            .getSharedPreferences(SOURCE_CACHE_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(SOURCE_CACHE_KEY, array.toString())
            .putLong(SOURCE_CACHE_TIME_KEY, System.currentTimeMillis())
            .putInt(SOURCE_CACHE_VERSION_KEY, SOURCE_CACHE_VERSION)
            .apply()
    }

    /** A small private on-disk index lets the history pane show its rows before Root refresh completes. */
    fun cachedConversations(
        context: Context,
        source: ExternalHistorySource,
    ): ExternalHistoryConversationsCache? {
        val cacheFile = conversationCacheFile(context, source)
        if (!cacheFile.isFile) return null
        if (cacheFile.length() !in 1..512_000) {
            cacheFile.delete()
            return null
        }
        val root = runCatching { JSONObject(cacheFile.readText(Charsets.UTF_8)) }.getOrNull()
        if (root == null) {
            cacheFile.delete()
            return null
        }
        if (root.optInt("version") != CONVERSATION_CACHE_VERSION) {
            cacheFile.delete()
            return null
        }
        val scannedAt = root.optLong("scannedAt")
        if (scannedAt <= 0L) return null
        val array = root.optJSONArray("rows") ?: return null
        val rows = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").takeIf(String::isNotBlank) ?: continue
                add(
                    ExternalConversationRow(
                        id = id,
                        title = item.optString("title"),
                        updatedAt = item.optLong("updatedAt"),
                        projectId = if (item.isNull("projectId")) null else {
                            item.optString("projectId").takeIf(String::isNotBlank)
                        },
                    ),
                )
            }
        }.take(MAX_CONVERSATIONS)
        val age = System.currentTimeMillis() - scannedAt
        return ExternalHistoryConversationsCache(
            conversations = rows,
            scannedAtMillis = scannedAt,
            isFresh = age in 0 until CONVERSATION_CACHE_TTL_MS,
        )
    }

    private fun writeConversationCache(
        context: Context,
        source: ExternalHistorySource,
        conversations: List<ExternalConversationRow>,
    ) {
        val rows = JSONArray()
        conversations.take(MAX_CONVERSATIONS).forEach { row ->
            rows.put(
                JSONObject()
                    .put("id", row.id)
                    .put("title", row.title)
                    .put("updatedAt", row.updatedAt)
                    .put("projectId", row.projectId ?: JSONObject.NULL),
            )
        }
        val root = JSONObject()
            .put("version", CONVERSATION_CACHE_VERSION)
            .put("scannedAt", System.currentTimeMillis())
            .put("rows", rows)
        val target = conversationCacheFile(context, source)
        val temporary = File(target.parentFile, "${target.name}.tmp")
        runCatching {
            target.parentFile?.mkdirs()
            temporary.writeText(root.toString(), Charsets.UTF_8)
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
        }.onFailure {
            temporary.delete()
            AndroidAgentLogger.warn("External history index cache write failed: ${it.javaClass.simpleName}")
        }
    }

    private fun conversationCacheFile(context: Context, source: ExternalHistorySource): File =
        File(
            context.applicationContext.cacheDir,
            "external-history-index-${cacheToken("${source.id}\u0000${source.databasePath}")}.json",
        )

    private fun databaseSnapshotFile(context: Context, source: ExternalHistorySource): File =
        File(
            context.applicationContext.cacheDir,
            "external-history-snapshot-${cacheToken("${source.id}\u0000${source.databasePath}")}.db",
        )

    private fun cacheToken(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

    suspend fun conversations(
        context: Context,
        source: ExternalHistorySource,
        forceRefresh: Boolean = false,
    ): List<ExternalConversationRow> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val cacheKey = "${source.id}\u0000${source.databasePath}"
        val mutex = conversationScanMutexes.getOrPut(cacheKey) { Mutex() }
        mutex.withLock {
            val previousCache = cachedConversations(appContext, source)
            previousCache?.let { cached ->
                if (cached.isFresh && !forceRefresh) return@withLock cached.conversations
            }
            val scanStartedAt = SystemClock.elapsedRealtime()
            val rows = when (source.kind) {
                ExternalHistoryKind.ETA -> withEtaDatabase(appContext, source, forceRefresh) { database ->
                    database.conversationDao().conversationListMetadata().mapNotNull { row ->
                        if (row.id.isBlank()) return@mapNotNull null
                        ExternalConversationRow(
                            id = row.id,
                            title = row.title,
                            updatedAt = row.updatedAt,
                            projectId = row.projectId,
                        )
                    }
                }.orEmpty().take(MAX_CONVERSATIONS)

                ExternalHistoryKind.AICODE, ExternalHistoryKind.AIVERSE ->
                    withSqliteDatabase(appContext, source, forceRefresh) { database ->
                        readAgentSessions(database)
                    }.orEmpty().take(MAX_CONVERSATIONS)

                ExternalHistoryKind.MELON_CODE ->
                    withSqliteDatabase(appContext, source, forceRefresh) { database ->
                        readMelonCodeConversations(database)
                    }.orEmpty().take(MAX_CONVERSATIONS)

                ExternalHistoryKind.RIKKAHUB ->
                    withSqliteDatabase(appContext, source, forceRefresh) { database ->
                        readRikkahubConversations(database)
                    }.orEmpty().take(MAX_CONVERSATIONS)

                ExternalHistoryKind.DSH_GO ->
                    readDshConversations(appContext, source, forceRefresh).take(MAX_CONVERSATIONS)

                ExternalHistoryKind.DSH_TAVERN ->
                    withSqliteDatabase(appContext, source, forceRefresh) { database ->
                        readDshTavernConversations(database)
                    }.orEmpty().take(MAX_CONVERSATIONS)
            }
            if (rows.isEmpty() && previousCache?.conversations?.isNotEmpty() == true) {
                AndroidAgentLogger.warn(
                    "External history refresh returned no rows; preserving stale cache: kind=${source.kind}",
                )
                return@withLock previousCache.conversations
            }
            writeConversationCache(appContext, source, rows)
            AndroidAgentLogger.debug {
                "External history conversation index completed: kind=${source.kind} " +
                    "duration_ms=${SystemClock.elapsedRealtime() - scanStartedAt} rows=${rows.size}"
            }
            rows
        }
    }

    suspend fun messages(
        context: Context,
        source: ExternalHistorySource,
        conversationId: String,
    ): List<ExternalMessageRow> = withContext(Dispatchers.IO) {
        val readStartedAt = SystemClock.elapsedRealtime()
        val messages = when (source.kind) {
            ExternalHistoryKind.ETA -> withEtaDatabase(context, source) { database ->
                database.conversationDao().messagesPage(conversationId, MAX_MESSAGES, 0).map { row ->
                    ExternalMessageRow(
                        id = row.id,
                        role = row.type,
                        content = row.content,
                        toolName = row.toolName,
                    )
                }
            }.orEmpty()

            ExternalHistoryKind.AICODE, ExternalHistoryKind.AIVERSE ->
                withSqliteDatabase(context, source) { database ->
                    readAgentMessages(database, conversationId)
                }.orEmpty()

            ExternalHistoryKind.MELON_CODE ->
                withSqliteDatabase(context, source) { database ->
                    readMelonCodeMessages(database, conversationId)
                }.orEmpty()

            ExternalHistoryKind.RIKKAHUB ->
                withSqliteDatabase(context, source) { database ->
                    readRikkahubMessages(database, conversationId)
                }.orEmpty()

            ExternalHistoryKind.DSH_GO ->
            readDshMessages(context, source, conversationId)

            ExternalHistoryKind.DSH_TAVERN ->
                withSqliteDatabase(context, source) { database ->
                    readDshTavernMessages(database, conversationId)
                }.orEmpty()
        }
        AndroidAgentLogger.debug {
            "External history messages completed: kind=${source.kind} " +
                "duration_ms=${SystemClock.elapsedRealtime() - readStartedAt} count=${messages.size}"
        }
        messages
    }

    /**
     * Resolve only a per-conversation working directory the source app actually recorded.
     * No transcript is moved or copied into Eta. DSH stores its authoritative cwd in the
     * first session header; Eta-derived apps use their known conversation workspace layout.
     */
    suspend fun workspacePath(
        context: Context,
        source: ExternalHistorySource,
        conversationId: String,
        projectId: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        RootAccess.awaitOrRetryIfPreviouslyGranted(context)
        if (!RootAccess.isGranted || conversationId.isBlank()) return@withContext null
        val supportsProjectTable = source.kind in setOf(
            ExternalHistoryKind.ETA,
            ExternalHistoryKind.MELON_CODE,
            ExternalHistoryKind.AICODE,
            ExternalHistoryKind.AIVERSE,
        )
        val projectDirectory = projectId?.takeIf { supportsProjectTable }?.let {
            externalProjectDirectory(context.applicationContext, source, it)
        }
        if (projectDirectory != null) {
            externalProjectWorkspace(source, projectDirectory.first, projectDirectory.second)?.let {
                return@withContext it
            }
        }
        when (source.kind) {
            ExternalHistoryKind.ETA,
            ExternalHistoryKind.MELON_CODE,
            ExternalHistoryKind.AICODE,
            ExternalHistoryKind.AIVERSE -> etaDerivedConversationWorkspace(source, conversationId, projectId)

            ExternalHistoryKind.DSH_GO -> dshConversationWorkspace(context, source, conversationId)
            ExternalHistoryKind.RIKKAHUB, ExternalHistoryKind.DSH_TAVERN -> null
        }
    }

    fun rememberImportedConversation(
        context: Context,
        localConversationId: String,
        source: ExternalHistorySource,
        externalConversationId: String,
        workspacePath: String?,
    ) {
        if (localConversationId.isBlank() || externalConversationId.isBlank()) return
        val origin = JSONObject()
            .put("sourceId", source.id)
            .put("sourceLabel", source.label)
            .put("packageName", source.packageName)
            .put("kind", source.kind.name)
            .put("databasePath", source.databasePath)
            .put("externalConversationId", externalConversationId)
            .put("workspacePath", workspacePath ?: JSONObject.NULL)
        context.applicationContext
            .getSharedPreferences("external_history_imports", Context.MODE_PRIVATE)
            .edit()
            .putString("$IMPORTED_ORIGIN_PREFIX$localConversationId", origin.toString())
            .apply()
    }

    fun importedConversationOrigin(
        context: Context,
        localConversationId: String,
    ): ImportedConversationOrigin? {
        if (localConversationId.isBlank()) return null
        val raw = context.applicationContext
            .getSharedPreferences("external_history_imports", Context.MODE_PRIVATE)
            .getString("$IMPORTED_ORIGIN_PREFIX$localConversationId", null)
            ?: return null
        val item = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val sourceId = item.optString("sourceId").takeIf(String::isNotBlank) ?: return null
        val sourceLabel = item.optString("sourceLabel").takeIf(String::isNotBlank) ?: return null
        val packageName = item.optString("packageName").takeIf(String::isNotBlank) ?: return null
        val kind = runCatching { ExternalHistoryKind.valueOf(item.optString("kind")) }.getOrNull() ?: return null
        val databasePath = item.optString("databasePath")
            .takeIf(ExternalDataPaths::isExternalDataPath) ?: return null
        val externalId = item.optString("externalConversationId").takeIf(String::isNotBlank) ?: return null
        val workspacePath = item.optString("workspacePath")
            .takeIf { it.isNotBlank() && it.startsWith('/') }
        return ImportedConversationOrigin(
            sourceId = sourceId,
            sourceLabel = sourceLabel,
            packageName = packageName,
            kind = kind,
            databasePath = databasePath,
            externalConversationId = externalId,
            workspacePath = workspacePath,
        )
    }

    private fun etaDerivedConversationWorkspace(
        source: ExternalHistorySource,
        conversationId: String,
        projectId: String?,
    ): String? {
        val dataRoot = source.databasePath.substringBeforeLast("/databases/", "")
            .takeIf(String::isNotBlank)
            ?: return null
        val safeConversationId = safeWorkspaceSegment(conversationId) ?: return null
        val safeProjectId = projectId?.let(::safeWorkspaceSegment)
        val candidates = buildList {
            safeProjectId?.let { project ->
                add("$dataRoot/files/terminal-user/workspace/projects/$project")
                add("$dataRoot/files/terminal/workspace/projects/$project")
            }
            add("$dataRoot/files/terminal-user/workspace/conversations/$safeConversationId")
            add("$dataRoot/files/terminal/workspace/conversations/$safeConversationId")
            add("$dataRoot/files/workspace/conversations/$safeConversationId")
            add("${TerminalRuntime.ROOT_WORKSPACE_PATH}/conversations/$safeConversationId")
        }.distinct()
        return candidates.firstNotNullOfOrNull { path ->
            val allowedRoot = if (path.startsWith("$dataRoot/")) dataRoot else TerminalRuntime.ROOT_WORKSPACE_PATH
            canonicalReadableDirectory(path, listOf(allowedRoot))
        }
    }

    private suspend fun externalProjectDirectory(
        context: Context,
        source: ExternalHistorySource,
        projectId: String,
    ): Pair<String, String?>? {
        if (!projectId.matches(Regex("[A-Za-z0-9._-]{1,128}"))) return null
        return withSqliteDatabase(context, source) { database ->
            val columns = tableColumns(database, "projects")
            if ("id" !in columns) return@withSqliteDatabase null
            val kindColumn = when {
                "working_dir_kind" in columns -> "working_dir_kind"
                "workingDirKind" in columns -> "workingDirKind"
                else -> null
            }
            val pathColumn = when {
                "working_dir_path" in columns -> "working_dir_path"
                "workingDirPath" in columns -> "workingDirPath"
                else -> null
            }
            if (pathColumn == null) return@withSqliteDatabase null
            val kindExpression = kindColumn ?: "'none'"
            database.rawQuery(
                "SELECT $kindExpression, $pathColumn FROM projects WHERE id = ? LIMIT 1",
                arrayOf(projectId),
            ).use { cursor ->
                if (!cursor.moveToFirst()) null
                else cursor.getString(0).orEmpty() to cursor.getString(1)?.takeIf(String::isNotBlank)
            }
        }
    }

    private fun externalProjectWorkspace(
        source: ExternalHistorySource,
        rawKind: String,
        rawPath: String?,
    ): String? {
        val kind = ProjectWorkingDirKind.fromWire(rawKind)
        val raw = rawPath?.trim()?.takeIf(String::isNotBlank) ?: return null
        val dataRoot = source.databasePath.substringBeforeLast("/databases/", "")
            .takeIf(String::isNotBlank)
        val workspaceRoots = buildList {
            add(TerminalRuntime.ROOT_WORKSPACE_PATH)
            dataRoot?.let { root ->
                add("$root/files/terminal-user/workspace")
                add("$root/files/terminal/workspace")
                add("$root/files/workspace")
            }
        }.distinct()
        return when (kind) {
            ProjectWorkingDirKind.WORKSPACE -> {
                val relative = ProjectRepository.normalizeWorkspaceRelativePath(raw) ?: return null
                workspaceRoots.firstNotNullOfOrNull { root ->
                    val candidate = if (relative == ".") root else "$root/$relative"
                    canonicalReadableDirectory(candidate, listOf(root))
                }
            }

            ProjectWorkingDirKind.ANDROID -> {
                val safeRoots = buildList {
                    add("/storage/emulated/0")
                    add(TerminalRuntime.ROOT_WORKSPACE_PATH)
                    dataRoot?.let(::add)
                }
                canonicalReadableDirectory(raw, safeRoots)
            }

            ProjectWorkingDirKind.LINUX -> {
                if (raw == TerminalRuntime.LINUX_WORKSPACE_PATH ||
                    raw.startsWith("${TerminalRuntime.LINUX_WORKSPACE_PATH}/")
                ) {
                    val relative = ProjectRepository.normalizeWorkspaceRelativePath(raw)
                        ?: return null
                    workspaceRoots.firstNotNullOfOrNull { root ->
                        val candidate = if (relative == ".") root else "$root/$relative"
                        canonicalReadableDirectory(candidate, listOf(root))
                    }
                } else {
                    val relative = raw.removePrefix("/")
                    if (!raw.startsWith('/') || relative.split('/').any { it == ".." || it.isBlank() }) {
                        return null
                    }
                    val rootfsDirectories = dataRoot?.let(::externalRootfsDirectories).orEmpty()
                    rootfsDirectories.firstNotNullOfOrNull { rootfs ->
                        canonicalReadableDirectory(
                            File(rootfs, relative).path,
                            listOf(rootfs),
                        )
                    }
                }
            }

            ProjectWorkingDirKind.NONE -> null
        }
    }

    private fun externalRootfsDirectories(dataRoot: String): List<String> {
        val base = shellQuote(dataRoot)
        val command = """
            base=$base
            for rootfs in \
                "${'$'}base"/files/terminal-user/proot/*/rootfs \
                "${'$'}base"/files/terminal/proot/*/rootfs \
                "${'$'}base"/files/terminal/*/rootfs; do
                [ -d "${'$'}rootfs" ] || continue
                readlink -f -- "${'$'}rootfs"
            done
        """.trimIndent()
        val output = runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                val result = executor.execute(
                    command = command,
                    timeoutMillis = 5_000L,
                    maxOutputBytes = 16 * 1024,
                    useInitMountNamespace = true,
                )
                result.stdout.takeIf { result.ok }
            }
        }.getOrNull() ?: return emptyList()
        return output.lineSequence()
            .map(String::trim)
            .filter { it.startsWith('/') }
            .distinct()
            .mapNotNull { canonicalReadableDirectory(it, listOf(dataRoot)) }
            .toList()
    }

    private fun dshConversationWorkspace(
        context: Context,
        source: ExternalHistorySource,
        conversationId: String,
    ): String? {
        val session = listDshSessionLogs(context.applicationContext, source, forceRefresh = false)
            .firstOrNull { it.id == conversationId } ?: return null
        val cacheFile = dshMessageCacheFile(context, source, conversationId)
        if (!cacheFile.isFile || System.currentTimeMillis() - cacheFile.lastModified() !in 0 until DSH_MESSAGE_CACHE_TTL_MS) {
            cacheFile.delete()
            pruneDshMessageCache(context.applicationContext, cacheFile)
            if (!OriginalEtaDataSync.copyRootFile(
                    session.path,
                    cacheFile,
                    useInitMountNamespace = true,
                    maxBytes = MAX_DSH_SESSION_FILE_BYTES,
                )
            ) {
                return null
            }
            cacheFile.setLastModified(System.currentTimeMillis())
        }
        val cwd = runCatching {
            val rawInput = cacheFile.inputStream()
            val decoded = if (session.compressed) ZstdInputStream(rawInput) else rawInput
            decoded.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readLine()?.let { line -> JSONObject(line).optString("cwd") }
            }
        }.getOrNull()?.takeIf { it.startsWith('/') && it.length <= 4096 } ?: return null

        val sessionsMarker = "/root/.dsh/sessions"
        val markerIndex = source.databasePath.lastIndexOf(sessionsMarker)
        val rootfsPath = source.databasePath.takeIf { markerIndex > 0 }
            ?.substring(0, markerIndex)
            ?: return null
        val candidates = buildList {
            if (cwd.startsWith("/storage/emulated/0/")) add(cwd)
            val guestRelative = cwd.removePrefix("/").split('/')
            if (guestRelative.none { it == ".." || it.isBlank() }) {
                add(guestRelative.fold(File(rootfsPath)) { current, segment -> File(current, segment) }.path)
            }
        }.distinct()
        return candidates.firstNotNullOfOrNull { path ->
            val allowedRoots = if (path.startsWith("/storage/emulated/0/")) {
                listOf("/storage/emulated/0")
            } else {
                listOf(rootfsPath, "/storage/emulated/0")
            }
            canonicalReadableDirectory(path, allowedRoots)
        }
    }

    private fun canonicalReadableDirectory(
        path: String,
        allowedRoots: List<String>,
    ): String? {
        if (!path.startsWith('/') || path.length > 4096 || '\u0000' in path) return null
        val rootLoop = allowedRoots.distinct().joinToString(" ") { shellQuote(it) }
        val command = buildString {
            append("target=$(readlink -f -- ").append(shellQuote(path)).append(") || exit 1; ")
            append("[ -d \"${'$'}target\" ] && [ -r \"${'$'}target\" ] && [ -x \"${'$'}target\" ] || exit 2; ")
            append("for root in ").append(rootLoop).append("; do ")
            append("root=$(readlink -f -- \"${'$'}root\") || continue; ")
            append("case \"${'$'}target\" in \"${'$'}root\"|\"${'$'}root\"/*) printf '%s\\n' \"${'$'}target\"; exit 0;; esac; ")
            append("done; exit 3")
        }
        return runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                val result = executor.execute(
                    command = command,
                    timeoutMillis = 4_000L,
                    maxOutputBytes = 4_096,
                    useInitMountNamespace = true,
                )
                result.stdout.trim().takeIf {
                    result.ok && it.startsWith('/') && it.length <= 4096 && '\n' !in it
                }
            }
        }.getOrNull()
    }

    private fun safeWorkspaceSegment(raw: String): String? {
        val safe = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").take(96)
        return safe.takeIf(String::isNotBlank)
    }

    private fun dshMessageCacheFile(
        context: Context,
        source: ExternalHistorySource,
        conversationId: String,
    ): File = File(
        context.applicationContext.cacheDir,
        "external-dsh-message-${cacheToken("${source.id}\u0000${source.databasePath}\u0000$conversationId")}.jsonl",
    )

    private suspend fun <T> withEtaDatabase(
        context: Context,
        source: ExternalHistorySource,
        forceRefresh: Boolean = false,
        block: suspend (EtaDatabase) -> T,
    ): T? {
        val appContext = context.applicationContext
        val mutex = sourceDatabaseMutexes.getOrPut("${source.id}\u0000${source.databasePath}") { Mutex() }
        return mutex.withLock {
            val snapshot = ensureDatabaseSnapshot(appContext, source, forceRefresh) ?: return@withLock null
            // Room may migrate its copy. Keep the cached root snapshot pristine and use a throwaway local copy.
            val name = "external-history-${cacheToken("${source.id}\u0000${source.databasePath}")}.db"
            val databaseFile = appContext.getDatabasePath(name)
            databaseFile.parentFile?.mkdirs()
            deleteDatabaseFiles(databaseFile)
            try {
                snapshot.copyTo(databaseFile, overwrite = true)
                listOf("-wal", "-shm").forEach { suffix ->
                    val sourceSidecar = File(snapshot.path + suffix)
                    if (sourceSidecar.isFile) sourceSidecar.copyTo(File(databaseFile.path + suffix), overwrite = true)
                }
            } catch (failure: Exception) {
                deleteDatabaseFiles(databaseFile)
                AndroidAgentLogger.warn(
                    "External history local snapshot copy failed: ${failure.javaClass.simpleName}",
                )
                return@withLock null
            }
            try {
                val database = EtaDatabase.openNamedDatabase(appContext, name)
                try {
                    block(database)
                } finally {
                    try {
                        database.close()
                    } catch (_: Exception) {}
                }
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("External history read failed: ${failure.message}")
                null
            } finally {
                deleteDatabaseFiles(databaseFile)
            }
        }
    }

    private suspend fun <T> withSqliteDatabase(
        context: Context,
        source: ExternalHistorySource,
        forceRefresh: Boolean = false,
        block: (SQLiteDatabase) -> T,
    ): T? {
        val appContext = context.applicationContext
        val mutex = sourceDatabaseMutexes.getOrPut("${source.id}\u0000${source.databasePath}") { Mutex() }
        return mutex.withLock {
            val databaseFile = ensureDatabaseSnapshot(appContext, source, forceRefresh) ?: return@withLock null
            try {
                val database = SQLiteDatabase.openDatabase(
                    databaseFile.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY,
                )
                try {
                    block(database)
                } finally {
                    try {
                        database.close()
                    } catch (_: Exception) {}
                }
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("External history read failed (${source.kind}): ${failure.message}")
                null
            }
        }
    }

    /** Retain one read-only snapshot briefly so listing and opening a row don't repeat Root file copies. */
    private fun ensureDatabaseSnapshot(
        context: Context,
        source: ExternalHistorySource,
        forceRefresh: Boolean,
    ): File? {
        val target = databaseSnapshotFile(context, source)
        val age = System.currentTimeMillis() - target.lastModified()
        if (!forceRefresh && target.isFile && age in 0 until DATABASE_SNAPSHOT_TTL_MS) return target

        val temporary = File(target.parentFile, "${target.name}.tmp")
        deleteDatabaseFiles(temporary)
        if (!OriginalEtaDataSync.copyRootFile(source.databasePath, temporary, useInitMountNamespace = true)) {
            deleteDatabaseFiles(temporary)
            return target.takeIf { it.isFile && it.length() > 0L }
        }
        listOf("-wal", "-shm").forEach { suffix ->
            OriginalEtaDataSync.copyRootFile(
                "${source.databasePath}$suffix",
                File(temporary.path + suffix),
                useInitMountNamespace = true,
            )
        }
        deleteDatabaseFiles(target)
        if (!temporary.renameTo(target)) {
            runCatching { temporary.copyTo(target, overwrite = true) }
                .onFailure {
                    deleteDatabaseFiles(temporary)
                    deleteDatabaseFiles(target)
                    AndroidAgentLogger.warn("External history snapshot cache failed: ${it.javaClass.simpleName}")
                    return null
                }
            listOf("-wal", "-shm").forEach { suffix ->
                val temporarySidecar = File(temporary.path + suffix)
                if (temporarySidecar.isFile) {
                    try {
                        temporarySidecar.copyTo(File(target.path + suffix), overwrite = true)
                    } catch (_: Exception) {}
                }
            }
            deleteDatabaseFiles(temporary)
        } else {
            listOf("-wal", "-shm").forEach { suffix ->
                val temporarySidecar = File(temporary.path + suffix)
                if (temporarySidecar.isFile) {
                    val targetSidecar = File(target.path + suffix)
                    if (!temporarySidecar.renameTo(targetSidecar)) {
                        try {
                            temporarySidecar.copyTo(targetSidecar, overwrite = true)
                        } catch (_: Exception) {}
                        temporarySidecar.delete()
                    }
                }
            }
        }
        target.setLastModified(System.currentTimeMillis())
        return target.takeIf { it.isFile && it.length() > 0L }
    }

    private fun readAgentSessions(database: SQLiteDatabase): List<ExternalConversationRow> {
        val columns = tableColumns(database, "chat_sessions")
        if (columns.isEmpty()) return emptyList()
        val parentFilter = if ("parentId" in columns) " WHERE session.parentId IS NULL" else ""
        val projectExpression = when {
            "project_id" in columns -> "session.project_id"
            "projectId" in columns -> "session.projectId"
            else -> "NULL"
        }
        val query = "SELECT session.id, session.title, session.updatedAt, $projectExpression " +
            "FROM chat_sessions AS session$parentFilter " +
            "ORDER BY session.updatedAt DESC LIMIT $MAX_CONVERSATIONS"
        return database.rawQuery(query, null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0).orEmpty()
                    if (id.isBlank()) continue
                    add(
                        ExternalConversationRow(
                            id = id,
                            title = cursor.getString(1).orEmpty(),
                            updatedAt = cursor.getLong(2),
                            projectId = cursor.getString(3),
                        ),
                    )
                }
            }
        }
    }

    private fun readAgentMessages(database: SQLiteDatabase, conversationId: String): List<ExternalMessageRow> {
        val columns = tableColumns(database, "agent_messages")
        if (columns.isEmpty()) return emptyList()
        val toolColumn = if ("toolName" in columns) "toolName" else "NULL"
        return database.rawQuery(
            "SELECT id, role, content, $toolColumn FROM agent_messages " +
                "WHERE sessionId = ? ORDER BY timestamp ASC LIMIT $MAX_MESSAGES",
            arrayOf(conversationId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val content = cursor.getString(2).orEmpty()
                    val role = cursor.getString(1).orEmpty().lowercase()
                    if (content.isBlank() && role != "tool") continue
                    add(
                        ExternalMessageRow(
                            id = cursor.getString(0).orEmpty(),
                            role = role,
                            content = content,
                            toolName = cursor.getString(3),
                        ),
                    )
                }
            }
        }
    }

    /**
     * Melon Code 1.1.3 使用 Eta 系 `eta.db`，但直接以只读 SQLite 读取，避免 Room 因外部
     * 应用的数据库版本不同而尝试迁移或拒绝打开。该包当前固定使用 conversations /
     * conversation_messages；字段仍按表结构探测，兼容旧版缺少的可选列。
     */
    private fun readMelonCodeConversations(database: SQLiteDatabase): List<ExternalConversationRow> {
        val columns = tableColumns(database, "conversations")
        if (!setOf("id", "title").all(columns::contains)) return emptyList()
        val updatedColumn = when {
            "updated_at" in columns -> "updated_at"
            "updatedAt" in columns -> "updatedAt"
            else -> null
        }
        val updatedExpression = updatedColumn?.let { "conversation.$it" } ?: "0"
        val updatedOrder = updatedColumn?.let { "conversation.$it" } ?: "conversation.rowid"
        val projectExpression = if ("project_id" in columns) "conversation.project_id" else "NULL"
        return database.rawQuery(
            """
                SELECT conversation.id, conversation.title, $updatedExpression,
                    $projectExpression
                FROM conversations AS conversation
                ORDER BY $updatedOrder DESC
                LIMIT $MAX_CONVERSATIONS
            """.trimIndent(),
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0).orEmpty()
                    if (id.isBlank()) continue
                    add(
                        ExternalConversationRow(
                            id = id,
                            title = cursor.getString(1).orEmpty(),
                            updatedAt = cursor.getLong(2),
                            projectId = cursor.getString(3),
                        ),
                    )
                }
            }
        }
    }

    private fun readMelonCodeMessages(database: SQLiteDatabase, conversationId: String): List<ExternalMessageRow> {
        val columns = tableColumns(database, "conversation_messages")
        if (!setOf("id", "conversation_id", "type", "content").all(columns::contains)) return emptyList()
        val orderColumn = when {
            "sort_index" in columns -> "sort_index"
            "timestamp" in columns -> "timestamp"
            else -> "rowid"
        }
        val toolNameColumn = if ("tool_name" in columns) "tool_name" else "NULL"
        val resultSummaryColumn = if ("result_summary" in columns) "result_summary" else "NULL"
        return database.rawQuery(
            "SELECT id, type, content, $toolNameColumn, $resultSummaryColumn " +
                "FROM conversation_messages WHERE conversation_id = ? " +
                "ORDER BY $orderColumn ASC LIMIT $MAX_MESSAGES",
            arrayOf(conversationId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0).orEmpty()
                    val type = cursor.getString(1).orEmpty().lowercase()
                    val rawContent = cursor.getString(2).orEmpty()
                    val toolName = cursor.getString(3)?.takeIf(String::isNotBlank)
                    val resultSummary = cursor.getString(4).orEmpty()
                    val content = restoreMelonChunkedText(database, id, rawContent)
                        .ifBlank { resultSummary }
                        .take(MAX_EXTERNAL_MESSAGE_CHARS)
                    val role = when (type) {
                        "user" -> "user"
                        "tool" -> "tool"
                        "assistant" -> "assistant"
                        "system_notice", "system", "developer" -> "assistant"
                        else -> continue
                    }
                    if (content.isBlank() && role != "tool") continue
                    add(
                        ExternalMessageRow(
                            id = id,
                            role = role,
                            content = if (type in setOf("system_notice", "system", "developer")) {
                                "[历史状态/说明]\n$content"
                            } else {
                                content
                            },
                            toolName = toolName,
                        ),
                    )
                }
            }
        }
    }

    /** 只解码外部 Eta 系数据库使用的文本分块引用；长度与分块索引校验失败时保留可见诊断。 */
    private fun restoreMelonChunkedText(database: SQLiteDatabase, messageId: String, stored: String): String {
        if (!stored.startsWith(MELON_CHUNK_REFERENCE_PREFIX)) return stored
        val reference = stored.removePrefix(MELON_CHUNK_REFERENCE_PREFIX).split(':')
        val chunkCount = reference.getOrNull(0)?.toIntOrNull() ?: return "[历史长文本引用无效]"
        val expectedLength = reference.getOrNull(1)?.toIntOrNull() ?: return "[历史长文本引用无效]"
        if (chunkCount !in 1..MAX_TEXT_CHUNKS || expectedLength !in 1..MAX_EXTERNAL_MESSAGE_CHARS) {
            return "[历史长文本超过读取上限]"
        }
        if (!tableExists(database, "agent_text_chunks")) return "[历史长文本分块缺失]"
        val result = StringBuilder(expectedLength)
        val chunks = runCatching {
            database.rawQuery(
                "SELECT chunk_index, content FROM agent_text_chunks " +
                    "WHERE owner_table = 'conversation_messages' AND owner_id = ? AND field = 'content' " +
                    "ORDER BY chunk_index ASC LIMIT ?",
                arrayOf(messageId, chunkCount.toString()),
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.getInt(0) to cursor.getString(1).orEmpty())
                }
            }
        }.getOrDefault(emptyList())
        chunks.forEachIndexed { index, (chunkIndex, content) ->
            if (chunkIndex != index) return "[历史长文本分块不完整]"
            if (result.length + content.length > MAX_EXTERNAL_MESSAGE_CHARS) {
                return result.append("\n[后续长文本已截断]").toString()
            }
            result.append(content)
        }
        if (chunks.size != chunkCount || result.length != expectedLength) {
            result.append("\n[历史长文本可能不完整]")
        }
        return result.toString()
    }

    private fun readRikkahubConversations(database: SQLiteDatabase): List<ExternalConversationRow> {
        if (!tableExists(database, "ConversationEntity")) return emptyList()
        return database.rawQuery(
            "SELECT id, title, update_at FROM ConversationEntity " +
                "ORDER BY update_at DESC LIMIT $MAX_CONVERSATIONS",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0).orEmpty()
                    if (id.isBlank()) continue
                    add(
                        ExternalConversationRow(
                            id = id,
                            title = cursor.getString(1).orEmpty(),
                            updatedAt = cursor.getLong(2),
                        ),
                    )
                }
            }
        }
    }

    private fun readRikkahubMessages(database: SQLiteDatabase, conversationId: String): List<ExternalMessageRow> {
        if (!tableExists(database, "message_node")) return emptyList()
        return database.rawQuery(
            "SELECT messages FROM message_node WHERE conversation_id = ? ORDER BY node_index ASC",
            arrayOf(conversationId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    addAll(parseRikkahubMessages(cursor.getString(0).orEmpty()))
                }
            }
        }
    }

    /** Rikkahub 的 message_node.messages 是 `List<UIMessage>` 的 JSON，文本在 parts 的 type=text 中。 */
    private fun parseRikkahubMessages(raw: String): List<ExternalMessageRow> {
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val message = array.optJSONObject(index) ?: continue
                val role = message.optString("role").lowercase()
                val parts = message.optJSONArray("parts") ?: continue
                val text = buildString {
                    for (partIndex in 0 until parts.length()) {
                        val part = parts.optJSONObject(partIndex) ?: continue
                        if (part.optString("type") == "text") {
                            append(part.optString("text"))
                        }
                    }
                }
                if (text.isBlank()) continue
                add(
                    ExternalMessageRow(
                        id = message.optString("id").ifBlank { "rikkahub-$index-${text.hashCode()}" },
                        role = role,
                        content = text.trim(),
                        authorName = sequenceOf(
                            message.optString("agentName"),
                            message.optJSONObject("metadata")?.optString("agentName").orEmpty(),
                        )
                            .map { it.trim().filterNot(Char::isISOControl).take(MAX_EXTERNAL_AGENT_NAME_CHARS) }
                            .firstOrNull { it.isNotEmpty() && !it.equals("null", ignoreCase = true) },
                    ),
                )
            }
        }
    }

    private fun readDshTavernConversations(database: SQLiteDatabase): List<ExternalConversationRow> {
        val chatColumns = tableColumns(database, "chats")
        if (!setOf("id", "title", "updated_at").all(chatColumns::contains)) return emptyList()
        return database.rawQuery(
            "SELECT id, title, updated_at FROM chats " +
                "ORDER BY updated_at DESC LIMIT $MAX_CONVERSATIONS",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0).orEmpty()
                    if (id.isBlank()) continue
                    add(
                        ExternalConversationRow(
                            id = id,
                            title = cursor.getString(1).orEmpty(),
                            updatedAt = cursor.getLong(2),
                        ),
                    )
                }
            }
        }
    }

    private fun readDshTavernMessages(
        database: SQLiteDatabase,
        conversationId: String,
    ): List<ExternalMessageRow> {
        val chatColumns = tableColumns(database, "chats")
        val nodeColumns = tableColumns(database, "nodes")
        if (!setOf("id", "chat_id", "role", "text").all(nodeColumns::contains)) return emptyList()

        val leafId = dshTavernCurrentLeaf(database, conversationId, chatColumns)
        if (leafId.isNullOrBlank() || "parent_id" !in nodeColumns || "depth" !in nodeColumns) {
            return readDshTavernFlatMessages(database, conversationId, nodeColumns)
        }

        val hiddenExpression = if ("hidden" in nodeColumns) "hidden" else "0"
        val parentHiddenExpression = if ("hidden" in nodeColumns) "parent.hidden" else "0"
        val speakerExpression = if ("speaker" in nodeColumns) "speaker" else "''"
        val parentSpeakerExpression = if ("speaker" in nodeColumns) "parent.speaker" else "''"
        val query = """
            WITH RECURSIVE selected_path(id, parent_id, depth, role, speaker, text, hidden) AS (
                SELECT id, parent_id, depth, role, $speakerExpression, text, $hiddenExpression
                FROM nodes WHERE id = ? AND chat_id = ?
                UNION ALL
                SELECT parent.id, parent.parent_id, parent.depth, parent.role,
                    $parentSpeakerExpression, parent.text, $parentHiddenExpression
                FROM nodes AS parent
                JOIN selected_path AS child ON parent.id = child.parent_id
                WHERE parent.chat_id = ?
            )
            SELECT id, role, speaker, text FROM selected_path
            WHERE hidden = 0 ORDER BY depth ASC LIMIT $MAX_MESSAGES
        """.trimIndent()
        val rows = mutableListOf<ExternalMessageRow>()
        database.rawQuery(query, arrayOf(leafId, conversationId, conversationId)).use { cursor ->
            while (cursor.moveToNext()) {
                val row = addDshTavernMessage(
                    id = cursor.getString(0).orEmpty(),
                    role = cursor.getString(1).orEmpty(),
                    speaker = cursor.getString(2).orEmpty(),
                    content = cursor.getString(3).orEmpty(),
                )
                if (row != null) rows += row
            }
        }
        return rows
    }

    private fun dshTavernCurrentLeaf(
        database: SQLiteDatabase,
        conversationId: String,
        chatColumns: Set<String>,
    ): String? {
        if ("current_leaf_id" !in chatColumns) return null
        return runCatching {
            database.rawQuery(
                "SELECT current_leaf_id FROM chats WHERE id = ? LIMIT 1",
                arrayOf(conversationId),
            ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
    }

    private fun readDshTavernFlatMessages(
        database: SQLiteDatabase,
        conversationId: String,
        nodeColumns: Set<String>,
    ): List<ExternalMessageRow> {
        val hiddenFilter = if ("hidden" in nodeColumns) " AND hidden = 0" else ""
        val speakerExpression = if ("speaker" in nodeColumns) "speaker" else "''"
        val depthExpression = if ("seq" in nodeColumns) "seq" else "rowid"
        val rows = mutableListOf<ExternalMessageRow>()
        database.rawQuery(
            "SELECT id, role, $speakerExpression, text FROM nodes " +
                "WHERE chat_id = ?$hiddenFilter ORDER BY $depthExpression ASC LIMIT $MAX_MESSAGES",
            arrayOf(conversationId),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val row = addDshTavernMessage(
                    id = cursor.getString(0).orEmpty(),
                    role = cursor.getString(1).orEmpty(),
                    speaker = cursor.getString(2).orEmpty(),
                    content = cursor.getString(3).orEmpty(),
                )
                if (row != null) rows += row
            }
        }
        return rows
    }

    private fun addDshTavernMessage(
        id: String,
        role: String,
        speaker: String,
        content: String,
    ): ExternalMessageRow? {
        if (content.isBlank()) return null
        val mappedRole = when (role.lowercase()) {
            "user" -> "user"
            "character", "narrator" -> "assistant"
            "system" -> "assistant"
            else -> return null
        }
        val renderedContent = when {
            role.equals("system", ignoreCase = true) -> "[历史系统说明]\n$content"
            role.equals("character", ignoreCase = true) && speaker.isNotBlank() -> "[$speaker]\n$content"
            else -> content
        }
        return ExternalMessageRow(id = id, role = mappedRole, content = renderedContent)
    }

    private fun readDshConversations(
        context: Context,
        source: ExternalHistorySource,
        forceRefresh: Boolean,
    ): List<ExternalConversationRow> =
        listDshSessionLogs(context, source, forceRefresh).take(MAX_CONVERSATIONS).map { session ->
            ExternalConversationRow(
                id = session.id,
                title = session.id,
                updatedAt = session.updatedAt,
                projectId = File(session.path).parentFile?.parentFile?.name,
            )
        }

    private fun readDshMessages(
        context: Context,
        source: ExternalHistorySource,
        conversationId: String,
    ): List<ExternalMessageRow> {
        val appContext = context.applicationContext
        val session = listDshSessionLogs(appContext, source, forceRefresh = false)
            .firstOrNull { it.id == conversationId } ?: return emptyList()
        val localFile = File(
            appContext.cacheDir,
            "external-dsh-message-${cacheToken("${source.id}\u0000${source.databasePath}\u0000$conversationId")}.jsonl",
        )
        localFile.parentFile?.mkdirs()
        val cacheAge = System.currentTimeMillis() - localFile.lastModified()
        if (!localFile.isFile || cacheAge !in 0 until DSH_MESSAGE_CACHE_TTL_MS) {
            localFile.delete()
            pruneDshMessageCache(appContext, localFile)
            if (!OriginalEtaDataSync.copyRootFile(
                    session.path,
                    localFile,
                    useInitMountNamespace = true,
                    maxBytes = MAX_DSH_SESSION_FILE_BYTES,
                )
            ) {
                AndroidAgentLogger.warn("External DSH session copy failed or exceeded the read limit: ${session.path}")
                return emptyList()
            }
            localFile.setLastModified(System.currentTimeMillis())
        }

        return try {
            val fileInput = localFile.inputStream()
            val decodedInput = if (session.compressed) ZstdInputStream(fileInput) else fileInput
            val reader = decodedInput.bufferedReader(Charsets.UTF_8)
            val messages = DshMessageAccumulator(
                conversationId,
                MAX_MESSAGES,
                MAX_EXTERNAL_MESSAGE_CHARS,
                MAX_DSH_SESSION_TEXT_CHARS,
                ::dshText,
            )
            reader.use {
                var lineIndex = 0
                while (true) {
                    val line = it.readLine() ?: break
                    if (lineIndex++ == 0 || line.isBlank() || line.length > MAX_EXTERNAL_MESSAGE_CHARS * 4) {
                        continue
                    }
                    val event = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    appendDshEvent(event, lineIndex, messages)
                }
            }
            messages.rows()
        } catch (failure: Exception) {
            AndroidAgentLogger.warn("External DSH session read failed: ${failure.message}")
            emptyList()
        }
    }

    private fun pruneDshMessageCache(context: Context, keep: File) {
        val files = context.cacheDir.listFiles()
            .orEmpty()
            .filter { file -> file.name.startsWith("external-dsh-message-") && file.extension == "jsonl" }
            .sortedByDescending(File::lastModified)
        val staleBefore = System.currentTimeMillis() - DSH_MESSAGE_CACHE_TTL_MS
        files.filter { it != keep && it.lastModified() < staleBefore }.forEach(File::delete)
        val active = files.filter { it == keep || it.lastModified() >= staleBefore }
        active.drop(2).filter { it != keep }.forEach(File::delete)
    }

    private fun appendDshEvent(
        event: JSONObject,
        lineIndex: Int,
        messages: DshMessageAccumulator,
    ) {
        val type = event.optString("type")
        val data = event.optJSONObject("data") ?: return
        val sequence = event.optLong("seq", lineIndex.toLong()).toString()
        when (type) {
            "agent/inbox/spliced" -> {
                val inserted = data.optJSONArray("inserted") ?: return
                for (index in 0 until inserted.length()) {
                    val message = inserted.optJSONObject(index) ?: continue
                    val role = message.optString("role").ifBlank {
                        if (message.optJSONObject("source")?.optString("kind") == "user") "user" else ""
                    }
                    messages.add(
                        message.optString("id"),
                        "$type-$sequence-$index",
                        role,
                        message.opt("content"),
                    )
                }
            }
            "user/message" -> messages.add(
                data.optString("id"),
                "$type-$sequence",
                "user",
                data.opt("content"),
            )
            "assistant/message", "tool/result" -> {
                val message = data.optJSONObject("message") ?: return
                val isTool = type == "tool/result"
                val toolName = message.optString("toolName")
                    .ifBlank { message.optString("name").ifBlank { data.optString("toolName") } }
                messages.add(
                    message.optString("id"),
                    "$type-$sequence",
                    if (isTool) "tool" else "assistant",
                    message.opt("content"),
                    toolName,
                )
            }
        }
    }

    private fun listDshSessionLogs(
        context: Context,
        source: ExternalHistorySource,
        forceRefresh: Boolean,
    ): List<DshSessionLog> {
        val cached = cachedDshSessionLogs(context, source)
        if (cached?.isFresh == true && !forceRefresh) return cached.sessions
        val root = shellQuote(source.databasePath)
        val names = "\\( -name 'session.jsonl' -o -name 'session.v*.jsonl' " +
            "-o -name 'session.jsonl.zstd' -o -name 'session.v*.jsonl.zstd' \\)"
        val find = "find $root -maxdepth 4 -type f $names -print 2>/dev/null"
        val command = "$find | while IFS= read -r f; do " +
            "mtime=\$(stat -c %Y \"\$f\" 2>/dev/null || echo 0); " +
            "printf '%s\\t%s\\n' \"\$mtime\" \"\$f\"; done; true"
        val result = runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                executor.execute(
                    command = command,
                    timeoutMillis = 10_000L,
                    maxOutputBytes = MAX_DSH_SESSION_SCAN_BYTES,
                    useInitMountNamespace = true,
                )
            }
        }.getOrNull() ?: return cached?.sessions.orEmpty()
        if (!result.ok && result.stdout.isBlank()) return cached?.sessions.orEmpty()

        val generationPattern = Regex("""^session(?:\.v(\d+))?\.jsonl(?:\.zstd)?$""")
        val entries = result.stdout.lineSequence().mapNotNull { line ->
            val separator = line.indexOf('\t')
            if (separator <= 0) return@mapNotNull null
            val updatedAtSeconds = line.substring(0, separator).toLongOrNull() ?: 0L
            val path = line.substring(separator + 1).trim()
            if (!path.startsWith("${source.databasePath.trimEnd('/')}/")) return@mapNotNull null
            val file = File(path)
            val match = generationPattern.matchEntire(file.name) ?: return@mapNotNull null
            val sessionDirectory = file.parentFile ?: return@mapNotNull null
            DshSessionLog(
                id = sessionDirectory.name,
                path = path,
                updatedAt = updatedAtSeconds.coerceAtLeast(0L) * 1000L,
                version = match.groupValues.getOrNull(1)?.toIntOrNull() ?: 0,
                compressed = file.name.endsWith(".zstd"),
            )
        }.toList()

        val sessions = entries
            .groupBy(DshSessionLog::id)
            .values
            .mapNotNull { versions ->
                versions.maxWithOrNull(compareBy<DshSessionLog> { it.version }.thenBy { it.updatedAt })
            }
            .sortedByDescending(DshSessionLog::updatedAt)
            .take(MAX_CONVERSATIONS)
        if (sessions.isEmpty() && cached?.sessions?.isNotEmpty() == true) return cached.sessions
        writeDshSessionLogsCache(context, source, sessions)
        return sessions
    }

    private fun cachedDshSessionLogs(context: Context, source: ExternalHistorySource): DshSessionLogsCache? {
        val file = dshSessionLogsCacheFile(context, source)
        if (!file.isFile || file.length() !in 1..512_000) return null
        val root = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        if (root.optInt("version") != DSH_SESSION_CACHE_VERSION) return null
        val scannedAt = root.optLong("scannedAt")
        if (scannedAt <= 0L) return null
        val rows = root.optJSONArray("sessions") ?: return null
        val sessions = buildList {
            for (index in 0 until rows.length()) {
                val item = rows.optJSONObject(index) ?: continue
                val id = item.optString("id").takeIf(String::isNotBlank) ?: continue
                val path = item.optString("path")
                    .takeIf { it.startsWith("${source.databasePath.trimEnd('/')}/") } ?: continue
                add(
                    DshSessionLog(
                        id = id,
                        path = path,
                        updatedAt = item.optLong("updatedAt"),
                        version = item.optInt("version"),
                        compressed = item.optBoolean("compressed"),
                    ),
                )
            }
        }.take(MAX_CONVERSATIONS)
        val age = System.currentTimeMillis() - scannedAt
        return DshSessionLogsCache(
            sessions = sessions,
            scannedAtMillis = scannedAt,
            isFresh = age in 0 until DSH_SESSION_CACHE_TTL_MS,
        )
    }

    private fun writeDshSessionLogsCache(
        context: Context,
        source: ExternalHistorySource,
        sessions: List<DshSessionLog>,
    ) {
        val rows = JSONArray()
        sessions.take(MAX_CONVERSATIONS).forEach { session ->
            rows.put(
                JSONObject()
                    .put("id", session.id)
                    .put("path", session.path)
                    .put("updatedAt", session.updatedAt)
                    .put("version", session.version)
                    .put("compressed", session.compressed),
            )
        }
        val target = dshSessionLogsCacheFile(context, source)
        val temporary = File(target.parentFile, "${target.name}.tmp")
        runCatching {
            temporary.writeText(
                JSONObject()
                    .put("version", DSH_SESSION_CACHE_VERSION)
                    .put("scannedAt", System.currentTimeMillis())
                    .put("sessions", rows)
                    .toString(),
                Charsets.UTF_8,
            )
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
        }.onFailure {
            temporary.delete()
            AndroidAgentLogger.warn("External DSH history index cache write failed: ${it.javaClass.simpleName}")
        }
    }

    private fun dshSessionLogsCacheFile(context: Context, source: ExternalHistorySource): File =
        File(
            context.applicationContext.cacheDir,
            "external-history-dsh-index-${cacheToken("${source.id}\u0000${source.databasePath}")}.json",
        )

    private fun dshText(value: Any?): String = when (value) {
        is String -> value
        is JSONArray -> buildString {
            for (index in 0 until value.length()) {
                val part = value.optJSONObject(index) ?: continue
                when (part.optString("type")) {
                    "text", "input_text", "output_text", "markdown" -> append(part.optString("text"))
                    "image", "input_image" -> append("[图片]")
                    "file", "input_file" -> append("[文件]")
                }
            }
        }
        is JSONObject -> {
            val directText = value.optString("text")
            if (directText.isNotBlank()) directText else dshText(value.opt("content"))
        }
        else -> ""
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun tableColumns(database: SQLiteDatabase, table: String): Set<String> =
        runCatching {
            database.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) add(cursor.getString(1).orEmpty())
                }
            }
        }.getOrDefault(emptySet())

    private fun tableExists(database: SQLiteDatabase, table: String): Boolean =
        runCatching {
            database.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1",
                arrayOf(table),
            ).use { it.moveToFirst() }
        }.getOrDefault(false)

    /** 直接枚举各应用的已知数据库名，避免 find 参数差异与全盘遍历。 */
    private fun buildDatabaseScanCommand(): String {
        val names = listOf(
            "eta.db",
            "milkcode.db",
            "aicode_agent_db",
            "aicode.db",
            "aiverse_agent_db",
            "aiverse.db",
            "rikka_hub",
            "rikka_hub.db",
            "rikkahub.db",
            "dsh.db",
        )
        val namedDatabases = ExternalDataPaths.rootsFor(null).flatMap { root ->
            names.map { name -> "$root/databases/$name" }
        }
        // Melon Code / AiCode builds may rename the Room database while keeping the same schema.
        // Probe all DB files only under these known app packages; don't traverse every app database.
        val knownAgentDatabases = knownAgentPackages.flatMap { packageName ->
            listOf(
                "/data/data/$packageName/databases/*",
                "/data/user/*/$packageName/databases/*",
                "/data/user_de/*/$packageName/databases/*",
            )
        }
        val globs = (namedDatabases + knownAgentDatabases).joinToString(" ")
        val knownNameScan = "for f in $globs; do [ -f \"\$f\" ] && echo \"\$f\"; done"
        val genericScan = "find /data/data/*/databases /data/user/*/*/databases " +
            "/data/user_de/*/*/databases -maxdepth 1 -type f -print 2>/dev/null"
        val dshSessionRoots = knownDshPackages.flatMap { packageName ->
            listOf(
                "/data/data/$packageName/files/runtime/rootfs/root/.dsh/sessions",
                "/data/user/*/$packageName/files/runtime/rootfs/root/.dsh/sessions",
                "/data/user_de/*/$packageName/files/runtime/rootfs/root/.dsh/sessions",
            )
        }.joinToString(" ")
        val dshSessionScan = "for d in $dshSessionRoots; do [ -d \"\$d\" ] && echo \"\$d\"; done"
        // 同时执行已知文件名扫描与通用目录扫描；不能因 Eta 的 eta.db 存在而跳过其他应用的改名数据库。
        return "$knownNameScan; $genericScan; $dshSessionScan; true"
    }

    private fun isSqliteSidecar(path: String): Boolean {
        val name = File(path).name
        return name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal")
    }

    /** Collapse Android's common user-0 aliases before schema probing the same physical database twice. */
    private fun canonicalizeExternalPath(path: String): String = when {
        path.startsWith("/data/data/") ->
            path.replaceFirst("/data/data/", "/data/user/0/")
        path.startsWith("/sdcard/Android/data/") ->
            path.replaceFirst("/sdcard/Android/data/", "/storage/emulated/0/Android/data/")
        path.startsWith("/data/media/0/Android/data/") ->
            path.replaceFirst("/data/media/0/Android/data/", "/storage/emulated/0/Android/data/")
        else -> path
    }

    private fun kindForSource(packageName: String, path: String): ExternalHistoryKind? {
        val name = File(path).name.lowercase()
        if (packageName in knownDshPackages && path.endsWith("/.dsh/sessions")) {
            return ExternalHistoryKind.DSH_GO
        }
        if (packageName in knownMelonCodePackages && name in setOf("eta.db", "melon_code.db")) {
            return ExternalHistoryKind.MELON_CODE
        }
        // eta.db 不是足够的来源标识：其他应用也可能使用这个文件名，交给 schema 探测，
        // 只有原版 Eta 包名才直接走 Eta Room 读取器。
        if (name == "eta.db" && packageName != "io.github.mangi.eta") return null
        return kindForDatabase(path)
    }

    private fun kindForDatabase(path: String): ExternalHistoryKind? {
        val name = File(path).name.lowercase()
        return when {
            name == "eta.db" || name == "milkcode.db" -> ExternalHistoryKind.ETA
            name == "aicode_agent_db" || name == "aicode_agent_db.db" -> ExternalHistoryKind.AICODE
            name == "aicode.db" -> ExternalHistoryKind.AICODE
            name == "aiverse_agent_db" || name == "aiverse_agent_db.db" -> ExternalHistoryKind.AIVERSE
            name == "aiverse.db" -> ExternalHistoryKind.AIVERSE
            name == "rikka_hub" || name == "rikka_hub.db" -> ExternalHistoryKind.RIKKAHUB
            name == "rikkahub.db" -> ExternalHistoryKind.RIKKAHUB
            name == "tavern.sqlite3" -> ExternalHistoryKind.DSH_TAVERN
            else -> null
        }
    }

    /** 目标应用可能自定义数据库名；只对疑似对话库做 schema 探测，避免遍历所有应用数据库。 */
    private fun isLikelyHistoryDatabase(path: String): Boolean {
        val name = File(path).name.lowercase()
        val packageName = ExternalDataPaths.packageName(path)?.lowercase().orEmpty()
        if (packageName in knownAgentPackages) return true
        return listOf(
            "chat",
            "conversation",
            "session",
            "agent",
            "message",
            "rikka",
            "aicode",
            "aiverse",
            "dsh",
            "tavern",
            "assistant",
            "llm",
        )
            .any { it in name || it in packageName }
    }

    /** 复制到私有目录后读取 sqlite_master，按表结构判断来源，兼容自定义库名。 */
    private fun detectKindBySchema(context: Context, path: String): ExternalHistoryKind? {
        val probe = File(context.cacheDir, "history-probe-${path.hashCode().toUInt()}.db")
        deleteDatabaseFiles(probe)
        if (!OriginalEtaDataSync.copyRootFile(path, probe, useInitMountNamespace = true)) return null
        OriginalEtaDataSync.copyRootFile(
            "$path-wal",
            File(probe.path + "-wal"),
            useInitMountNamespace = true,
        )
        OriginalEtaDataSync.copyRootFile(
            "$path-shm",
            File(probe.path + "-shm"),
            useInitMountNamespace = true,
        )
        return try {
            SQLiteDatabase.openDatabase(probe.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { database ->
                val tables = database.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type = 'table'",
                    null,
                ).use { cursor ->
                    buildSet {
                        while (cursor.moveToNext()) add(cursor.getString(0).orEmpty())
                    }
                }
                when {
                    "ConversationEntity" in tables && "message_node" in tables -> ExternalHistoryKind.RIKKAHUB
                    "chat_sessions" in tables && "agent_messages" in tables ->
                        kindForAgentDatabase(ExternalDataPaths.packageName(path))
                    "chats" in tables && "nodes" in tables -> ExternalHistoryKind.DSH_TAVERN
                    "conversations" in tables && "conversation_messages" in tables ->
                        if (ExternalDataPaths.packageName(path) in knownMelonCodePackages) {
                            ExternalHistoryKind.MELON_CODE
                        } else {
                            ExternalHistoryKind.ETA
                        }
                    "conversations" in tables && "messages" in tables -> ExternalHistoryKind.ETA
                    else -> null
                }
            }
        } catch (failure: Exception) {
            AndroidAgentLogger.warn("External history schema probe failed: ${failure.message}")
            null
        } finally {
            deleteDatabaseFiles(probe)
        }
    }

    private fun labelFor(context: Context, packageName: String, kind: ExternalHistoryKind): String {
        val label = runCatching {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrNull()?.takeIf(String::isNotBlank)
        return label ?: when {
            packageName == "com.acaicode.app" -> "Melon Code"
            packageName in knownAiCodePackages -> "AiCode"
            packageName in knownAiVersePackages -> "AiVerse"
            else -> when (kind) {
                ExternalHistoryKind.ETA -> "Eta"
                ExternalHistoryKind.MELON_CODE -> "Melon Code"
                ExternalHistoryKind.AICODE -> "AiCode"
                ExternalHistoryKind.AIVERSE -> "AiVerse"
                ExternalHistoryKind.RIKKAHUB -> "Rikkahub"
                ExternalHistoryKind.DSH_GO -> "DSH Go"
                ExternalHistoryKind.DSH_TAVERN -> "DSH Go"
            }
        }
    }

    private fun kindForAgentDatabase(packageName: String?): ExternalHistoryKind =
        if (packageName != null && packageName in knownAiVersePackages) {
            ExternalHistoryKind.AIVERSE
        } else {
            ExternalHistoryKind.AICODE
        }

    private fun deleteDatabaseFiles(databaseFile: File) {
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            File(databaseFile.path + suffix).delete()
        }
    }
}
