package io.github.mangi.eta.agent.skill

import android.content.Context
import android.content.res.AssetManager
import android.util.AtomicFile
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.SkillRegistryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val BUILTIN_SKILL_MANIFEST_ASSET = "builtin_skills/manifest.json"
internal const val BUILTIN_SKILL_SOURCE = "builtin"
internal const val USER_SKILL_SOURCE = "user"
private const val BUILTIN_SOURCE = BUILTIN_SKILL_SOURCE
private const val USER_SOURCE = USER_SKILL_SOURCE
private const val INSTALL_STATE_INSTALLED = "installed"
private const val INSTALL_STATE_REMOVED_BUILTIN = "removed_builtin"

internal fun isSafeBuiltinSkillInstallation(targetDir: File): Boolean {
    val skillFile = File(targetDir, "SKILL.md")
    return !Files.isSymbolicLink(targetDir.toPath()) &&
        !Files.isSymbolicLink(skillFile.toPath()) &&
        skillFile.isFile
}

/** 内置技能 manifest 条目。 */
private data class BuiltinSkillAsset(
    val id: String = "",
    val name: String = "",
    val displayName: String = "",
    val description: String = "",
    val assetPath: String = "",
    val hasScripts: Boolean = false,
    val hasReferences: Boolean = false,
    val hasAssets: Boolean = false,
    val hasEvals: Boolean = false,
)

/** 注册表中的技能状态记录。 */
private data class SkillRegistryEntry(
    val enabled: Boolean = true,
    val source: String = USER_SOURCE,
    val installState: String = INSTALL_STATE_INSTALLED,
)

// =====================================================================================
// SkillRegistryStore — 持久化技能安装元数据；技能正文仍保留在文件树中。
// =====================================================================================

private class SkillRegistryStore(
    context: Context,
) {
    private val appContext = context.applicationContext

    fun read(): LinkedHashMap<String, SkillRegistryEntry> {
        return runCatching { readStrict() }.getOrElse { linkedMapOf() }
    }

    fun readStrict(): LinkedHashMap<String, SkillRegistryEntry> = runBlocking(Dispatchers.IO) {
        EtaDatabase.get(appContext)
            .skillDao()
            .registryEntries()
            .associateTo(linkedMapOf()) { entity ->
                entity.skillId to SkillRegistryEntry(
                    enabled = entity.enabled,
                    source = entity.source.ifBlank { USER_SOURCE },
                    installState = entity.installState.ifBlank { INSTALL_STATE_INSTALLED },
                )
            }
    }

    fun write(entries: Map<String, SkillRegistryEntry>) {
        runBlocking(Dispatchers.IO) {
            EtaDatabase.get(appContext)
                .skillDao()
                .replaceRegistry(
                    entries.toSortedMap().map { (skillId, value) ->
                        SkillRegistryEntity(
                            skillId = skillId,
                            enabled = value.enabled,
                            source = value.source,
                            installState = value.installState,
                        )
                    }
                )
        }
    }

    fun set(skillId: String, entry: SkillRegistryEntry) {
        runBlocking(Dispatchers.IO) {
            EtaDatabase.get(appContext)
                .skillDao()
                .upsertRegistryEntry(
                    SkillRegistryEntity(
                        skillId = skillId,
                        enabled = entry.enabled,
                        source = entry.source,
                        installState = entry.installState,
                    )
                )
        }
    }

    fun remove(skillId: String) {
        runBlocking(Dispatchers.IO) {
            EtaDatabase.get(appContext)
                .skillDao()
                .deleteRegistryEntry(skillId)
        }
    }
}

// =====================================================================================
// BuiltinSkillAssetStore — 从 assets 读取并安装内置技能
// =====================================================================================

