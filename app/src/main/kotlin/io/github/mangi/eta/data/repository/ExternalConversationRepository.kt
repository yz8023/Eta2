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

internal enum class ExternalHistoryKind { ETA, MELON_CODE, AICODE, AIVERSE, RIKKAHUB }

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
 * - Melon Code（AiCode fork，`com.acaicode.app`）：Eta 系 `eta.db`，只读 SQLite 兼容读取
 * - Rikkahub：`databases/rikka_hub`
 *
 * Root 扫描与数据库/WAL/SHM 快照均使用 PID 1 的挂载命名空间，避免 Eta App 命名空间看不到其他应用数据；
 * 快照复制到本应用私有目录后只读打开，避免直接操作其他应用的数据库。
 */
internal object ExternalConversationRepository {
    private const val MAX_SOURCES = 32
    private const val MAX_CONVERSATIONS = 500
    private const val MAX_MESSAGES = 500
    private const val MAX_TEXT_CHUNKS = 2_000
    private const val MAX_EXTERNAL_MESSAGE_CHARS = 500_000
    private const val PREVIEW_CHARS = 256
    private const val MELON_CHUNK_REFERENCE_PREFIX = "@eta:chunks:v1:"
    private val knownMelonCodePackages = setOf("com.acaicode.app")
    private val knownAicodePackages = setOf(
        "com.acaicode.app",
        "com.aicode.app",
        "com.aicode.beta",
    )

    suspend fun sources(context: Context): List<ExternalHistorySource> = withContext(Dispatchers.IO) {
        RootAccess.awaitOrRetryIfPreviouslyGranted(context)
        if (!RootAccess.isGranted) return@withContext emptyList()
        var result = runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                executor.execute(
                    command = buildDatabaseScanCommand(),
                    timeoutMillis = 10_000L,
                    maxOutputBytes = 256 * 1024,
                    useInitMountNamespace = true,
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
                        useInitMountNamespace = true,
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
            val kind: ExternalHistoryKind? = kindForSource(packageName, path)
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

            ExternalHistoryKind.MELON_CODE ->
                withSqliteDatabase(context, source) { database ->
                    readMelonCodeConversations(database)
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

            ExternalHistoryKind.MELON_CODE ->
                withSqliteDatabase(context, source) { database ->
                    readMelonCodeMessages(database, conversationId)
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
        if (!OriginalEtaDataSync.copyRootFile(source.databasePath, databaseFile, useInitMountNamespace = true)) {
            return null
        }
        OriginalEtaDataSync.copyRootFile(
            "${source.databasePath}-wal",
            File(databaseFile.path + "-wal"),
            useInitMountNamespace = true,
        )
        OriginalEtaDataSync.copyRootFile(
            "${source.databasePath}-shm",
            File(databaseFile.path + "-shm"),
            useInitMountNamespace = true,
        )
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
        if (!OriginalEtaDataSync.copyRootFile(source.databasePath, databaseFile, useInitMountNamespace = true)) {
            return null
        }
        OriginalEtaDataSync.copyRootFile(
            "${source.databasePath}-wal",
            File(databaseFile.path + "-wal"),
            useInitMountNamespace = true,
        )
        OriginalEtaDataSync.copyRootFile(
            "${source.databasePath}-shm",
            File(databaseFile.path + "-shm"),
            useInitMountNamespace = true,
        )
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
        val updatedExpression = updatedColumn ?: "0"
        val updatedOrder = updatedColumn ?: "rowid"
        val projectExpression = if ("project_id" in columns) "project_id" else "NULL"
        return database.rawQuery(
            "SELECT id, title, $updatedExpression, $projectExpression FROM conversations " +
                "ORDER BY $updatedOrder DESC LIMIT $MAX_CONVERSATIONS",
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
                            preview = lastMelonMessagePreview(database, id),
                            updatedAt = cursor.getLong(2),
                            projectId = cursor.getString(3),
                        ),
                    )
                }
            }
        }
    }

    private fun lastMelonMessagePreview(database: SQLiteDatabase, conversationId: String): String =
        runCatching {
            database.rawQuery(
                "SELECT id, content FROM conversation_messages WHERE conversation_id = ? " +
                    "AND type IN ('user', 'assistant') AND content <> '' " +
                    "ORDER BY sort_index DESC LIMIT 1",
                arrayOf(conversationId),
            ).use { cursor ->
                if (!cursor.moveToFirst()) return@use ""
                restoreMelonChunkedText(
                    database,
                    cursor.getString(0).orEmpty(),
                    cursor.getString(1).orEmpty(),
                ).take(PREVIEW_CHARS)
            }
        }.getOrDefault("")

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
        val namedDatabases = ExternalDataPaths.rootsFor(null).flatMap { root ->
            names.map { name -> "$root/databases/$name" }
        }
        // Melon Code / AiCode builds may rename the Room database while keeping the same schema.
        // Probe all DB files only under these known app packages; don't traverse every app database.
        val aicodeDatabases = knownAicodePackages.flatMap { packageName ->
            listOf(
                "/data/data/$packageName/databases/*",
                "/data/user/*/$packageName/databases/*",
                "/data/user_de/*/$packageName/databases/*",
            )
        }
        val globs = (namedDatabases + aicodeDatabases).joinToString(" ")
        // 末尾 true：glob 循环最后一个候选不存在时仍保持退出码 0。
        return "for f in $globs; do [ -f \"\$f\" ] && echo \"\$f\"; done; true"
    }

    private fun kindForSource(packageName: String, path: String): ExternalHistoryKind? {
        if (packageName in knownMelonCodePackages && File(path).name in setOf("eta.db", "melon_code.db")) {
            return ExternalHistoryKind.MELON_CODE
        }
        return kindForDatabase(path)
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
        if (packageName in knownAicodePackages) return true
        return listOf("chat", "conversation", "session", "agent", "message", "rikka", "aicode", "aiverse", "dsh")
            .any { it in name || it in packageName }
    }

    /** 复制到私有目录后读取 sqlite_master，按表结构判断来源，兼容自定义库名。 */
    private fun detectKindBySchema(context: Context, path: String): ExternalHistoryKind? {
        val probe = File(context.cacheDir, "history-probe-${path.hashCode().toUInt()}.db")
        deleteDatabaseFiles(probe)
        if (!OriginalEtaDataSync.copyRootFile(path, probe, useInitMountNamespace = true)) return null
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
            packageName in knownAicodePackages -> "AiCode"
            else -> when (kind) {
                ExternalHistoryKind.ETA -> "Eta"
                ExternalHistoryKind.MELON_CODE -> "Melon Code"
                ExternalHistoryKind.AICODE -> "AiCode"
                ExternalHistoryKind.AIVERSE -> "AiVerse"
                ExternalHistoryKind.RIKKAHUB -> "Rikkahub"
            }
        }
    }

    private fun deleteDatabaseFiles(databaseFile: File) {
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            File(databaseFile.path + suffix).delete()
        }
    }
}
