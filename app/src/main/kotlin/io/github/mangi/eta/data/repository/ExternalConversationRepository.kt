package io.github.mangi.eta.data.repository

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.ExternalDataPaths
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.db.EtaDatabase
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class ExternalHistoryKind { ETA, AICODE, AIVERSE, RIKKAHUB }

internal data class ExternalHistorySource(
    val id: String,
    val label: String,
    val packageName: String,
    val databasePath: String,
    val kind: ExternalHistoryKind = ExternalHistoryKind.ETA,
)

internal data class ExternalConversationRow(
    val id: String,
    val title: String,
    val preview: String,
    val updatedAt: Long,
    val projectId: String? = null,
)

internal data class ExternalMessageRow(
    val id: String,
    val role: String,
    val content: String,
    val toolName: String? = null,
)

/**
 * 只读读取设备上其他 AI 应用的历史对话。
 *
 * 支持：
 * - Eta / Eta2 系：`databases/eta.db`
 * - AiCode / AiVerse：`databases/aicode_agent_db`、`databases/aiverse_agent_db`
 * - Rikkahub：`databases/rikka_hub`
 *
 * 读取前会把数据库连同 WAL/SHM 复制到本应用私有目录，避免直接打开其他应用的数据库。
 */
internal object ExternalConversationRepository {
    private const val MAX_SOURCES = 32
    private const val MAX_CONVERSATIONS = 500
    private const val MAX_MESSAGES = 500