private class BuiltinSkillAssetStore(
    private val context: Context,
    private val skillsRoot: File,
) {
    private val builtins: List<BuiltinSkillAsset> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        runCatching {
            context.assets.open(BUILTIN_SKILL_MANIFEST_ASSET).bufferedReader().use { reader ->
                val json = JSONObject(reader.readText())
                val arr = json.optJSONArray("skills") ?: return@runCatching emptyList()
                (0 until arr.length()).mapNotNull { i ->
                    val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                    BuiltinSkillAsset(
                        id = obj.optString("id"),
                        name = obj.optString("name"),
                        displayName = obj.optString("displayName"),
                        description = obj.optString("description"),
                        assetPath = obj.optString("assetPath"),
                        hasScripts = obj.optBoolean("hasScripts"),
                        hasReferences = obj.optBoolean("hasReferences"),
                        hasAssets = obj.optBoolean("hasAssets"),
                        hasEvals = obj.optBoolean("hasEvals"),
                    )
                }.filter { it.id.isNotBlank() && it.assetPath.isNotBlank() }
            }
        }.getOrElse { emptyList() }
    }

    fun listBuiltins(): List<BuiltinSkillAsset> = builtins

    fun findBuiltin(skillId: String): BuiltinSkillAsset? =
        listBuiltins().firstOrNull { it.id == skillId }

    fun seedMissingBuiltins(registryStore: SkillRegistryStore) {
        val registry = registryStore.read()
        val currentBuiltins = listBuiltins()
        val builtinIds = currentBuiltins.mapTo(mutableSetOf()) { it.id }
        var changed = false

        // 清理已从 manifest 下线的旧内置技能，不动用户自行安装的同名技能。
        val retiredIds = registry.entries
            .filter { (id, entry) -> entry.source == BUILTIN_SOURCE && id !in builtinIds }
            .map { it.key }
        retiredIds.forEach { retiredId ->
            val targetDir = File(skillsRoot, retiredId)
            if (Files.exists(targetDir.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                deleteSkillPathWithoutFollowingLinks(skillsRoot, targetDir)
            }
            registry.remove(retiredId)
            changed = true
        }

        currentBuiltins.forEach { builtin ->
            val entry = registry[builtin.id]
            if (entry?.installState == INSTALL_STATE_REMOVED_BUILTIN) return@forEach
            if (entry?.source == USER_SOURCE) return@forEach
            val targetDir = File(skillsRoot, builtin.id)
            val synced = runCatching {
                if (!isSafeBuiltinSkillInstallation(targetDir)) {
                    installBuiltinInternal(builtin)
                } else {
                    syncBuiltinSkillFileIfChanged(builtin, targetDir)
                }
            }.onFailure { error ->
                AndroidAgentLogger.warnThrottled("builtin_skill_sync:${builtin.id}") {
                    "Builtin skill sync skipped: id=${builtin.id}, type=${error.safeLogType()}"
                }
            }.isSuccess
            if (!synced) return@forEach
            if (entry?.source == BUILTIN_SOURCE && entry.installState == INSTALL_STATE_INSTALLED) {
                return@forEach
            }
            registry[builtin.id] = SkillRegistryEntry(
                enabled = true,
                source = BUILTIN_SOURCE,
                installState = INSTALL_STATE_INSTALLED,
            )
            changed = true
        }
        if (changed) registryStore.write(registry)
    }

    private fun syncBuiltinSkillFileIfChanged(builtin: BuiltinSkillAsset, targetDir: File) {
        val assetBytes = runCatching {
            context.assets.open("${builtin.assetPath}/SKILL.md").use { it.readBytes() }
        }.getOrNull() ?: return
        val localFile = File(targetDir, "SKILL.md")
        val localBytes = runCatching { localFile.readBytes() }.getOrNull()
        if (localBytes != null && localBytes.contentEquals(assetBytes)) return
        val rewritten = runCatching {
            if (localBytes == null) Files.deleteIfExists(localFile.toPath())
            localFile.writeBytes(assetBytes)
        }.isSuccess
        if (!rewritten) {
            Files.deleteIfExists(localFile.toPath())
            localFile.writeBytes(assetBytes)
        }
    }

    fun installBuiltin(skillId: String, registryStore: SkillRegistryStore) {
        val builtin = findBuiltin(skillId)
            ?: throw IllegalArgumentException("未找到内置 skill：$skillId")
        installBuiltinInternal(builtin)
        registryStore.set(
            skillId,
            SkillRegistryEntry(enabled = true, source = BUILTIN_SOURCE, installState = INSTALL_STATE_INSTALLED),
        )
    }

    private fun installBuiltinInternal(builtin: BuiltinSkillAsset) {
        val targetDir = File(skillsRoot, builtin.id)
        if (Files.exists(targetDir.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            if (!deleteSkillPathWithoutFollowingLinks(skillsRoot, targetDir)) {
                error("无法安全清理内置 Skill 目录：${builtin.id}")
            }
        }
        copyAssetRecursively(context.assets, builtin.assetPath, targetDir)
    }

    private fun copyAssetRecursively(assetManager: AssetManager, assetPath: String, target: File) {
        val children = assetManager.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            assetManager.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            return
        }
        if (!target.exists()) target.mkdirs()
        children.forEach { child ->
            copyAssetRecursively(assetManager, "$assetPath/$child", File(target, child))
        }
    }
}

// =====================================================================================
// SkillIndexService — 扫描、索引、管理技能
// =====================================================================================

