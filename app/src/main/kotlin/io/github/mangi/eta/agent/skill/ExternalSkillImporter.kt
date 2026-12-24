package io.github.mangi.eta.agent.skill

import android.content.Context
import android.content.pm.PackageManager
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.ExternalDataPaths
import io.github.mangi.eta.agent.device.RootDiagnostics
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.device.RootShell
import io.github.mangi.eta.agent.device.initMountNamespaceLauncher
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ExternalSkillApp(
    val packageName: String,
    val appLabel: String,
    val skillDirectories: List<String>,
) {
    val skillNames: List<String>
        get() = skillDirectories.map { File(it).name }
}

internal sealed interface ExternalSkillScanOutcome {
    data class Success(val apps: List<ExternalSkillApp>) : ExternalSkillScanOutcome
    data class NoApps(val detail: String) : ExternalSkillScanOutcome
    data class RootRequired(val detail: String? = null) : ExternalSkillScanOutcome
    data class Failed(val message: String?) : ExternalSkillScanOutcome
}

internal data class ExternalSkillImportResult(
    val imported: List<String>,
    val skipped: List<String>,
)

/** 通过 Root 读取其他 AI 应用私有目录中的 SKILL.md，并复制到 Eta2 的 skills 目录。 */
internal object ExternalSkillImporter {
    private const val SCAN_TIMEOUT_MILLIS = 20_000L
    private const val IMPORT_TIMEOUT_SECONDS = 180L
    private val PACKAGE_PATTERN = Regex("^[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+$")