    suspend fun sources(context: Context): List<ExternalHistorySource> = withContext(Dispatchers.IO) {
        RootAccess.awaitOrRetryIfPreviouslyGranted(context)
        if (!RootAccess.isGranted) return@withContext emptyList()
        var result = runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                executor.execute(
                    command = buildDatabaseScanCommand(),
                    timeoutMillis = 10_000L,
                    maxOutputBytes = 256 * 1024,
                )
            }
        }.getOrNull()
        if (result?.ok == true && result.stdout.isBlank()) {
            result = runCatching {
                BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                    executor.execute(
                        command = "find /data/data/*/databases /data/user/*/*/databases " +
                            "/data/user_de/*/*/databases -maxdepth 1 -type f 2>/dev/null || true",
                        timeoutMillis = 10_000L,
                        maxOutputBytes = 256 * 1024,
                    )
                }
            }.getOrNull() ?: result
        }
        val paths = result?.stdout?.takeIf { result.ok || it.isNotBlank() }
            ?.lineSequence()
            ?.map(String::trim)
            ?.filter { ExternalDataPaths.isExternalDataPath(it) }
            ?.toList()
            .orEmpty()
        val ownPackage = context.packageName
        paths.mapNotNull { path ->
            val packageName = ExternalDataPaths.packageName(path) ?: return@mapNotNull null
            if (packageName == ownPackage) return@mapNotNull null
            val kind: ExternalHistoryKind? = kindForDatabase(path)
                ?: if (isLikelyHistoryDatabase(path)) detectKindBySchema(context, path) else null
            if (kind == null) return@mapNotNull null
            ExternalHistorySource(
                id = "$packageName:${kind.name}",
                label = labelFor(context, packageName, kind),
                packageName = packageName,
                databasePath = path,
                kind = kind,
            )
        }.distinctBy { it.databasePath }.take(MAX_SOURCES)
    }

    suspend fun conversations(
        context: Context,
        source: ExternalHistorySource,
    ): List<ExternalConversationRow> = withContext(Dispatchers.IO) {
        when (source.kind) {
            ExternalHistoryKind.ETA -> withEtaDatabase(context, source) { database ->
                database.conversationDao().conversationIndex().mapNotNull { row ->
                    if (row.id.isBlank()) return@mapNotNull null
                    ExternalConversationRow(
                        id = row.id,
                        title = row.title,
                        preview = row.messagePreview.orEmpty(),
                        updatedAt = row.updatedAt,
                        projectId = row.projectId,
                    )
                }
            }.orEmpty().take(MAX_CONVERSATIONS)

            ExternalHistoryKind.AICODE, ExternalHistoryKind.AIVERSE ->
                withSqliteDatabase(context, source) { database ->
                    readAgentSessions(database)
                }.orEmpty().take(MAX_CONVERSATIONS)

            ExternalHistoryKind.RIKKAHUB ->
                withSqliteDatabase(context, source) { database ->
                    readRikkahubConversations(database)
                }.orEmpty().take(MAX_CONVERSATIONS)
        }
    }

    suspend fun messages(
        context: Context,
        source: ExternalHistorySource,
        conversationId: String,
    ): List<ExternalMessageRow> = withContext(Dispatchers.IO) {
        when (source.kind) {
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

            ExternalHistoryKind.RIKKAHUB ->
                withSqliteDatabase(context, source) { database ->
                    readRikkahubMessages(database, conversationId)
                }.orEmpty()
        }
    }

    private suspend fun <T> withEtaDatabase(
        context: Context,
        source: ExternalHistorySource,
        block: suspend (EtaDatabase) -> T,
    ): T? {
        val appContext = context.applicationContext
        val name = "external-history-${source.id.replace(Regex("[^A-Za-z0-9._-]"), "_")}.db"
        val databaseFile = appContext.getDatabasePath(name)
        databaseFile.parentFile?.mkdirs()
        deleteDatabaseFiles(databaseFile)
        if (!OriginalEtaDataSync.copyRootFile(source.databasePath, databaseFile)) return null
        OriginalEtaDataSync.copyRootFile("${source.databasePath}-wal", File(databaseFile.path + "-wal"))
        OriginalEtaDataSync.copyRootFile("${source.databasePath}-shm", File(databaseFile.path + "-shm"))
        return try {
            val database = EtaDatabase.openNamedDatabase(appContext, name)
            try {
                block(database)
            } finally {
                runCatching { database.close() }
            }
        } catch (failure: Exception) {
            AndroidAgentLogger.warn("External history read failed: ${failure.message}")
            null
        } finally {
            deleteDatabaseFiles(databaseFile)
        }
    }

    private fun <T> withSqliteDatabase(
        context: Context,
        source: ExternalHistorySource,
        block: (SQLiteDatabase) -> T,
    ): T? {
        val appContext = context.applicationContext
        val name = "external-history-${source.id.replace(Regex("[^A-Za-z0-9._-]"), "_")}.db"
        val databaseFile = appContext.getDatabasePath(name)
        databaseFile.parentFile?.mkdirs()
        deleteDatabaseFiles(databaseFile)
        if (!OriginalEtaDataSync.copyRootFile(source.databasePath, databaseFile)) return null
        OriginalEtaDataSync.copyRootFile("${source.databasePath}-wal", File(databaseFile.path + "-wal"))
        OriginalEtaDataSync.copyRootFile("${source.databasePath}-shm", File(databaseFile.path + "-shm"))
        return try {
            val database = SQLiteDatabase.openDatabase(
                databaseFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY,
            )
            try {
                block(database)
            } finally {
                runCatching { database.close() }
            }
        } catch (failure: Exception) {
            AndroidAgentLogger.warn("External history read failed (${source.kind}): ${failure.message}")
            null
        } finally {
            deleteDatabaseFiles(databaseFile)
        }
    }

    private fun readAgentSessions(database: SQLiteDatabase): List<ExternalConversationRow> {
        val columns = tableColumns(database, "chat_sessions")
        if (columns.isEmpty()) return emptyList()
        val parentFilter = if ("parentId" in columns) " WHERE parentId IS NULL" else ""
        val query = "SELECT id, title, updatedAt FROM chat_sessions$parentFilter " +
            "ORDER BY updatedAt DESC LIMIT $MAX_CONVERSATIONS"
        return database.rawQuery(query, null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0).orEmpty()
                    if (id.isBlank()) continue
                    val title = cursor.getString(1).orEmpty()
                    val updatedAt = cursor.getLong(2)
                    val preview = lastAgentMessagePreview(database, id)
                    add(
                        ExternalConversationRow(
                            id = id,
                            title = title,
                            preview = preview,
                            updatedAt = updatedAt,
                        ),
                    )
                }
            }
        }
    }

    private fun lastAgentMessagePreview(database: SQLiteDatabase, conversationId: String): String =
        runCatching {
            database.rawQuery(
                "SELECT content FROM agent_messages WHERE sessionId = ? " +
                    "AND role IN ('USER', 'ASSISTANT') AND content <> '' " +
                    "ORDER BY timestamp DESC LIMIT 1",
                arrayOf(conversationId),
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }
        }.getOrDefault("")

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

    private fun readRikkahubConversations(database: SQLiteDatabase): List<ExternalConversationRow> {
        if (!tableExists(database, "ConversationEntity")) return emptyList()
        return database.rawQuery(
            "SELECT id, title, preview, update_at FROM ConversationEntity " +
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
                            preview = cursor.getString(2).orEmpty(),
                            updatedAt = cursor.getLong(3),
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
                    ),
                )
            }
        }
    }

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
        val globs = ExternalDataPaths.rootsFor(null).flatMap { root ->
            names.map { name -> "$root/databases/$name" }
        }.joinToString(" ")
        // 末尾 true：glob 循环最后一个候选不存在时仍保持退出码 0。
        return "for f in $globs; do [ -f \"\$f\" ] && echo \"\$f\"; done; true"
    }

    private fun kindForDatabase(path: String): ExternalHistoryKind? {
        val name = File(path).name
        return when {
            name == "eta.db" || name == "milkcode.db" -> ExternalHistoryKind.ETA
            name == "aicode_agent_db" || name == "aicode_agent_db.db" -> ExternalHistoryKind.AICODE
            name == "aicode.db" -> ExternalHistoryKind.AICODE
            name == "aiverse_agent_db" || name == "aiverse_agent_db.db" -> ExternalHistoryKind.AIVERSE
            name == "aiverse.db" -> ExternalHistoryKind.AIVERSE
            name == "rikka_hub" || name == "rikka_hub.db" -> ExternalHistoryKind.RIKKAHUB
            name == "rikkahub.db" -> ExternalHistoryKind.RIKKAHUB
            else -> null
        }
    }

    /** 目标应用可能自定义数据库名；只对疑似对话库做 schema 探测，避免遍历所有应用数据库。 */
    private fun isLikelyHistoryDatabase(path: String): Boolean {
        val name = File(path).name.lowercase()
        val packageName = ExternalDataPaths.packageName(path)?.lowercase().orEmpty()
        return listOf("chat", "conversation", "session", "agent", "message", "rikka", "aicode", "aiverse", "dsh")
            .any { it in name || it in packageName }
    }

    /** 复制到私有目录后读取 sqlite_master，按表结构判断来源，兼容自定义库名。 */
    private fun detectKindBySchema(context: Context, path: String): ExternalHistoryKind? {
        val probe = File(context.cacheDir, "history-probe-${path.hashCode().toUInt()}.db")
        deleteDatabaseFiles(probe)
        if (!OriginalEtaDataSync.copyRootFile(path, probe)) return null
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
                    "chat_sessions" in tables && "agent_messages" in tables -> ExternalHistoryKind.AICODE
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
        return label ?: when (kind) {
            ExternalHistoryKind.ETA -> "Eta"
            ExternalHistoryKind.AICODE -> "AiCode"
            ExternalHistoryKind.AIVERSE -> "AiVerse"
            ExternalHistoryKind.RIKKAHUB -> "Rikkahub"
        }
    }

    private fun deleteDatabaseFiles(databaseFile: File) {
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            File(databaseFile.path + suffix).delete()
        }
    }
}