class SkillIndexService(
    private val context: Context,
    private val skillsRoot: File,
) {
    private val indexLock = Any()
    private val registryStore = SkillRegistryStore(context.applicationContext)
    private val builtinStore = BuiltinSkillAssetStore(context.applicationContext, skillsRoot)

    @Volatile
    private var builtinsSeeded = false

    @Volatile
    private var cachedManagementEntries: List<SkillIndexEntry>? = null

    /**
     * 所有可读写索引的入口都先在同一把跨进程锁内完成待处理文件事务与 Room 快照恢复。
     * 仅能读取文件、不具备 registry 恢复能力的 Loader 会由锁实现保持 fail-closed。
     */
    internal fun <T> withMutationLock(block: () -> T): T = SkillMutationLock.withLock(
        skillsRoot = skillsRoot,
        recoveryHandler = ::restoreRecoveredRegistry,
        block = block,
    )

    fun seedBuiltinSkillsIfNeeded() {
        withMutationLock {
            if (builtinsSeeded) return@withMutationLock
            synchronized(indexLock) {
                seedBuiltinSkillsLocked()
            }
        }
    }

    fun listSkillsForManagement(forceRefresh: Boolean = false): List<SkillIndexEntry> =
        withMutationLock {
            synchronized(indexLock) {
                if (forceRefresh) builtinsSeeded = false
                seedBuiltinSkillsLocked()
                if (forceRefresh) cachedManagementEntries = null
                cachedManagementEntries ?: buildManagementEntries().also {
                    cachedManagementEntries = it
                }
            }
        }

    fun listInstalledSkills(): List<SkillIndexEntry> =
        listSkillsForManagement().filter { it.installed && it.enabled && it.readable }

    fun findInstalledSkill(identifier: String): SkillIndexEntry? {
        val normalized = SkillParser.normalizeSkillLookup(identifier)
        if (normalized.isBlank()) return null
        val entries = listSkillsForManagement().filter { it.installed && it.enabled && it.readable }
        return entries.firstOrNull { SkillParser.normalizeSkillLookup(it.id) == normalized }
            ?: entries.firstOrNull { SkillParser.normalizeSkillLookup(it.name) == normalized }
            ?: entries.firstOrNull { SkillParser.normalizeSkillLookup(it.skillFilePath) == normalized }
            ?: entries.firstOrNull { SkillParser.normalizeSkillLookup(it.rootPath) == normalized }
    }

    fun readSkillMarkdown(skillId: String): String = withMutationLock {
        synchronized(indexLock) {
            val entry = listSkillsForManagement().firstOrNull {
                it.id == skillId && it.installed && it.readable
            } ?: throw IOException("找不到可读取的 Skill")
            val directory = managedSkillDirectory(entry) ?: throw IOException("Skill 路径不安全")
            val file = File(directory, "SKILL.md")
            if (Files.isSymbolicLink(file.toPath()) || !file.isFile) {
                throw IOException("SKILL.md 不存在或不可读取")
            }
            val bytes = readSkillFileBounded(file.toPath(), SkillParser.DEFAULT_MAX_SKILL_FILE_BYTES)
            val decoded = decodeSkillUtf8(bytes) ?: throw IOException("SKILL.md 不是有效 UTF-8")
            if (SkillParser.parseSkillFile(file) == null) throw IOException("SKILL.md 无法解析")
            decoded
        }
    }

    /**
     * 只更新托管 Skill 目录中的 SKILL.md。内置 Skill 保存后转为用户覆盖版本，
     * 避免下次应用资源同步时静默覆盖用户编辑。
     */
    fun updateSkillMarkdown(skillId: String, content: String): SkillIndexEntry = withMutationLock {
        synchronized(indexLock) {
            val entry = listSkillsForManagement().firstOrNull {
                it.id == skillId && it.installed && it.readable
            } ?: throw IOException("找不到可编辑的 Skill")
            val directory = managedSkillDirectory(entry) ?: throw IOException("Skill 路径不安全")
            val file = File(directory, "SKILL.md")
            if (Files.isSymbolicLink(file.toPath()) || !file.isFile) {
                throw IOException("SKILL.md 不存在或不可编辑")
            }
            val bytes = content.toByteArray(Charsets.UTF_8)
            if (bytes.size > SkillParser.DEFAULT_MAX_SKILL_FILE_BYTES) {
                throw IOException("SKILL.md 不能超过 512 KiB")
            }
            validateSkillMarkdown(content, skillId, directory.name)

            val previousRegistry = registryStore.readStrict()[skillId]
            val isBuiltin = entry.source == BUILTIN_SOURCE
            if (isBuiltin) {
                registryStore.set(
                    skillId,
                    SkillRegistryEntry(
                        enabled = entry.enabled,
                        source = USER_SOURCE,
                        installState = INSTALL_STATE_INSTALLED,
                    ),
                )
            }
            val atomicFile = AtomicFile(file)
            val output = try {
                atomicFile.startWrite()
            } catch (failure: Throwable) {
                if (isBuiltin) {
                    if (previousRegistry == null) registryStore.remove(skillId)
                    else registryStore.set(skillId, previousRegistry)
                }
                throw failure
            }
            try {
                output.write(bytes)
                atomicFile.finishWrite(output)
            } catch (failure: Throwable) {
                atomicFile.failWrite(output)
                if (isBuiltin) {
                    if (previousRegistry == null) registryStore.remove(skillId)
                    else registryStore.set(skillId, previousRegistry)
                }
                throw failure
            }
            invalidateIndexLocked()
            val registry = registryStore.readStrict()
            buildInstalledEntry(directory, registry, builtinStore.listBuiltins().associateBy { it.id })
                ?: throw IOException("Skill 保存后索引失败")
        }
    }

    /** 将完整 Skill 目录导出为安全 ZIP；符号链接和安装器工作目录不会被跟随或打包。 */
    fun exportSkillArchive(skillId: String, output: OutputStream) = withMutationLock {
        synchronized(indexLock) {
            val entry = listSkillsForManagement().firstOrNull {
                it.id == skillId && it.installed && it.readable
            } ?: throw IOException("找不到可导出的 Skill")
            val directory = managedSkillDirectory(entry) ?: throw IOException("Skill 路径不安全")
            val root = directory.toPath()
            val limits = SkillPackageLimits()
            val files = mutableListOf<Path>()
            var extractedBytes = 0L
            Files.walkFileTree(
                root,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        val relative = root.relativize(dir)
                        if (relative.nameCount > limits.maxPathDepth) return FileVisitResult.SKIP_SUBTREE
                        if (dir != root && dir.fileName?.toString() in setOf(".git", ".eta-skill-installer")) {
                            return FileVisitResult.SKIP_SUBTREE
                        }
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        val relative = root.relativize(file)
                        if (!attrs.isRegularFile || relative.nameCount > limits.maxPathDepth) {
                            return FileVisitResult.CONTINUE
                        }
                        if (attrs.size() > limits.maxSingleFileBytes) {
                            throw IOException("Skill 单文件超过导出上限")
                        }
                        extractedBytes += attrs.size()
                        if (extractedBytes > limits.maxExtractedBytes) {
                            throw IOException("Skill 总文件大小超过导出上限")
                        }
                        files.add(file)
                        if (files.size > limits.maxEntries) throw IOException("Skill 文件数量超过导出上限")
                        return FileVisitResult.CONTINUE
                    }
                },
            )
            val boundedOutput = BoundedSkillArchiveOutputStream(output, limits.maxArchiveBytes)
            ZipOutputStream(boundedOutput).use { zip ->
                files.sortedBy { root.relativize(it).toString() }.forEach { file ->
                    if (Files.isSymbolicLink(file) ||
                        !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ||
                        !file.toRealPath().startsWith(root)
                    ) {
                        throw IOException("Skill 文件在导出期间发生变化")
                    }
                    val relative = root.relativize(file).toString().replace(File.separatorChar, '/')
                    zip.putNextEntry(ZipEntry("${entry.id}/$relative"))
                    Files.newInputStream(file).use { input ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            zip.write(buffer, 0, count)
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    fun setSkillEnabled(skillId: String, enabled: Boolean): SkillIndexEntry {
        return withMutationLock {
            synchronized(indexLock) {
                val entry = listSkillsForManagement().firstOrNull { it.id == skillId && it.installed }
                    ?: throw IllegalArgumentException("未找到已安装 skill：$skillId")
                require(entry.readable || !enabled) { "无法启用不可读或已损坏的 skill：$skillId" }
                registryStore.set(
                    entry.id,
                    SkillRegistryEntry(enabled = enabled, source = entry.source, installState = INSTALL_STATE_INSTALLED),
                )
                invalidateIndexLocked()
                entry.copy(enabled = enabled)
            }
        }
    }

    fun deleteSkill(skillId: String): Boolean {
        return withMutationLock {
            synchronized(indexLock) {
                val entry = listSkillsForManagement().firstOrNull { it.id == skillId && it.installed }
                    ?: return@synchronized false
                val targetDir = managedSkillDirectory(entry) ?: return@synchronized false
                val registrySnapshot = captureRegistryRecoverySnapshots(listOf(entry.id)).single()
                val operation = runCatching {
                    createSkillRecoveryOperationDirectory(skillsRoot)
                }.getOrElse { return@synchronized false }
                val workRoot = skillInstallerWorkRoot(skillsRoot)
                val backupRoot = File(operation, "backup")
                if (!backupRoot.mkdir()) {
                    deleteSkillPathWithoutFollowingLinks(workRoot, operation)
                    return@synchronized false
                }
                val backupDir = File(backupRoot, entry.id)
                var registryMutationStarted = false
                try {
                    val journal = PendingSkillRecoveryJournal.begin(
                        skillsRoot = skillsRoot,
                        operationDirectory = operation,
                        records = listOf(
                            SkillRecoveryRecord(
                                id = entry.id,
                                originalTargetExisted = true,
                                registrySnapshot = registrySnapshot,
                            )
                        ),
                    )
                    moveSkillDirectoryAtomically(targetDir, backupDir)
                    journal.markBackupCompleted(entry.id)
                    registryMutationStarted = true
                    if (entry.source == BUILTIN_SOURCE) {
                        registryStore.set(
                            entry.id,
                            SkillRegistryEntry(
                                enabled = false,
                                source = BUILTIN_SOURCE,
                                installState = INSTALL_STATE_REMOVED_BUILTIN,
                            ),
                        )
                    } else {
                        registryStore.remove(entry.id)
                    }
                    invalidateIndexLocked()
                    journal.clear()
                    true
                } catch (error: Exception) {
                    val journalExists = Files.exists(
                        File(operation, JOURNAL_FILE_NAME).toPath(),
                        LinkOption.NOFOLLOW_LINKS,
                    )
                    val rollbackComplete = !journalExists || runCatching {
                        val recovered = recoverPendingSkillOperations(skillsRoot)
                        restoreRecoveredRegistry(recovered)
                        completeRecoveredSkillOperations(skillsRoot, recovered)
                    }.isSuccess
                    if (!rollbackComplete) {
                        throw SkillRecoveryRequiredException(
                            "Skill 删除失败，且文件或 registry 尚未完整恢复",
                            error,
                        )
                    }
                    invalidateIndexLocked()
                    if (registryMutationStarted) throw error
                    false
                } finally {
                    if (!Files.exists(
                            File(operation, JOURNAL_FILE_NAME).toPath(),
                            LinkOption.NOFOLLOW_LINKS,
                        )
                    ) {
                        // 成功删除时备份内可能含历史 symlink，必须只 unlink，不能递归跟随。
                        deleteSkillPathWithoutFollowingLinks(workRoot, operation)
                    }
                }
            }
        }
    }

    fun installBuiltinSkill(skillId: String): SkillIndexEntry {
        return withMutationLock {
            synchronized(indexLock) {
                builtinStore.installBuiltin(skillId, registryStore)
                invalidateIndexLocked()
                findInstalledSkill(skillId)
                    ?: throw IllegalStateException("安装内置 skill 后索引失败：$skillId")
            }
        }
    }

    /** 文件提交成功后，以单次 Room 事务登记用户 Skill，并同步清除索引缓存。 */
    internal fun registerInstalledUserSkills(skillIds: List<String>) {
        withMutationLock {
            synchronized(indexLock) {
                require(skillIds.none { builtinStore.findBuiltin(it) != null }) {
                    "不能把内置 Skill 登记为用户 Skill"
                }
                val registry = registryStore.readStrict()
                skillIds.distinct().forEach { skillId ->
                    registry[skillId] = SkillRegistryEntry(
                        enabled = true,
                        source = USER_SOURCE,
                        installState = INSTALL_STATE_INSTALLED,
                    )
                }
                registryStore.write(registry)
                invalidateIndexLocked()
            }
        }
    }

    /** 在正式目录发生任何移动前，持久化事务涉及 id 的完整旧 registry 状态。 */
    internal fun captureRegistryRecoverySnapshots(
        skillIds: List<String>,
    ): List<SkillRegistryRecoverySnapshot> = synchronized(indexLock) {
        val registry = registryStore.readStrict()
        skillIds.distinct().map { skillId ->
            val entry = registry[skillId]
            if (entry == null) {
                SkillRegistryRecoverySnapshot(skillId = skillId, entryExisted = false)
            } else {
                SkillRegistryRecoverySnapshot(
                    skillId = skillId,
                    entryExisted = true,
                    enabled = entry.enabled,
                    source = entry.source,
                    installState = entry.installState,
                )
            }
        }
    }

    /** 文件恢复完成后，以单次 Room 事务还原全部旧快照；失败时调用方保留 journal。 */
    internal fun restoreRecoveredRegistry(recovered: List<RecoveredSkillOperation>) {
        if (recovered.isEmpty()) return
        synchronized(indexLock) {
            val registry = registryStore.readStrict()
            recovered.flatMap { it.records }.forEach { record ->
                val snapshot = record.registrySnapshot
                if (snapshot.entryExisted) {
                    registry[snapshot.skillId] = SkillRegistryEntry(
                        enabled = snapshot.enabled,
                        source = snapshot.source,
                        installState = snapshot.installState,
                    )
                } else {
                    registry.remove(snapshot.skillId)
                }
            }
            registryStore.write(registry)
            invalidateIndexLocked()
        }
    }

    internal fun isBuiltinSkillId(skillId: String): Boolean =
        synchronized(indexLock) { builtinStore.findBuiltin(skillId) != null }

    private fun seedBuiltinSkillsLocked() {
        if (builtinsSeeded) return
        if (!skillsRoot.exists() && !skillsRoot.mkdirs()) {
            error("无法创建 Skills 目录：${skillsRoot.absolutePath}")
        }
        builtinStore.seedMissingBuiltins(registryStore)
        builtinsSeeded = true
        invalidateIndexLocked()
    }

    private fun buildManagementEntries(): List<SkillIndexEntry> {
        val registry = registryStore.read()
        val builtinAssets = builtinStore.listBuiltins().associateBy { it.id }
        val installed = scanInstalledEntries(registry, builtinAssets)
        val installedIds = installed.mapTo(mutableSetOf()) { it.id }
        val removedBuiltins = builtinAssets.values
            .asSequence()
            .filter { it.id !in installedIds && registry[it.id]?.installState == INSTALL_STATE_REMOVED_BUILTIN }
            .map { buildBuiltinPlaceholder(it, registry[it.id]) }
            .toList()
        return (installed + removedBuiltins).sortedWith(
            compareByDescending<SkillIndexEntry> { it.installed }
                .thenBy { sourceRank(it.source) }
                .thenBy { it.name.lowercase() },
        )
    }

    private fun invalidateIndexLocked() {
        cachedManagementEntries = null
    }

    private fun scanInstalledEntries(
        registry: Map<String, SkillRegistryEntry>,
        builtinAssets: Map<String, BuiltinSkillAsset>,
    ): List<SkillIndexEntry> {
        if (!skillsRoot.exists()) return emptyList()
        val canonicalRoot = runCatching { skillsRoot.canonicalFile.toPath() }.getOrNull() ?: return emptyList()
        val discovered = skillsRoot.walkTopDown()
            .onEnter { dir ->
                dir.name != ".git" &&
                    !Files.isSymbolicLink(dir.toPath()) &&
                    runCatching { dir.canonicalFile.toPath().startsWith(canonicalRoot) }.getOrDefault(false)
            }
            .filter {
                it.isFile && it.name == "SKILL.md" && !Files.isSymbolicLink(it.toPath())
            }
            .mapNotNull { skillFile ->
                val skillDir = skillFile.parentFile ?: return@mapNotNull null
                runCatching {
                    buildInstalledEntry(skillDir, registry, builtinAssets)
                }.getOrElse { error ->
                    AndroidAgentLogger.warnThrottled("skill_scan_failed:${skillDir.name}") {
                        "Skipped unreadable skill directory: type=${error.safeLogType()}"
                    }
                    buildUnreadableEntry(skillDir, registry, builtinAssets)
                }
            }
            .toMutableList()

        // A top-level directory with no list permission cannot be entered by walkTopDown.
        skillsRoot.listFiles().orEmpty().forEach { child ->
            if (
                !Files.isSymbolicLink(child.toPath()) &&
                Files.isDirectory(child.toPath(), LinkOption.NOFOLLOW_LINKS) &&
                child.listFiles() == null
            ) {
                buildUnreadableEntry(child, registry, builtinAssets)?.let(discovered::add)
            }
        }
        return discovered.distinctBy { it.rootPath }
    }

    private fun buildInstalledEntry(
        skillDir: File,
        registry: Map<String, SkillRegistryEntry>,
        builtinAssets: Map<String, BuiltinSkillAsset>,
    ): SkillIndexEntry? {
        val canonicalRoot = skillsRoot.canonicalFile.toPath()
        val canonicalDir = skillDir.canonicalFile
        val canonicalPath = canonicalDir.toPath()
        if (!canonicalPath.startsWith(canonicalRoot) || canonicalPath == canonicalRoot) return null
        val skillFile = File(canonicalDir, "SKILL.md")
        if (Files.isSymbolicLink(skillFile.toPath())) return null
        val parsed = SkillParser.parseSkillFile(skillFile)
        if (parsed == null) {
            val fallbackId = SkillParser.sanitizeSkillId(canonicalDir.name, null)
            AndroidAgentLogger.warnThrottled("skill_unreadable:$fallbackId") {
                "Skipped unreadable or corrupted SKILL.md: id=$fallbackId"
            }
            return buildUnreadableEntry(canonicalDir, registry, builtinAssets)
        }
        val frontmatter = parsed.frontmatter
        val id = SkillParser.sanitizeSkillId(canonicalDir.name, frontmatter["name"])
        val metadata = frontmatter["metadata"]?.let { SkillParser.parseIndentedBlock(it) } ?: emptyMap()
        val registryState = registry[id]
        val builtinAsset = builtinAssets[id]
        return SkillIndexEntry(
            id = id,
            name = frontmatter["name"]?.ifBlank { id } ?: id,
            description = frontmatter["description"]?.trim().orEmpty(),
            compatibility = frontmatter["compatibility"]?.trim(),
            metadata = metadata,
            rootPath = canonicalDir.absolutePath,
            skillFilePath = skillFile.absolutePath,
            hasScripts = File(canonicalDir, "scripts").isDirectory,
            hasReferences = File(canonicalDir, "references").isDirectory,
            hasAssets = File(canonicalDir, "assets").isDirectory,
            hasEvals = File(canonicalDir, "evals").isDirectory,
            enabled = registryState?.enabled ?: true,
            source = registryState?.source?.ifBlank { null }
                ?: if (builtinAsset != null) BUILTIN_SOURCE else USER_SOURCE,
            installed = true,
            readable = true,
            displayName = frontmatter["display-name"]?.trim()?.takeIf(String::isNotEmpty)
                ?: builtinAsset?.displayName?.trim()?.takeIf(String::isNotEmpty),
        )
    }

    private fun buildUnreadableEntry(
        skillDir: File,
        registry: Map<String, SkillRegistryEntry>,
        builtinAssets: Map<String, BuiltinSkillAsset>,
    ): SkillIndexEntry? {
        if (Files.isSymbolicLink(skillDir.toPath())) return null
        val canonicalRoot = runCatching { skillsRoot.canonicalFile.toPath() }.getOrNull() ?: return null
        val canonicalDir = runCatching { skillDir.canonicalFile }.getOrNull() ?: return null
        val canonicalPath = canonicalDir.toPath()
        if (!canonicalPath.startsWith(canonicalRoot) || canonicalPath == canonicalRoot) return null
        val id = SkillParser.sanitizeSkillId(canonicalDir.name, null)
        val registryState = registry[id]
        val builtinAsset = builtinAssets[id]
        return SkillIndexEntry(
            id = id,
            name = builtinAsset?.name?.ifBlank { id } ?: id,
            description = context.getString(R.string.skill_i18n_unreadable_or_corrupted),
            rootPath = canonicalDir.absolutePath,
            skillFilePath = File(canonicalDir, "SKILL.md").absolutePath,
            hasScripts = false,
            hasReferences = false,
            hasAssets = false,
            hasEvals = false,
            enabled = false,
            source = registryState?.source?.ifBlank { null }
                ?: if (builtinAsset != null) BUILTIN_SOURCE else USER_SOURCE,
            installed = true,
            readable = false,
            displayName = builtinAsset?.displayName?.trim()?.takeIf(String::isNotEmpty),
        )
    }

    private fun buildBuiltinPlaceholder(
        builtin: BuiltinSkillAsset,
        registryState: SkillRegistryEntry?,
    ): SkillIndexEntry {
        val targetDir = File(skillsRoot, builtin.id)
        val skillFile = File(targetDir, "SKILL.md")
        return SkillIndexEntry(
            id = builtin.id,
            name = builtin.name.ifBlank { builtin.id },
            description = builtin.description,
            rootPath = targetDir.absolutePath,
            skillFilePath = skillFile.absolutePath,
            hasScripts = builtin.hasScripts,
            hasReferences = builtin.hasReferences,
            hasAssets = builtin.hasAssets,
            hasEvals = builtin.hasEvals,
            enabled = registryState?.enabled ?: false,
            source = BUILTIN_SOURCE,
            installed = false,
            displayName = builtin.displayName.trim().takeIf(String::isNotEmpty),
        )
    }

    private fun sourceRank(source: String): Int = when (source) {
        BUILTIN_SOURCE -> 0
        else -> 2
    }

    private fun managedSkillDirectory(entry: SkillIndexEntry): File? {
        val canonicalRoot = skillsRoot.canonicalFile.toPath()
        val requested = File(entry.rootPath)
        if (Files.isSymbolicLink(requested.toPath())) return null
        val canonical = runCatching { requested.canonicalFile }.getOrNull() ?: return null
        val candidatePath = canonical.toPath()
        return canonical.takeIf {
            candidatePath.startsWith(canonicalRoot) && candidatePath != canonicalRoot && it.isDirectory
        }
    }
}

// =====================================================================================
// SkillLoader — 加载技能正文和附属资源
// =====================================================================================

class SkillLoader(private val skillsRoot: File) {
    private val canonicalSkillsRoot = skillsRoot.canonicalFile
    private val resourceReader = SkillResourceReader(skillsRoot)

    fun load(entry: SkillIndexEntry, triggerReason: String): ResolvedSkillContext? =
        SkillMutationLock.withLock(skillsRoot) {
            loadAfterRecovery(entry, triggerReason)
        }

    private fun loadAfterRecovery(
        entry: SkillIndexEntry,
        triggerReason: String,
    ): ResolvedSkillContext? {
        if (!entry.installed) return null
        val requestedRoot = File(entry.rootPath)
        if (Files.isSymbolicLink(requestedRoot.toPath())) return null
        val skillDir = runCatching { requestedRoot.canonicalFile }.getOrNull() ?: return null
        val rootPath = canonicalSkillsRoot.toPath()
        val skillPath = skillDir.toPath()
        if (!skillPath.startsWith(rootPath) || skillPath == rootPath) return null
        val skillFile = File(skillDir, "SKILL.md")
        if (Files.isSymbolicLink(skillFile.toPath())) return null
        val parsed = SkillParser.parseSkillFile(skillFile) ?: return null
        val loadedReferences = when (val resources = resourceReader.listResources(entry, "references")) {
            is SkillResourceListResult.Success -> resources.resources.map { it.relativePath }
            is SkillResourceListResult.Failure -> emptyList()
        }
        return ResolvedSkillContext(
            skillId = entry.id,
            frontmatter = parsed.frontmatter,
            metadata = entry.metadata,
            bodyMarkdown = parsed.body,
            loadedReferences = loadedReferences,
            scriptsDir = File(skillDir, "scripts").takeIf { it.isDirectory }?.absolutePath,
            assetsDir = File(skillDir, "assets").takeIf { it.isDirectory }?.absolutePath,
            triggerReason = triggerReason,
        )
    }
}

// =====================================================================================
// SkillCompatibilityChecker — 兼容性检查
// =====================================================================================

object SkillCompatibilityChecker {
    fun evaluate(entry: SkillIndexEntry): SkillCompatibilityResult {
        val raw = buildString {
            append(entry.compatibility.orEmpty())
            if (entry.metadata.isNotEmpty()) {
                append(' ')
                append(entry.metadata.values.joinToString(" "))
            }
            append(' ')
            append(entry.description)
        }.lowercase()
        return when {
            raw.contains("apple-") || raw.contains("homekit") || raw.contains("healthkit") ->
                SkillCompatibilityResult(available = false, reason = "不支持 Apple 专属运行时")
            raw.contains("ios") && !raw.contains("android") ->
                SkillCompatibilityResult(available = false, reason = "该 Skill 标注为 iOS 专属")
            else -> SkillCompatibilityResult(available = true)
        }
    }
}

// =====================================================================================
// SkillRuntime — 工厂入口
// =====================================================================================

object SkillRuntime {
    @Volatile
    private var sharedIndexService: SkillIndexService? = null

    fun skillsRoot(context: Context): File = File(context.filesDir, "skills")

    fun createIndexService(context: Context): SkillIndexService {
        sharedIndexService?.let { return it }
        return synchronized(this) {
            sharedIndexService ?: SkillIndexService(
                context = context.applicationContext,
                skillsRoot = skillsRoot(context),
            ).also { sharedIndexService = it }
        }
    }

    fun createLoader(context: Context): SkillLoader =
        SkillLoader(skillsRoot(context))

    fun createPackageInstaller(context: Context): SkillPackageInstaller =
        SkillPackageInstaller(
            skillsRoot = skillsRoot(context),
            indexService = createIndexService(context),
        )

    fun createResourceReader(context: Context): SkillResourceReader =
        SkillResourceReader(skillsRoot(context))
}

private fun decodeSkillUtf8(bytes: ByteArray): String? = runCatching {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
}.getOrNull()

private fun readSkillFileBounded(path: Path, maxBytes: Long): ByteArray {
    val reportedSize = Files.size(path)
    if (reportedSize > maxBytes) throw IOException("SKILL.md 超过安全编辑上限")
    val output = ByteArrayOutputStream(reportedSize.toInt())
    Files.newInputStream(path).use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total.toLong() > maxBytes) throw IOException("SKILL.md 超过安全编辑上限")
            output.write(buffer, 0, count)
        }
    }
    return output.toByteArray()
}

