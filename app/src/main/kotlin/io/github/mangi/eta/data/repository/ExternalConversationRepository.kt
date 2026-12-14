package io.github.mangi.eta.data.repository

import android.content.Context
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.db.EtaDatabase
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ExternalHistorySource(
    val id: String,
    val label: String,
    val packageName: String,
    val databasePath: String,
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

/** 读取设备上其他 Eta 系应用的历史对话，只读访问，不写入对方数据库。 */
internal object ExternalConversationRepository {
    private const val MAX_SOURCES = 32
    private const val MAX_CONVERSATIONS = 500
    private const val MAX_MESSAGES = 500

    suspend fun sources(context: Context): List<ExternalHistorySource> = withContext(Dispatchers.IO) {
        if (!RootAccess.isGranted) return@withContext emptyList()
        val result = runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                executor.execute(
                    command = "ls -1 /data/data/*/databases/eta.db 2>/dev/null || true",
                    timeoutMillis = 10_000L,
                    maxOutputBytes = 64 * 1024,
                )
            }
        }.getOrNull()
        val paths = result?.stdout?.takeIf { result.ok }
            ?.lineSequence()
            ?.map(String::trim)
            ?.filter { it.startsWith("/data/data/") && it.endsWith("/databases/eta.db") }
            ?.toList()
            .orEmpty()
        val ownPackage = context.packageName
        paths.mapNotNull { path ->
            val packageName = path.removePrefix("/data/data/").substringBefore('/')
            if (packageName.isBlank() || packageName == ownPackage) return@mapNotNull null
            ExternalHistorySource(
                id = packageName,
                label = labelFor(packageName),
                packageName = packageName,
                databasePath = path,
            )
        }.distinctBy { it.packageName }.take(MAX_SOURCES)
    }

    suspend fun conversations(
        context: Context,
        source: ExternalHistorySource,
    ): List<ExternalConversationRow> = withContext(Dispatchers.IO) {
        withDatabase(context, source) { database ->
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
    }

    suspend fun messages(
        context: Context,
        source: ExternalHistorySource,
        conversationId: String,
    ): List<ExternalMessageRow> = withContext(Dispatchers.IO) {
        withDatabase(context, source) { database ->
            database.conversationDao().messagesPage(conversationId, MAX_MESSAGES, 0).map { row ->
                ExternalMessageRow(
                    id = row.id,
                    role = row.type,
                    content = row.content,
                    toolName = row.toolName,
                )
            }
        }.orEmpty()
    }

    private suspend fun <T> withDatabase(
        context: Context,
        source: ExternalHistorySource,
        block: suspend (EtaDatabase) -> T,
    ): T? {
        val appContext = context.applicationContext
        val name = "external-history-${source.packageName.replace(Regex("[^A-Za-z0-9._-]"), "_")}.db"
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

    private fun deleteDatabaseFiles(databaseFile: File) {
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            File(databaseFile.path + suffix).delete()
        }
    }

    private fun labelFor(packageName: String): String = when {
        packageName == "io.github.mangi.eta" -> "Eta"
        packageName.contains("molen", ignoreCase = true) -> "Molen Code"
        else -> packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
            .ifBlank { packageName }
    }
}
