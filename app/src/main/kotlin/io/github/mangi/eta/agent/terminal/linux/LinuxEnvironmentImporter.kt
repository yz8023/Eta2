package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.ExternalDataPaths
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.device.RootShell
import io.github.mangi.eta.agent.device.initMountNamespaceLauncher
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.TerminalPrivateStorage
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ExternalLinuxEnvironment(
    val packageName: String,
    val appLabel: String,
    val distribution: LinuxDistribution,
    val backend: LinuxExecutionBackend,
    val rootfsPath: String,
    val sizeBytes: Long? = null,
) {
    val directUseSupported: Boolean get() = backend == LinuxExecutionBackend.CHROOT
}

internal data class LinuxEnvironmentSwitchState(
    val activeImported: Boolean,
    val activeDirect: Boolean = false,
    val activeSourcePath: String? = null,
    val activeSourceLabel: String?,
    val importedSizeBytes: Long,
    val canRestoreCurrent: Boolean,
    val canExitDirect: Boolean = false,
    val canSwitchToImported: Boolean,
    val previousDistribution: LinuxDistribution?,
    val previousBackend: LinuxExecutionBackend?,
    val canRestorePreviousSelection: Boolean,
)

/** 从设备上其他 Eta 系应用复制现成的 Linux rootfs，避免每个应用重复下载配置。 */
internal object LinuxEnvironmentImporter {
    private const val SCAN_TIMEOUT_MILLIS = 15_000L
    private const val SIZE_TIMEOUT_MILLIS = 180_000L
    private const val SIZE_CACHE_TTL_MILLIS = 15 * 60_000L
    private const val IMPORT_TIMEOUT_SECONDS = 900L
    private const val SWITCH_PREFS = "linux_environment_switches"
    private const val SIZE_PREFS = "linux_environment_size_cache"
    private const val MELON_PACKAGE_NAME = "com.acaicode.app"
    private const val MELON_DEBIAN_ROOTFS = "/data/adb/MelonCode/linux/debian/rootfs"