private fun validateSkillMarkdown(content: String, expectedId: String, directoryName: String) {
    val lines = content.split('\n')
    if (lines.firstOrNull()?.trimEnd('\r') != "---") throw IOException("SKILL.md 必须包含 YAML frontmatter")
    val closing = (1 until lines.size).firstOrNull { lines[it].trimEnd('\r') == "---" }
        ?: throw IOException("SKILL.md 的 YAML frontmatter 没有结束标记")
    val metadata = SkillParser.parseSimpleFrontmatter(lines.subList(1, closing).joinToString("\n"))
    val name = metadata["name"]?.trim().orEmpty()
    val description = metadata["description"]?.trim().orEmpty()
    if (name.length !in 1..64 || !Regex("^[a-z0-9]+(?:-[a-z0-9]+)*$").matches(name)) {
        throw IOException("Skill name 必须是小写字母、数字和单连字符")
    }
    if (description.isBlank() || description.length > 1_024) {
        throw IOException("Skill description 必填且不能超过 1024 个字符")
    }
    if (SkillParser.sanitizeSkillId(directoryName, name) != expectedId) {
        throw IOException("编辑不能改变 Skill ID；请另存为新的 Skill")
    }
}

private class BoundedSkillArchiveOutputStream(
    output: OutputStream,
    private val maxBytes: Long,
) : FilterOutputStream(output) {
    private var writtenBytes = 0L

    override fun write(value: Int) {
        ensureWithinLimit(1)
        out.write(value)
        writtenBytes++
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        ensureWithinLimit(length)
        out.write(buffer, offset, length)
        writtenBytes += length
    }

    private fun ensureWithinLimit(nextBytes: Int) {
        if (nextBytes < 0 || writtenBytes + nextBytes > maxBytes) {
            throw IOException("导出的 Skill ZIP 超过大小限制")
        }
    }
}