    suspend fun scan(
        context: Context,
        packageName: String? = null,
    ): ExternalSkillScanOutcome = withContext(Dispatchers.IO) {
        RootAccess.awaitOrRetryIfPreviouslyGranted(context)
        if (!RootAccess.isGranted) {
            return@withContext ExternalSkillScanOutcome.RootRequired(
                detail = RootDiagnostics.describe(),
            )
        }
        val targetPackage = packageName?.trim()?.takeIf(String::isNotBlank)
        if (targetPackage != null && !PACKAGE_PATTERN.matches(targetPackage)) {
            return@withContext ExternalSkillScanOutcome.Failed("invalid package name")
        }
        // 不同 AI 应用把 Skills 放在不同层级：
        // - Rikkahub: files/skills/<name>/SKILL.md
        // - AiCode/AiVerse: files/aicode/skills 或 files/AiVerse/skills
        // - dsh-Go: files/runtime/rootfs/root/.dsh/skills
        // - Eta: files/skills
        // 统一从 files 向下扫描，避免只支持某一种目录结构。
        val command = buildSkillScanCommand(targetPackage)
        var output = runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                executor.execute(
                    command = command,
                    timeoutMillis = SCAN_TIMEOUT_MILLIS,
                    maxOutputBytes = 1024 * 1024,
                    useInitMountNamespace = true,
                )
            }
        }.getOrNull()
        // 已知目录都没有命中时，再做一次有深度限制的兜底扫描，覆盖二改应用的私有路径。
        if (output?.ok == true && output.stdout.isBlank() && targetPackage == null) {
            output = runCatching {
                BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
                    executor.execute(
                        command = "find /data/data/*/files /data/user/*/*/files /data/user_de/*/*/files " +
                            "-maxdepth 9 -type f -name SKILL.md 2>/dev/null || true",
                        timeoutMillis = SCAN_TIMEOUT_MILLIS,
                        maxOutputBytes = 1024 * 1024,
                        useInitMountNamespace = true,
                    )
                }
            }.getOrNull() ?: output
        }
        // glob 循环在最后一个候选路径不存在时会返回 1；只要 stdout 有结果就说明扫描成功。
        if (output == null || (!output.ok && output.stdout.isBlank())) {
            val detail = output?.let { result ->
                buildString {
                    append("exit=").append(result.exitCode)
                    if (result.timedOut) append(" timeout")
                    if (result.errorCode.isNotBlank()) append(" code=").append(result.errorCode)
                    result.stderr.trim().take(240).takeIf(String::isNotBlank)?.let {
                        append(' ').append(it)
                    }
                }
            } ?: "executor unavailable"
            return@withContext ExternalSkillScanOutcome.Failed(detail)
        }
        val ownPackage = context.packageName
        val grouped = output.stdout.lineSequence()
            .map(String::trim)
            .filter { ExternalDataPaths.isExternalDataPath(it) && it.endsWith("/SKILL.md") }
            .mapNotNull { path ->
                val skillDirectory = path.removeSuffix("/SKILL.md")
                val sourcePackage = ExternalDataPaths.packageName(path) ?: return@mapNotNull null
                if (sourcePackage == ownPackage) return@mapNotNull null
                val pathAfterPackage = skillDirectory.substringAfter(sourcePackage)
                val allowed = pathAfterPackage.startsWith("/files/") ||
                    pathAfterPackage.startsWith("/app_flutter/skills/")
                if (!allowed) return@mapNotNull null
                sourcePackage to skillDirectory
            }
            .groupBy({ it.first }, { it.second })
        val apps = grouped.map { (sourcePackage, directories) ->
            ExternalSkillApp(
                packageName = sourcePackage,
                appLabel = appLabel(context, sourcePackage),
                skillDirectories = directories.distinct().sorted(),
            )
        }.sortedBy { it.appLabel.lowercase() }
        if (apps.isEmpty()) {
            return@withContext ExternalSkillScanOutcome.NoApps(
                buildString {
                    append("exit=").append(output.exitCode)
                    append(" root=").append(RootAccess.isGranted)
                    append(" su=").append(RootShell.suPath() ?: "none")
                    append(" stdout=").append(output.stdout.lineSequence().count { it.isNotBlank() })
                    output.stderr.trim().take(200).takeIf(String::isNotBlank)?.let {
                        append(" stderr=").append(it)
                    }
                },
            )
        }
        ExternalSkillScanOutcome.Success(apps)
    }

    suspend fun import(
        context: Context,
        packageName: String,
    ): Result<ExternalSkillImportResult> = withContext(Dispatchers.IO) {
        if (!RootAccess.isGranted) {
            return@withContext Result.failure(IllegalStateException("root required"))
        }
        val cleanPackage = packageName.trim()
        if (!PACKAGE_PATTERN.matches(cleanPackage)) {
            return@withContext Result.failure(IllegalArgumentException("invalid package name"))
        }
        val scanOutcome = scan(context, cleanPackage)
        val app = (scanOutcome as? ExternalSkillScanOutcome.Success)?.apps
            ?.firstOrNull { it.packageName == cleanPackage }
            ?: return@withContext Result.failure(IllegalStateException("no skills found"))
        val skillsRoot = SkillRuntime.skillsRoot(context)
        if (!skillsRoot.exists() && !skillsRoot.mkdirs()) {
            return@withContext Result.failure(IllegalStateException("skills directory unavailable"))
        }
        val imported = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        app.skillDirectories.forEach { sourceDirectory ->
            val directoryName = File(sourceDirectory).name
            if (!isSafeSkillDirectoryName(directoryName)) {
                skipped += directoryName
                return@forEach
            }
            val targetDirectory = File(skillsRoot, directoryName)
            if (targetDirectory.exists()) {
                skipped += directoryName
                return@forEach
            }
            val copied = copySkillDirectory(sourceDirectory, targetDirectory)
            if (copied) imported += directoryName else skipped += directoryName
        }
        Result.success(ExternalSkillImportResult(imported, skipped))
    }

    private fun copySkillDirectory(source: String, target: File): Boolean {
        val script = buildString {
            append("set -e; mkdir -p '").append(escape(target.absolutePath)).append("' && ")
            append("cp -rL '").append(escape(source)).append("/.' '")
            append(escape(target.absolutePath)).append("/' && ")
            append("chown -R ").append(android.os.Process.myUid()).append(':')
            append(android.os.Process.myUid()).append(" '").append(escape(target.absolutePath)).append("'; ")
            append("restorecon -R '").append(escape(target.absolutePath)).append("' 2>/dev/null || true")
        }
        val process = RootShell.start(
            initMountNamespaceLauncher(script),
            redirectErrorStream = true,
        ) ?: return false
        val output = StringBuilder()
        val reader = thread(isDaemon = true, name = "eta2-skill-import") {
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
        return try {
            val finished = process.waitFor(IMPORT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val success = finished &&
                process.exitValue() == 0 &&
                File(target, "SKILL.md").isFile
            if (!success) {
                runCatching {
                    RootShell.start(
                        "rm -rf '${escape(target.absolutePath)}'",
                        redirectErrorStream = true,
                    )?.waitFor(10, TimeUnit.SECONDS)
                }
            }
            success
        } finally {
            runCatching { process.destroy() }
            reader.join(1_000)
        }
    }

    private fun appLabel(context: Context, packageName: String): String = runCatching {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info).toString()
    }.getOrNull()?.takeIf(String::isNotBlank) ?: packageName

    private fun isSafeSkillDirectoryName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." &&
            '/' !in name && '\\' !in name && name.none(Char::isISOControl)

    /**
     * 用 glob 直接枚举各应用的已知 Skills 目录，不依赖 find 参数兼容性，
     * 也避免遍历 rootfs 里成千上万个无关文件导致超时。
     */
    private fun buildSkillScanCommand(packageName: String?): String {
        val patterns = listOf(
            "files/skills/*/SKILL.md",
            "files/skills/*/*/SKILL.md",
            "files/aicode/skills/*/SKILL.md",
            "files/aicode/projects/*/.aicode/skills/*/SKILL.md",
            "files/AiVerse/skills/*/SKILL.md",
            "files/aiverse/skills/*/SKILL.md",
            "files/aiverse/projects/*/.aiverse/skills/*/SKILL.md",
            "files/rootfs/root/.aicode/skills/*/SKILL.md",
            "files/rootfs/root/.aiverse/skills/*/SKILL.md",
            "files/rootfs/root/.dsh/skills/*/SKILL.md",
            "files/rootfs/root/.claude/skills/*/SKILL.md",
            "files/rootfs/root/.agents/skills/*/SKILL.md",
            "files/rootfs/root/.config/opencode/skills/*/SKILL.md",
            "files/rootfs/home/*/.claude/skills/*/SKILL.md",
            "files/rootfs/home/*/.agents/skills/*/SKILL.md",
            "files/rootfs/home/*/.config/opencode/skills/*/SKILL.md",
            "files/rootfs_*/root/.aicode/skills/*/SKILL.md",
            "files/rootfs_*/root/.aiverse/skills/*/SKILL.md",
            "files/rootfs_*/root/.dsh/skills/*/SKILL.md",
            "files/runtime/rootfs/root/.aicode/skills/*/SKILL.md",
            "files/runtime/rootfs/root/.aiverse/skills/*/SKILL.md",
            "files/runtime/rootfs/root/.dsh/skills/*/SKILL.md",
            "files/runtime/rootfs/root/workspace/*/.dsh/skills/*/SKILL.md",
            "files/runtime/rootfs/root/.claude/skills/*/SKILL.md",
            "files/runtime/rootfs/root/.agents/skills/*/SKILL.md",
            // Kelivo / Termux 等衍生应用
            "app_flutter/skills/*/SKILL.md",
            "files/home/.claude/skills/*/SKILL.md",
            "files/home/.agents/skills/*/SKILL.md",
            "files/home/.config/opencode/skills/*/SKILL.md",
            "files/.claude/skills/*/SKILL.md",
            "files/.agents/skills/*/SKILL.md",
            "files/.config/opencode/skills/*/SKILL.md",
            "files/opencode/skills/*/SKILL.md",
            "files/cursor/skills/*/SKILL.md",
            "files/kilo/skills/*/SKILL.md",
            "files/roo/skills/*/SKILL.md",
            "files/codex/skills/*/SKILL.md",
            "files/zcode/skills/*/SKILL.md",
            "files/trae/skills/*/SKILL.md",
        )
        val globs = ExternalDataPaths.rootsFor(packageName).flatMap { root ->
            patterns.map { pattern -> "$root/$pattern" }
        }.joinToString(" ")
        // 末尾 true 保证「没有任何匹配」时退出码仍为 0，避免被误判为 Root/执行失败。
        return "for f in $globs; do [ -f \"\$f\" ] && echo \"\$f\"; done; true"
    }

    private fun escape(value: String): String = value.replace("'", "'\\''")
}