    suspend fun scan(context: Context): List<ExternalLinuxEnvironment> = withContext(Dispatchers.IO) {
        RootAccess.awaitOrRetryIfPreviouslyGranted(context)
        if (!RootAccess.isGranted) return@withContext emptyList()
        // 不同应用的 rootfs 位置不同：
        // - AiCode/AiVerse: files/rootfs 或 files/rootfs_<id>
        // - dsh-Go: files/runtime/rootfs
        // - 原版 Eta: files/terminal/<distro>/rootfs 或 files/terminal-user/proot/<distro>/rootfs
        // 通过 /etc 标记识别发行版，避免依赖目录名。
        val rootfsCandidates = (ExternalDataPaths.rootsFor(null).flatMap { root ->
            listOf(
                "$root/files/rootfs",
                "$root/files/rootfs_*",
                "$root/files/terminal/*/rootfs",
                "$root/files/terminal-user/proot/*/rootfs",
                "$root/files/runtime/rootfs",
                "$root/files/dsh/rootfs",
            )
        } + MELON_DEBIAN_ROOTFS).distinct().joinToString(" ")
        val command = "for d in $rootfsCandidates; do " +
            "[ -d \"\$d\" ] || continue; " +
            "if [ -f \"\$d/etc/alpine-release\" ] || " +
            "grep -qi '^ID=alpine' \"\$d/etc/os-release\" 2>/dev/null; then " +
            "echo \"\$d|alpine\"; " +
            "elif [ -f \"\$d/etc/debian_version\" ] || " +
            "grep -qi '^ID=debian' \"\$d/etc/os-release\" 2>/dev/null; then " +
            "echo \"\$d|debian\"; fi; done; true"
        var output = runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                executor.execute(
                    command = command,
                    timeoutMillis = SCAN_TIMEOUT_MILLIS,
                    maxOutputBytes = 256 * 1024,
                    useInitMountNamespace = true,
                )
            }
        }.getOrNull()
        if (output?.ok == true && output.stdout.isBlank()) {
            output = runCatching {
                BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                    executor.execute(
                        command = "for d in \$(find /data/data/*/files /data/user/*/*/files " +
                            "/data/user_de/*/*/files -maxdepth 5 -type d -name 'rootfs*' 2>/dev/null); do " +
                            "[ -d \"\$d\" ] || continue; " +
                            "if [ -f \"\$d/etc/alpine-release\" ] || grep -qi '^ID=alpine' \"\$d/etc/os-release\" 2>/dev/null; then " +
                            "echo \"\$d|alpine\"; " +
                            "elif [ -f \"\$d/etc/debian_version\" ] || grep -qi '^ID=debian' \"\$d/etc/os-release\" 2>/dev/null; then " +
                            "echo \"\$d|debian\"; fi; done; true",
                        timeoutMillis = SCAN_TIMEOUT_MILLIS,
                        maxOutputBytes = 256 * 1024,
                        useInitMountNamespace = true,
                    )
                }
            }.getOrNull() ?: output
        }
        // 循环最后一个候选目录不存在会返回 1；有输出即视为扫描成功。
        if (output == null || (!output.ok && output.stdout.isBlank())) return@withContext emptyList()
        val ownPackage = context.packageName
        output.stdout.lineSequence()
            .map(String::trim)
            .filter { it.contains('|') }
            .mapNotNull { line ->
                val fields = line.split('|')
                val path = fields.getOrNull(0)?.trim().orEmpty()
                val distributionName = fields.getOrNull(1)?.trim().orEmpty()
                val rootfsName = path.substringAfterLast('/')
                val isRootfs = rootfsName == "rootfs" || rootfsName.startsWith("rootfs_")
                val melonEnvironment = isKnownMelonRootfs(path)
                if ((!ExternalDataPaths.isExternalDataPath(path) && !melonEnvironment) || !isRootfs) {
                    return@mapNotNull null
                }
                val packageName = ExternalDataPaths.packageName(path)
                    ?: MELON_PACKAGE_NAME.takeIf { melonEnvironment }
                    ?: return@mapNotNull null
                if (packageName == ownPackage) return@mapNotNull null
                val distribution = when (distributionName) {
                    "alpine" -> LinuxDistribution.ALPINE
                    "debian" -> LinuxDistribution.DEBIAN
                    else -> return@mapNotNull null
                }
                ExternalLinuxEnvironment(
                    packageName = packageName,
                    appLabel = appLabel(context, packageName),
                    distribution = distribution,
                    backend = if (melonEnvironment) LinuxExecutionBackend.CHROOT else backendFor(path),
                    rootfsPath = path,
                )
            }
            .distinctBy {
                "${it.distribution.wireName}:${it.backend.wireName}:${normalizeRootfsPathAlias(it.rootfsPath)}"
            }
            .toList()
    }

    /** Calculates allocated bytes in a separate pass so the source list appears before disk sizing finishes. */
    suspend fun measureSizes(
        context: Context,
        candidates: List<ExternalLinuxEnvironment>,
    ): List<ExternalLinuxEnvironment> = withContext(Dispatchers.IO) {
        if (candidates.isEmpty() || !RootAccess.isGranted) return@withContext candidates
        val now = System.currentTimeMillis()
        val sizePrefs = context.getSharedPreferences(SIZE_PREFS, Context.MODE_PRIVATE)
        val cachedSizes = candidates.mapNotNull { candidate ->
            val key = sizeCacheKey(candidate.rootfsPath)
            val measuredAt = sizePrefs.getLong("$key.at", 0L)
            val size = sizePrefs.getLong("$key.bytes", -1L)
            if (size >= 0L && now - measuredAt in 0..SIZE_CACHE_TTL_MILLIS) {
                candidate.rootfsPath to size
            } else {
                null
            }
        }.toMap()
        val pathsToMeasure = candidates.map { it.rootfsPath }.distinct().filterNot { it in cachedSizes }
        if (pathsToMeasure.isEmpty()) {
            return@withContext candidates.map { candidate ->
                candidate.copy(sizeBytes = cachedSizes[candidate.rootfsPath])
            }
        }
        val command = buildString {
            append("set -u; ")
            pathsToMeasure.forEach { path ->
                append("rootfs_path='").append(escape(path)).append("'; ")
                append("if [ -d \"\$rootfs_path\" ]; then ")
                append("size_kb=\$(du -sk \"\$rootfs_path\" 2>/dev/null | awk '{print \$1}'); ")
                append("case \"\$size_kb\" in ''|*[!0-9]*) size_kb='';; esac; ")
                append("printf '%s|%s\\n' \"\$rootfs_path\" \"\$size_kb\"; fi; ")
            }
        }
        val output = runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                executor.execute(
                    command = command,
                    timeoutMillis = SIZE_TIMEOUT_MILLIS,
                    maxOutputBytes = 256 * 1024,
                    useInitMountNamespace = true,
                )
            }
        }.getOrNull()
        val sizesByPath = parseRootfsAllocatedSizeOutput(output?.stdout.orEmpty())
        sizesByPath.forEach { (path, size) ->
            val key = sizeCacheKey(path)
            sizePrefs.edit()
                .putLong("$key.bytes", size)
                .putLong("$key.at", now)
                .apply()
        }
        candidates.map { candidate ->
            candidate.copy(sizeBytes = sizesByPath[candidate.rootfsPath] ?: cachedSizes[candidate.rootfsPath])
        }
    }

    suspend fun import(
        context: Context,
        source: ExternalLinuxEnvironment,
        destination: File,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!RootAccess.isGranted) return@withContext Result.failure(IllegalStateException("root required"))
        val environmentDir = destination.parentFile
            ?: return@withContext Result.failure(IllegalArgumentException("destination parent unavailable"))
        environmentDir.mkdirs()
        val paths = slotPaths(environmentDir, destination)
        val prefs = context.getSharedPreferences(SWITCH_PREFS, Context.MODE_PRIVATE)
        val key = slotKey(source.distribution, source.backend, "active_imported")
        val previousActiveWasImported = prefs.getBoolean(key, false)
        val previousActiveWasDirect = prefs.getBoolean(
            slotKey(source.distribution, source.backend, "active_direct"),
            false,
        ) || LinuxEnvironmentPaths.directRootfsTarget(destination.absolutePath) != null
        if (previousActiveWasDirect) {
            return@withContext Result.failure(
                IllegalStateException("switch back from the direct environment before importing another rootfs"),
            )
        }
        val script = buildString {
            append("set -eu; ")
            append("ACTIVE='").append(escape(destination.absolutePath)).append("'; ")
            append("TEMP='").append(escape(paths.temporary.absolutePath)).append("'; ")
            append("LOCAL='").append(escape(paths.local.absolutePath)).append("'; ")
            append("IMPORTED='").append(escape(paths.imported.absolutePath)).append("'; ")
            append("DIRECT_MARKER='")
                .append(escape(File(environmentDir, LinuxEnvironmentPaths.DIRECT_LINK_MARKER).absolutePath))
                .append("'; ")
            append("rm -rf \"\$TEMP\"; mkdir -p \"\$TEMP\"; ")
            append("cp -a '").append(escape(source.rootfsPath)).append("/.' \"\$TEMP/\"; ")
            append("touch \"\$TEMP/").append(LinuxEnvironmentPaths.READY_MARKER).append("\"; ")
            append("chown -R ").append(Process.myUid()).append(':').append(Process.myUid())
                .append(" \"\$TEMP\"; ")
            append("restorecon -R \"\$TEMP\" 2>/dev/null || true; ")
            append("if [ -e \"\$ACTIVE\" ]; then ")
            if (previousActiveWasImported) {
                append("[ ! -e \"\$IMPORTED\" ] && [ ! -L \"\$IMPORTED\" ] || ")
                append("{ echo IMPORT_SLOT_OCCUPIED >&2; exit 91; }; ")
                append("mv \"\$ACTIVE\" \"\$IMPORTED\"; ")
            } else {
                append("[ ! -e \"\$LOCAL\" ] && [ ! -L \"\$LOCAL\" ] || ")
                append("{ echo CURRENT_BACKUP_OCCUPIED >&2; exit 92; }; ")
                append("mv \"\$ACTIVE\" \"\$LOCAL\"; ")
            }
            append("fi; ")
            append("if ! mv \"\$TEMP\" \"\$ACTIVE\"; then ")
            if (previousActiveWasImported) {
                append("if [ -e \"\$IMPORTED\" ] && [ ! -e \"\$ACTIVE\" ]; then mv \"\$IMPORTED\" \"\$ACTIVE\"; fi; ")
            } else {
                append("if [ -e \"\$LOCAL\" ] && [ ! -e \"\$ACTIVE\" ]; then mv \"\$LOCAL\" \"\$ACTIVE\"; fi; ")
            }
            append("exit 1; fi")
            append("; rm -f \"\$DIRECT_MARKER\"")
        }
        val result = runRootScript(script, "Linux rootfs import")
        if (result.isSuccess) {
            prefs.edit()
                .putBoolean(key, true)
                .putBoolean(slotKey(source.distribution, source.backend, "active_direct"), false)
                .putString(slotKey(source.distribution, source.backend, "source_package"), source.packageName)
                .putString(slotKey(source.distribution, source.backend, "source_label"), source.appLabel)
                .putLong(slotKey(source.distribution, source.backend, "source_size"), source.sizeBytes ?: 0L)
                .apply()
        }
        result
    }

    suspend fun switchToDirect(
        context: Context,
        source: ExternalLinuxEnvironment,
        previousDistribution: LinuxDistribution,
        previousBackend: LinuxExecutionBackend,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!RootAccess.isGranted) return@withContext Result.failure(IllegalStateException("root required"))
        if (!source.directUseSupported) {
            return@withContext Result.failure(
                IllegalArgumentException("direct reuse currently requires a Root CHROOT environment"),
            )
        }
        val active = LinuxEnvironmentPaths.rootfsDir(context, source.distribution, source.backend)
        val environmentDir = active.parentFile
            ?: return@withContext Result.failure(IllegalArgumentException("environment directory unavailable"))
        val prefs = context.getSharedPreferences(SWITCH_PREFS, Context.MODE_PRIVATE)
        val directKey = slotKey(source.distribution, source.backend, "active_direct")
        val activeDirectTarget = LinuxEnvironmentPaths.directRootfsTarget(active.absolutePath)
        if (
            activeDirectTarget == source.rootfsPath &&
            LinuxEnvironmentPaths.rootfsReady(active.absolutePath)
        ) {
            prefs.edit()
                .putBoolean(slotKey(source.distribution, source.backend, "active_imported"), false)
                .putBoolean(directKey, true)
                .putString(slotKey(source.distribution, source.backend, "direct_source_path"), source.rootfsPath)
                .putString(slotKey(source.distribution, source.backend, "direct_source_label"), source.appLabel)
                .putLong(slotKey(source.distribution, source.backend, "direct_source_size"), source.sizeBytes ?: 0L)
                .apply()
            return@withContext Result.success(Unit)
        }
        val previousState = switchState(context, previousDistribution, previousBackend)
        val shouldRememberPrevious = !previousState.activeImported && !previousState.activeDirect
        val paths = slotPaths(environmentDir, active)
        val activeImported = prefs.getBoolean(slotKey(source.distribution, source.backend, "active_imported"), false)
        val activeDirect = activeDirectTarget != null
        val script = buildDirectRootfsSwitchScript(
            active = active,
            localBackup = paths.local,
            importedSlot = paths.imported,
            temporaryLink = paths.temporary,
            directMarker = File(environmentDir, LinuxEnvironmentPaths.DIRECT_LINK_MARKER),
            sourcePath = source.rootfsPath,
            activeImported = activeImported,
            activeDirect = activeDirect,
        )
        val result = runRootScript(script, "Linux direct rootfs switch")
        if (result.isSuccess) {
            if (shouldRememberPrevious) {
                rememberCurrentSelectionBeforeImport(context, previousDistribution, previousBackend)
            }
            prefs.edit()
                .putBoolean(slotKey(source.distribution, source.backend, "active_imported"), false)
                .putBoolean(directKey, true)
                .putString(slotKey(source.distribution, source.backend, "direct_source_path"), source.rootfsPath)
                .putString(slotKey(source.distribution, source.backend, "direct_source_label"), source.appLabel)
                .putLong(slotKey(source.distribution, source.backend, "direct_source_size"), source.sizeBytes ?: 0L)
                .apply()
        }
        result
    }

    internal fun buildDirectRootfsSwitchScript(
        active: File,
        localBackup: File,
        importedSlot: File,
        temporaryLink: File,
        directMarker: File,
        sourcePath: String,
        activeImported: Boolean,
        activeDirect: Boolean,
    ): String = buildString {
        require(sourcePath.startsWith('/')) { "direct rootfs path must be absolute" }
        val directMarkerTemporary = File(directMarker.parentFile, "${directMarker.name}.tmp")
        appendLine("set -eu")
        appendLine("ACTIVE='${escape(active.absolutePath)}'")
        appendLine("LOCAL='${escape(localBackup.absolutePath)}'")
        appendLine("IMPORTED='${escape(importedSlot.absolutePath)}'")
        appendLine("TEMP_LINK='${escape(temporaryLink.absolutePath)}'")
        appendLine("DIRECT_MARKER='${escape(directMarker.absolutePath)}'")
        appendLine("DIRECT_MARKER_TMP='${escape(directMarkerTemporary.absolutePath)}'")
        appendLine("SOURCE='${escape(sourcePath)}'")
        appendLine("[ -d \"\$SOURCE\" ] || { echo SOURCE_ROOTFS_MISSING >&2; exit 81; }")
        appendLine(
            "[ -f \"\$SOURCE/etc/os-release\" ] || [ -f \"\$SOURCE/etc/debian_version\" ] || " +
                "[ -f \"\$SOURCE/etc/alpine-release\" ] || { echo SOURCE_ROOTFS_INVALID >&2; exit 82; }",
        )
        appendLine("mkdir -p ${escape(directMarker.parentFile.absolutePath)}")
        appendLine("rm -f \"\$TEMP_LINK\" \"\$DIRECT_MARKER_TMP\"")
        appendLine("ln -s \"\$SOURCE\" \"\$TEMP_LINK\"")
        appendLine("printf '%s\\n' \"\$SOURCE\" > \"\$DIRECT_MARKER_TMP\"")
        appendLine("eta_old_direct=''")
        if (activeDirect) {
            appendLine("eta_old_direct=\$(cat \"\$DIRECT_MARKER\" 2>/dev/null || true)")
            appendLine("[ -n \"\$eta_old_direct\" ] || { echo DIRECT_MARKER_EMPTY >&2; exit 84; }")
            appendLine("if [ -L \"\$ACTIVE\" ]; then rm -f \"\$ACTIVE\"; fi")
            appendLine("rm -f \"\$DIRECT_MARKER\"")
        } else if (activeImported) {
            appendLine("[ -e \"\$ACTIVE\" ] || { echo IMPORTED_ROOTFS_MISSING >&2; exit 85; }")
            appendLine("[ ! -e \"\$IMPORTED\" ] && [ ! -L \"\$IMPORTED\" ] || { echo IMPORT_SLOT_OCCUPIED >&2; exit 86; }")
            appendLine("mv \"\$ACTIVE\" \"\$IMPORTED\"")
        } else {
            appendLine("if [ -e \"\$ACTIVE\" ] || [ -L \"\$ACTIVE\" ]; then")
            appendLine("  [ ! -e \"\$LOCAL\" ] && [ ! -L \"\$LOCAL\" ] || { echo CURRENT_BACKUP_OCCUPIED >&2; exit 87; }")
            appendLine("  mv \"\$ACTIVE\" \"\$LOCAL\"")
            appendLine("fi")
        }
        appendLine("if ! mv \"\$TEMP_LINK\" \"\$ACTIVE\"; then")
        appendLine("  if [ -n \"\$eta_old_direct\" ]; then ln -s \"\$eta_old_direct\" \"\$ACTIVE\" || true; printf '%s\\n' \"\$eta_old_direct\" > \"\$DIRECT_MARKER\" || true")
        if (activeImported) appendLine("  elif [ -e \"\$IMPORTED\" ]; then mv \"\$IMPORTED\" \"\$ACTIVE\" || true")
        if (!activeDirect && !activeImported) appendLine("  elif [ -e \"\$LOCAL\" ]; then mv \"\$LOCAL\" \"\$ACTIVE\" || true")
        appendLine("  fi")
        appendLine("  exit 88")
        appendLine("fi")
        appendLine("if ! mv \"\$DIRECT_MARKER_TMP\" \"\$DIRECT_MARKER\"; then")
        appendLine("  rm -f \"\$ACTIVE\"")
        appendLine("  if [ -n \"\$eta_old_direct\" ]; then ln -s \"\$eta_old_direct\" \"\$ACTIVE\" || true; printf '%s\\n' \"\$eta_old_direct\" > \"\$DIRECT_MARKER\" || true")
        if (activeImported) appendLine("  elif [ -e \"\$IMPORTED\" ]; then mv \"\$IMPORTED\" \"\$ACTIVE\" || true")
        if (!activeDirect && !activeImported) appendLine("  elif [ -e \"\$LOCAL\" ]; then mv \"\$LOCAL\" \"\$ACTIVE\" || true")
        appendLine("  fi")
        appendLine("  exit 89")
        appendLine("fi")
    }

    fun switchState(
        context: Context,
        distribution: LinuxDistribution,
        backend: LinuxExecutionBackend,
    ): LinuxEnvironmentSwitchState {
        val environmentDir = LinuxEnvironmentPaths.environmentDir(context, distribution, backend)
        val active = LinuxEnvironmentPaths.rootfsDir(context, distribution, backend)
        val paths = slotPaths(environmentDir, active)
        val prefs = context.getSharedPreferences(SWITCH_PREFS, Context.MODE_PRIVATE)
        val directSourcePath = LinuxEnvironmentPaths.directRootfsTarget(active.absolutePath)
        val activeDirect = directSourcePath != null
        val activeImported = !activeDirect &&
            prefs.getBoolean(slotKey(distribution, backend, "active_imported"), false)
        val directMetadataMatches = activeDirect &&
            prefs.getString(slotKey(distribution, backend, "direct_source_path"), null) == directSourcePath
        val previousDistribution = LinuxDistribution.entries.firstOrNull {
            it.wireName == prefs.getString("previous_distribution", null)
        }
        val previousBackend = LinuxExecutionBackend.entries.firstOrNull {
            it.wireName == prefs.getString("previous_backend", null)
        }
        val previousSelectionIsDifferent = previousDistribution != null &&
            previousBackend != null &&
            (previousDistribution != distribution || previousBackend != backend)
        val previousRootfsReady = if (previousSelectionIsDifferent) {
            isUsableRootfs(
                LinuxEnvironmentPaths.rootfsDir(
                    context,
                    requireNotNull(previousDistribution),
                    requireNotNull(previousBackend),
                ),
            )
        } else {
            false
        }
        return LinuxEnvironmentSwitchState(
            activeImported = activeImported,
            // The symlink sidecar is durable; preferences may lag if Android kills the process
            // after the root operation succeeds but before SharedPreferences.apply() completes.
            activeDirect = activeDirect,
            activeSourceLabel = prefs.getString(
                slotKey(distribution, backend, if (activeDirect) "direct_source_label" else "source_label"),
                null,
            ).takeIf { !activeDirect || directMetadataMatches },
            activeSourcePath = directSourcePath,
            importedSizeBytes = prefs.getLong(
                slotKey(distribution, backend, if (activeDirect) "direct_source_size" else "source_size"),
                0L,
            ).takeIf { !activeDirect || directMetadataMatches } ?: 0L,
            canRestoreCurrent = (activeImported || activeDirect) && isUsableRootfs(paths.local),
            canExitDirect = activeDirect,
            canSwitchToImported = !activeImported && !activeDirect && isUsableRootfs(paths.imported),
            previousDistribution = previousDistribution,
            previousBackend = previousBackend,
            canRestorePreviousSelection = (activeImported || activeDirect) &&
                previousSelectionIsDifferent && previousRootfsReady,
        )
    }

    fun rememberCurrentSelectionBeforeImport(
        context: Context,
        distribution: LinuxDistribution,
        backend: LinuxExecutionBackend,
    ) {
        context.getSharedPreferences(SWITCH_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("previous_distribution", distribution.wireName)
            .putString("previous_backend", backend.wireName)
            .apply()
    }

    suspend fun switchToCurrent(
        context: Context,
        distribution: LinuxDistribution,
        backend: LinuxExecutionBackend,
    ): Result<Unit> = switchSlot(context, distribution, backend, targetImported = false)

    suspend fun switchToImported(
        context: Context,
        distribution: LinuxDistribution,
        backend: LinuxExecutionBackend,
    ): Result<Unit> = switchSlot(context, distribution, backend, targetImported = true)

    private suspend fun switchSlot(
        context: Context,
        distribution: LinuxDistribution,
        backend: LinuxExecutionBackend,
        targetImported: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!RootAccess.isGranted) return@withContext Result.failure(IllegalStateException("root required"))
        val active = LinuxEnvironmentPaths.rootfsDir(context, distribution, backend)
        val paths = slotPaths(LinuxEnvironmentPaths.environmentDir(context, distribution, backend), active)
        val current = switchState(context, distribution, backend)
        if (targetImported && (!current.canSwitchToImported || current.activeImported)) {
            return@withContext Result.failure(IllegalStateException("imported environment unavailable"))
        }
        if (!targetImported && !current.canRestoreCurrent && !current.canExitDirect) {
            return@withContext Result.failure(IllegalStateException("current Eta environment backup unavailable"))
        }

        val prefs = context.getSharedPreferences(SWITCH_PREFS, Context.MODE_PRIVATE)
        val activeKey = slotKey(distribution, backend, "active_imported")
        val directKey = slotKey(distribution, backend, "active_direct")
        val directMarker = File(requireNotNull(active.parentFile), LinuxEnvironmentPaths.DIRECT_LINK_MARKER)
        val wasDirect = current.activeDirect
        val script = buildString {
            append("set -eu; ")
            append("ACTIVE='").append(escape(active.absolutePath)).append("'; ")
            append("LOCAL='").append(escape(paths.local.absolutePath)).append("'; ")
            append("IMPORTED='").append(escape(paths.imported.absolutePath)).append("'; ")
            if (targetImported) {
                append("if [ -e \"\$ACTIVE\" ] || [ -L \"\$ACTIVE\" ]; then ")
                append("[ ! -e \"\$LOCAL\" ] && [ ! -L \"\$LOCAL\" ] || exit 90; ")
                append("mv \"\$ACTIVE\" \"\$LOCAL\"; fi; ")
                append("if ! mv \"\$IMPORTED\" \"\$ACTIVE\"; then ")
                append("if [ -e \"\$LOCAL\" ] && [ ! -e \"\$ACTIVE\" ]; then mv \"\$LOCAL\" \"\$ACTIVE\"; fi; ")
                append("exit 1; fi")
                append("; rm -f '").append(escape(directMarker.absolutePath)).append("'")
            } else {
                if (wasDirect) {
                    append("if [ -L \"\$ACTIVE\" ]; then rm -f \"\$ACTIVE\"; fi; ")
                    append("rm -f '").append(escape(directMarker.absolutePath)).append("'; ")
                    append("if [ -e \"\$LOCAL\" ]; then mv \"\$LOCAL\" \"\$ACTIVE\"; fi")
                } else {
                    append("if [ -e \"\$ACTIVE\" ] || [ -L \"\$ACTIVE\" ]; then ")
                    append("[ ! -e \"\$IMPORTED\" ] && [ ! -L \"\$IMPORTED\" ] || ")
                    append("{ echo IMPORT_SLOT_OCCUPIED >&2; exit 93; }; ")
                    append("mv \"\$ACTIVE\" \"\$IMPORTED\"; fi; ")
                    append("if ! mv \"\$LOCAL\" \"\$ACTIVE\"; then ")
                    append("if [ -e \"\$IMPORTED\" ] && [ ! -e \"\$ACTIVE\" ]; then mv \"\$IMPORTED\" \"\$ACTIVE\"; fi; ")
                    append("exit 1; fi")
                }
            }
        }
        val result = runRootScript(script, if (targetImported) "Linux imported environment switch" else "Linux environment restore")
        if (result.isSuccess) {
            prefs.edit()
                .putBoolean(activeKey, targetImported)
                .putBoolean(directKey, false)
                .remove(slotKey(distribution, backend, "direct_source_path"))
                .remove(slotKey(distribution, backend, "direct_source_label"))
                .remove(slotKey(distribution, backend, "direct_source_size"))
                .apply()
        }
        result
    }

    private data class EnvironmentSlots(
        val local: File,
        val imported: File,
        val temporary: File,
    )

    private fun slotPaths(environmentDir: File, active: File) = EnvironmentSlots(
        local = File(environmentDir, "${active.name}.eta-current"),
        imported = File(environmentDir, "${active.name}.eta-imported"),
        temporary = File(environmentDir, "${active.name}.eta-importing"),
    )

    private fun isUsableRootfs(rootfs: File): Boolean =
        rootfs.isDirectory &&
            (LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath) ||
                File(rootfs, "etc/os-release").isFile ||
                File(rootfs, "etc/debian_version").isFile ||
                File(rootfs, "etc/alpine-release").isFile)

    private fun slotKey(
        distribution: LinuxDistribution,
        backend: LinuxExecutionBackend,
        suffix: String,
    ): String = "${distribution.wireName}_${backend.wireName}_$suffix"

    internal fun normalizeRootfsPathAlias(path: String): String = when {
        path.startsWith("/data/data/") ->
            path.replaceFirst("/data/data/", "/data/user/0/")
        path.startsWith("/sdcard/") ->
            path.replaceFirst("/sdcard/", "/storage/emulated/0/")
        path.startsWith("/data/media/0/Android/data/") ->
            path.replaceFirst("/data/media/0/Android/data/", "/storage/emulated/0/Android/data/")
        else -> path
    }

    internal fun isKnownMelonRootfs(path: String): Boolean =
        path.trimEnd('/') == MELON_DEBIAN_ROOTFS

    private fun sizeCacheKey(path: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    internal fun parseRootfsAllocatedSizeOutput(output: String): Map<String, Long> =
        output.lineSequence()
            .mapNotNull { line ->
                val divider = line.lastIndexOf('|')
                if (divider <= 0) return@mapNotNull null
                val path = line.substring(0, divider).trim()
                val kilobytes = line.substring(divider + 1).trim().toLongOrNull()
                    ?.takeIf { it >= 0L }
                    ?: return@mapNotNull null
                val bytes = if (kilobytes > Long.MAX_VALUE / 1024L) {
                    Long.MAX_VALUE
                } else {
                    kilobytes * 1024L
                }
                path.takeIf(String::isNotBlank)?.let { it to bytes }
            }
            .toMap()

    private fun runRootScript(script: String, operation: String): Result<Unit> = runCatching {
        val process = RootShell.start(
            initMountNamespaceLauncher(script),
            redirectErrorStream = true,
        ) ?: error("su unavailable")
        val output = StringBuilder()
        val reader = Thread {
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(output) {
                            if (output.length < 8_192) output.append(line).append('\n')
                        }
                    }
                }
            }
        }
        reader.isDaemon = true
        reader.start()
        val finished = process.waitFor(IMPORT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            error("$operation timed out")
        }
        if (process.exitValue() != 0) {
            error("$operation failed: ${synchronized(output) { output.toString().trim() }}")
        }
    }

    private fun backendFor(path: String): LinuxExecutionBackend = when {
        "/terminal-user/proot/" in path || "/proot/" in path -> LinuxExecutionBackend.PROOT
        "/terminal/" in path -> LinuxExecutionBackend.CHROOT
        else -> LinuxExecutionBackend.PROOT
    }

    private fun appLabel(context: Context, packageName: String): String = runCatching {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info).toString()
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: packageName

    private fun escape(value: String): String = value.replace("'", "'\\''")
}
