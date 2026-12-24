package io.github.mangi.eta.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.room.withTransaction
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.device.RootShell
import io.github.mangi.eta.agent.device.initMountNamespaceLauncher
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.db.EtaDatabase
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class OriginalEtaSyncResult(
    val providerCount: Int,
    val modelCount: Int,
    val conversationCount: Int = 0,
    val messageCount: Int = 0,
)

internal object OriginalEtaDataSync {
    private const val SOURCE_PACKAGE = "io.github.mangi.eta"
    private const val SOURCE_DATABASE = "/data/data/$SOURCE_PACKAGE/databases/eta.db"
    private const val SYNC_PREFERENCES = "eta2_original_sync"
    private const val KEY_AUTO_ATTEMPTED = "auto_attempted"
    private const val IMPORT_DATABASE_NAME = "eta2-original-import.db"

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(SYNC_PREFERENCES, Context.MODE_PRIVATE)

    fun hasAutoAttempted(context: Context): Boolean =
        preferences(context).getBoolean(KEY_AUTO_ATTEMPTED, false)

    fun markAutoAttempted(context: Context) {
        preferences(context).edit().putBoolean(KEY_AUTO_ATTEMPTED, true).apply()
    }

    /**
     * 首次启动时在 Root 可用时自动同步一次原版 Eta 的服务商配置；没有 Root 或同步失败时
     * 继续使用 Eta2 自己的配置，不影响正常使用。
     */
    suspend fun syncIfNeeded(context: Context): OriginalEtaSyncResult? {
        val appContext = context.applicationContext
        if (hasAutoAttempted(appContext)) return null
        var waitedMs = 0
        while (!RootAccess.isGranted && waitedMs < 5_000) {
            delay(250)
            waitedMs += 250
        }
        markAutoAttempted(appContext)
        if (!RootAccess.isGranted) return null
        return runCatching { sync(appContext) }
            .onFailure { AndroidAgentLogger.warn("Eta2 original data sync failed: ${it.message}") }
            .getOrNull()
    }

    suspend fun sync(context: Context): OriginalEtaSyncResult = withContext(Dispatchers.IO) {
        if (!RootAccess.isGranted) {
            error("Root access is not granted")
        }
        val appContext = context.applicationContext
        val databaseFile = appContext.getDatabasePath(IMPORT_DATABASE_NAME)
        databaseFile.parentFile?.mkdirs()
        deleteDatabaseFiles(databaseFile)
        if (!copyRootFile(SOURCE_DATABASE, databaseFile)) {
            error("Original Eta database is unavailable")
        }
        copyRootFile("$SOURCE_DATABASE-wal", File(databaseFile.path + "-wal"))
        copyRootFile("$SOURCE_DATABASE-shm", File(databaseFile.path + "-shm"))
        val importDatabase = EtaDatabase.openNamedDatabase(appContext, IMPORT_DATABASE_NAME)
        try {
            val providers = importDatabase.providerDao().providers()
            val importConversationDao = importDatabase.conversationDao()
            val conversations = importConversationDao.conversationEntities()
            val messages = importConversationDao.messages()
            val checkpoints = importConversationDao.contextCheckpoints()
            val projects = importDatabase.projectDao().projects()
            val database = EtaDatabase.get(appContext)
            val conversationDao = database.conversationDao()
            database.withTransaction {
                providers.forEach { entry ->
                    database.providerDao().replaceProvider(entry.provider, entry.models)
                }
                if (projects.isNotEmpty()) database.projectDao().insertAll(projects)
                if (conversations.isNotEmpty()) conversationDao.insertConversations(conversations)
                if (messages.isNotEmpty()) conversationDao.insertMessages(messages)
                if (checkpoints.isNotEmpty()) conversationDao.insertContextCheckpoints(checkpoints)
            }
            val settings = SettingsDataStore.settings()
            if (settings.selectedProviderId == null) {
                val selected = providers.firstOrNull { entry ->
                    entry.provider.isEnabled && entry.models.any { it.isEnabled }
                } ?: providers.firstOrNull()
                if (selected != null) {
                    SettingsDataStore.setSelection(
                        selected.provider.id,
                        selected.models.firstOrNull { it.isEnabled }?.id,
                    )
                }
            }
            OriginalEtaSyncResult(
                providerCount = providers.size,
                modelCount = providers.sumOf { it.models.size },
                conversationCount = conversations.size,
                messageCount = messages.size,
            )
        } finally {
            runCatching { importDatabase.close() }
            deleteDatabaseFiles(databaseFile)
        }
    }

    private fun deleteDatabaseFiles(databaseFile: File) {
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            File(databaseFile.path + suffix).delete()
        }
    }

    internal fun copyRootFile(
        source: String,
        target: File,
        useInitMountNamespace: Boolean = false,
        maxBytes: Long? = null,
    ): Boolean {
        require(maxBytes == null || maxBytes in 1 until Long.MAX_VALUE) {
            "maxBytes must be a positive value smaller than Long.MAX_VALUE"
        }
        target.parentFile?.mkdirs()
        val quotedSource = "'${source.replace("'", "'\\''")}'"
        val command = if (maxBytes == null) {
            "cat $quotedSource"
        } else {
            // Read one byte beyond the cap so the caller can distinguish a complete copy from truncation.
            "head -c ${maxBytes + 1} $quotedSource"
        }
        val launchCommand = if (useInitMountNamespace) {
            initMountNamespaceLauncher(command)
        } else {
            command
        }
        val process = RootShell.start(launchCommand) ?: return false
        val stderr = StringBuilder()
        val errorReader = thread(isDaemon = true, name = "eta2-root-copy-stderr") {
            runCatching {
                process.errorStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (stderr.length < 4096) stderr.append(line).append('\n')
                    }
                }
            }
        }
        try {
            target.outputStream().use { output ->
                process.inputStream.use { input -> input.copyTo(output) }
            }
            val exited = process.waitFor(20, TimeUnit.SECONDS)
            errorReader.join(1_000)
            val success = exited &&
                process.exitValue() == 0 &&
                target.length() > 0L &&
                (maxBytes == null || target.length() <= maxBytes)
            if (!success) {
                target.delete()
                if (stderr.isNotBlank()) {
                    AndroidAgentLogger.warn("Eta2 root copy failed: ${stderr.toString().trim()}")
                }
            }
            return success
        } catch (failure: Exception) {
            target.delete()
            AndroidAgentLogger.warn("Eta2 root copy error: ${failure.message}")
            return false
        } finally {
            runCatching { process.destroy() }
        }
    }
}
