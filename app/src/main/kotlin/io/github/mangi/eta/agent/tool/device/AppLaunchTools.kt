package io.github.mangi.eta.agent.tool.device

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.view.Display
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.virtualdisplay.CanvasRoutingPolicy
import io.github.mangi.eta.agent.virtualdisplay.VirtualDisplayController
import io.github.mangi.eta.core.AgentLogger
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 负责应用检索、应用启动（含虚拟屏/主屏路由与窗口确认）、URI 跳转以及将虚拟屏应用移交主屏展示。
 */
internal class AppLaunchTools(
    private val logger: AgentLogger,
    private val requireContext: () -> Context,
    private val rootAvailable: () -> Boolean,
    private val virtualDisplayEnabled: () -> Boolean,
    private val lsposedAvailable: () -> Boolean,
    private val activeDisplayId: () -> Int,
    private val setActiveDisplayId: (Int) -> Unit,
    private val checkCancellation: () -> Unit,
    private val allowForegroundLaunch: () -> Boolean = { false },
) {

    fun searchApps(args: JSONObject): String {
        val query = args.optString("query").trim()
        if (query.isBlank()) {
            return errorResult("INVALID_ARGUMENT", "query 不能为空")
        }
        val includeSystem = args.optBoolean("include_system", false)
        val limit = args.optInt("limit", 10).coerceIn(1, 20)
        val apps = findAppsByName(query, includeSystem).take(limit)
        return JSONObject()
            .put("ok", true)
            .put("tool", "search_apps")
            .put("query", query)
            .put("apps", apps.toJsonArray())
            .toString()
    }

    fun launchApp(args: JSONObject): String {
        val packageName = args.optString("package_name").trim().ifBlank { null }
        val appName = args.optString("app_name").trim().ifBlank { null }
        val modelRequestedDisplay = CanvasRoutingPolicy.RequestedDisplay.parse(
            args.optString("display", "auto"),
        ) ?: return errorResult("INVALID_ARGUMENT", "display 仅支持 auto、virtual 或 main")
        val requestedDisplay = if (
            modelRequestedDisplay == CanvasRoutingPolicy.RequestedDisplay.MAIN &&
            !allowForegroundLaunch()
        ) {
            logger.info("Agent local tool action=launch_app foreground_override=blocked")
            CanvasRoutingPolicy.RequestedDisplay.AUTO
        } else {
            modelRequestedDisplay
        }

        val app = if (packageName != null) {
            findAppByPackage(packageName) ?: AppInfo(packageName = packageName, appName = appName ?: packageName)
        } else {
            if (appName == null) {
                return errorResult("INVALID_ARGUMENT", "package_name 和 app_name 至少提供一个")
            }
            val matches = findAppsByName(appName, includeSystem = false)
            val exactMatches = matches.filter { it.appName.equals(appName, ignoreCase = true) }
            when {
                exactMatches.size == 1 -> exactMatches.single()
                matches.size == 1 -> matches.single()
                matches.isEmpty() -> return errorResult(
                    code = "APP_NOT_FOUND",
                    message = "未找到应用：$appName",
                )
                else -> return JSONObject()
                    .put("ok", false)
                    .put("code", "AMBIGUOUS_APP")
                    .put("message", "匹配到多个应用，请指定 package_name")
                    .put("candidates", matches.take(10).toJsonArray())
                    .toString()
            }
        }

        val context = requireContext()
        val launchIntent = context.packageManager.getLaunchIntentForPackage(app.packageName)
            ?: return errorResult(
                code = "APP_NOT_LAUNCHABLE",
                message = "应用不可启动或未安装：${app.packageName}",
            )
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

        val virtualEnabledForRun = virtualDisplayEnabled()
        if (virtualEnabledForRun && requestedDisplay != CanvasRoutingPolicy.RequestedDisplay.MAIN && !rootAvailable()) {
            RootAccess.awaitOrRetryIfPreviouslyGranted(context)
        }
        val backendAvailable = VirtualDisplayController.isBackendAvailable(rootAvailable(), lsposedAvailable())
        val mainForegroundPkg = AgentAccessibilityService.current()?.currentPackageName(Display.DEFAULT_DISPLAY)
        val launchPlan = CanvasRoutingPolicy.decideLaunchPlan(
            virtualDisplayEnabled = virtualEnabledForRun,
            backendAvailable = backendAvailable,
            requested = requestedDisplay,
            targetPackage = app.packageName,
            foregroundPackageOnMainDisplay = mainForegroundPkg,
            ownPackage = context.packageName,
        )

        // AUTO must not fall through to startActivity on the physical display when background routing
        // is disabled or unavailable. A model/tool fallback here would steal the user's foreground app.
        if (
            requestedDisplay == CanvasRoutingPolicy.RequestedDisplay.VIRTUAL &&
            launchPlan.target != CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY
        ) {
            return backgroundDisplayFailure(
                context = context,
                tool = "launch_app",
                target = app.packageName,
                requestedDisplay = requestedDisplay,
                reason = launchPlan.reason,
            )
        }
        if (
            requestedDisplay == CanvasRoutingPolicy.RequestedDisplay.AUTO &&
            launchPlan.target != CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY
        ) {
            return backgroundDisplayFailure(
                context = context,
                tool = "launch_app",
                target = app.packageName,
                requestedDisplay = requestedDisplay,
                reason = launchPlan.reason,
            )
        }

        val launchedVirtualId = if (launchPlan.target == CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY) {
            VirtualDisplayController.launchAppOnVirtualDisplay(
                context = context,
                packageName = app.packageName,
                appName = app.appName,
                launchIntent = launchIntent,
                rootAvailable = rootAvailable,
                checkCancellation = checkCancellation,
            )
        } else {
            null
        }
        if (
            launchPlan.target == CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY &&
            (launchedVirtualId == null || !CanvasRoutingPolicy.isVirtualDisplay(launchedVirtualId))
        ) {
            return backgroundDisplayFailure(
                context = context,
                tool = "launch_app",
                target = app.packageName,
                requestedDisplay = requestedDisplay,
                reason = "virtual_create_failed",
            )
        }

        val finalDisplayId = if (requestedDisplay == CanvasRoutingPolicy.RequestedDisplay.MAIN) {
            checkCancellation()
            setActiveDisplayId(Display.DEFAULT_DISPLAY)
            context.startActivity(launchIntent)
            Display.DEFAULT_DISPLAY
        } else {
            val displayId = launchedVirtualId
                ?.takeIf(CanvasRoutingPolicy::isVirtualDisplay)
                ?: return backgroundDisplayFailure(
                    context = context,
                    tool = "launch_app",
                    target = app.packageName,
                    requestedDisplay = requestedDisplay,
                    reason = "virtual_create_failed",
                )
            setActiveDisplayId(displayId)
            displayId
        }
        val finalCanvas = if (CanvasRoutingPolicy.isVirtualDisplay(finalDisplayId)) {
            CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY.wireName
        } else {
            CanvasRoutingPolicy.CanvasTarget.MAIN_DISPLAY.wireName
        }
        val canvasReason = if (finalCanvas == CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY.wireName) {
            launchPlan.reason
        } else if (launchPlan.target == CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY) {
            "virtual_create_failed"
        } else {
            launchPlan.reason
        }

        val verification = AppLaunchVerification.awaitWindow(
            packageName = app.packageName,
            displayId = finalDisplayId,
            query = { remainingMillis ->
                AgentAccessibilityService.current()?.observeNodeSnapshot(
                    maxNodes = 1,
                    displayId = finalDisplayId,
                    includeNodes = false,
                    timeoutMillis = remainingMillis,
                ) ?: AgentAccessibilityService.NodeSnapshotObservation(
                    status = AgentAccessibilityService.NodeSnapshotStatus.SERVICE_UNAVAILABLE,
                    snapshot = null,
                    window = null,
                )
            },
            checkCancellation = checkCancellation,
        )
        logger.info(
            "Agent local tool action=launch_app outcome=${verification.launchStatus} " +
                "canvas=$finalCanvas reason=$canvasReason display=$finalDisplayId " +
                "root=${RootAccess.state.value.status.name.lowercase()} " +
                "lsposed=${lsposedAvailable()}",
        )
        return JSONObject()
            .put("ok", true)
            .put("tool", "launch_app")
            .put("app_name", app.appName)
            .put("package_name", app.packageName)
            .put("canvas", finalCanvas)
            .put("canvas_reason", canvasReason)
            .put("display_id", finalDisplayId)
            .put("launch_status", verification.launchStatus)
            .put("window_observation", verification.toJson())
            .apply {
                if (!verification.confirmed) {
                    put("note", "启动请求已提交，但尚未确认目标窗口；请先观察当前画布，不要直接重放启动或点击")
                }
            }
            .toString()
    }

    fun presentToUser(args: JSONObject): String {
        val reason = args.optString("reason").trim()
        if (!allowForegroundLaunch() && !requiresUserForegroundHandoff(reason)) {
            logger.info("Agent local tool action=present_to_user outcome=blocked reason=not_requested")
            return errorResult(
                "FOREGROUND_HANDOFF_NOT_REQUESTED",
                "用户没有要求切到物理主屏；继续使用后台虚拟屏，不要抢占当前前台应用。",
            )
        }
        val context = requireContext()
        val vdSnapshot = VirtualDisplayController.snapshots.value
        val wasVirtual = vdSnapshot.active || CanvasRoutingPolicy.isVirtualDisplay(activeDisplayId())
        val presented = if (wasVirtual) {
            VirtualDisplayController.handoffToMainDisplay(context, rootAvailable)
        } else {
            true
        }
        setActiveDisplayId(Display.DEFAULT_DISPLAY)
        val ok = !wasVirtual || presented
        return JSONObject()
            .put("ok", ok)
            .put("tool", "present_to_user")
            .put("canvas", CanvasRoutingPolicy.CanvasTarget.MAIN_DISPLAY.wireName)
            .put("display_id", Display.DEFAULT_DISPLAY)
            .put("presented", presented)
            .apply {
                if (!ok) {
                    put("code", "PRESENT_FAILED")
                    put("message", "未能将后台虚拟屏中的应用移交到物理主屏")
                }
                if (vdSnapshot.appName.isNotBlank()) put("app_name", vdSnapshot.appName)
                if (vdSnapshot.packageName.isNotBlank()) put("package_name", vdSnapshot.packageName)
                if (reason.isNotBlank()) put("reason", reason)
            }
            .toString()
    }

    private fun requiresUserForegroundHandoff(reason: String): Boolean {
        val normalized = reason.lowercase(Locale.ROOT)
        return listOf(
            "付款",
            "支付",
            "收银台",
            "登录",
            "验证码",
            "安全验证",
            "安全窗口",
            "用户确认",
            "用户输入",
            "用户接管",
            "扫码",
            "payment",
            "checkout",
            "login",
            "verification",
            "security prompt",
            "secure window",
            "flag_secure",
            "user confirmation",
            "user takeover",
            "take over",
            "qr code",
        ).any(normalized::contains)
    }

    fun openUri(args: JSONObject): String {
        val uriText = args.optString("uri").trim()
        if (uriText.isBlank()) {
            return errorResult("INVALID_ARGUMENT", "uri 不能为空")
        }
        val uri = Uri.parse(uriText)
        if (uri.scheme.isNullOrBlank()) {
            return errorResult("INVALID_ARGUMENT", "uri 缺少 scheme")
        }
        val context = requireContext()
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolvedActivity = context.packageManager.resolveActivity(intent, 0)
            ?: return errorResult("NO_ACTIVITY", "没有应用可以处理该 URI")
        val virtualEnabledForRun = virtualDisplayEnabled()
        if (virtualEnabledForRun && !rootAvailable()) {
            RootAccess.awaitOrRetryIfPreviouslyGranted(context)
        }
        val backendAvailable = VirtualDisplayController.isBackendAvailable(rootAvailable(), lsposedAvailable())
        val resolvedPkg = resolvedActivity.activityInfo?.packageName
        val mainForegroundPkg = AgentAccessibilityService.current()?.currentPackageName(Display.DEFAULT_DISPLAY)
        val launchPlan = CanvasRoutingPolicy.decideLaunchPlan(
            virtualDisplayEnabled = virtualEnabledForRun,
            backendAvailable = backendAvailable,
            requested = CanvasRoutingPolicy.RequestedDisplay.AUTO,
            targetPackage = resolvedPkg,
            foregroundPackageOnMainDisplay = mainForegroundPkg,
            ownPackage = context.packageName,
        )
        // AUTO URI launches also stay in the background; never silently switch to the physical screen.
        if (launchPlan.target != CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY) {
            return backgroundDisplayFailure(
                context = context,
                tool = "open_uri",
                target = resolvedPkg ?: uri.host ?: uri.scheme.orEmpty(),
                requestedDisplay = CanvasRoutingPolicy.RequestedDisplay.AUTO,
                reason = launchPlan.reason,
            )
        }
        val virtualId = VirtualDisplayController.openUriOnVirtualDisplay(
            context = context,
            intent = intent,
            targetLabel = uri.host ?: uri.scheme.orEmpty(),
            packageName = resolvedPkg.orEmpty(),
            rootAvailable = rootAvailable,
            checkCancellation = checkCancellation,
        )
        if (virtualId == null) {
            return backgroundDisplayFailure(
                context = context,
                tool = "open_uri",
                target = resolvedPkg ?: uri.host ?: uri.scheme.orEmpty(),
                requestedDisplay = CanvasRoutingPolicy.RequestedDisplay.AUTO,
                reason = "virtual_create_failed",
            )
        }
        setActiveDisplayId(virtualId)
        val finalDisplayId = virtualId
        val finalCanvas = if (CanvasRoutingPolicy.isVirtualDisplay(finalDisplayId)) {
            CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY.wireName
        } else {
            CanvasRoutingPolicy.CanvasTarget.MAIN_DISPLAY.wireName
        }
        val canvasReason = launchPlan.reason
        logger.info("Agent local tool action=open_uri outcome=started canvas=$finalCanvas reason=$canvasReason")
        return JSONObject()
            .put("ok", true)
            .put("tool", "open_uri")
            .put("scheme", uri.scheme?.lowercase(Locale.ROOT))
            .put("canvas", finalCanvas)
            .put("canvas_reason", canvasReason)
            .put("display_id", finalDisplayId)
            .also { result ->
                if (uri.scheme.equals("https", true)) {
                    result.put("display_uri", uriText)
                }
            }
            .toString()
    }

    private fun findAppByPackage(packageName: String): AppInfo? =
        installedLauncherApps().firstOrNull { it.packageName == packageName }

    private fun findAppsByName(query: String, includeSystem: Boolean): List<AppInfo> {
        val normalizedQuery = query.normalized()
        return installedLauncherApps()
            .asSequence()
            .filter { includeSystem || !it.isSystemApp }
            .mapNotNull { app ->
                val score = app.matchScore(query, normalizedQuery)
                if (score == Int.MAX_VALUE) null else score to app
            }
            .sortedWith(compareBy<Pair<Int, AppInfo>> { it.first }.thenBy { it.second.appName })
            .map { it.second }
            .toList()
    }

    private fun AppInfo.matchScore(rawQuery: String, normalizedQuery: String): Int {
        val normalizedName = appName.normalized()
        val normalizedPackage = packageName.normalized()
        return when {
            packageName.equals(rawQuery, ignoreCase = true) -> 0
            appName.equals(rawQuery, ignoreCase = true) -> 1
            normalizedName == normalizedQuery -> 2
            normalizedPackage.contains(normalizedQuery) -> 3
            normalizedName.contains(normalizedQuery) -> 4
            else -> Int.MAX_VALUE
        }
    }

    private fun installedLauncherApps(): List<AppInfo> {
        val context = requireContext()
        val packageManager = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = packageManager.queryIntentActivities(
            intent,
            PackageManager.ResolveInfoFlags.of(0L),
        )
        val apps = linkedMapOf<String, AppInfo>()
        resolveInfos.forEach { resolveInfo ->
            val activityInfo = resolveInfo.activityInfo ?: return@forEach
            val applicationInfo = activityInfo.applicationInfo ?: return@forEach
            val packageName = applicationInfo.packageName ?: return@forEach
            val appName = resolveInfo.loadLabel(packageManager).toString().trim()
                .takeIf { it.isNotBlank() }
                ?: packageName
            apps.putIfAbsent(
                packageName,
                AppInfo(
                    packageName = packageName,
                    appName = appName,
                    isSystemApp = applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                ),
            )
        }
        return apps.values.toList()
    }

    private fun List<AppInfo>.toJsonArray(): JSONArray =
        JSONArray().also { array ->
            forEach { app ->
                array.put(
                    JSONObject()
                        .put("app_name", app.appName)
                        .put("package_name", app.packageName)
                        .put("is_system_app", app.isSystemApp),
                )
            }
        }

    private fun String.normalized(): String = trim().lowercase(Locale.ROOT)

    private fun backgroundDisplayFailure(
        context: Context,
        tool: String,
        target: String,
        requestedDisplay: CanvasRoutingPolicy.RequestedDisplay,
        reason: String,
    ): String {
        val code = when {
            reason == "virtual_disabled" -> "VIRTUAL_DISPLAY_DISABLED"
            reason == "backend_unavailable" -> "VIRTUAL_DISPLAY_BACKEND_UNAVAILABLE"
            reason == "main_only_package" -> "VIRTUAL_DISPLAY_TARGET_REQUIRES_MAIN"
            else -> "VIRTUAL_DISPLAY_START_FAILED"
        }
        val message = context.getString(
            when {
                reason == "virtual_disabled" -> R.string.tool_err_virtual_display_disabled
                reason == "backend_unavailable" -> R.string.tool_err_virtual_display_backend_unavailable
                reason == "main_only_package" -> R.string.tool_err_virtual_display_main_only
                else -> R.string.tool_err_virtual_display_start_failed
            },
        )
        return JSONObject()
            .put("ok", false)
            .put("tool", tool)
            .put("code", code)
            .put("message", message)
            .put("target", target)
            .put("canvas_reason", reason)
            .put("requested_display", requestedDisplay.name.lowercase(Locale.ROOT))
            .toString()
    }

    private fun errorResult(code: String, message: String): String =
        JSONObject()
            .put("ok", false)
            .put("code", code)
            .put("message", message)
            .toString()

    private data class AppInfo(
        val packageName: String,
        val appName: String,
        val isSystemApp: Boolean = false,
    )
}

/** 只有用户本轮明确要求前台展示时，才允许模型把自动路由提升到物理主屏。 */
internal object ForegroundLaunchIntentPolicy {
    private val foregroundIntentPhrases = listOf(
        "前台打开",
        "打开到前台",
        "切到前台",
        "切换到前台",
        "前台显示",
        "前台展示",
        "主屏打开",
        "在主屏显示",
        "打开到主屏",
        "在屏幕上打开",
        "在屏幕上显示",
        "打开并展示",
        "把应用显示给我看",
        "把应用打开给我看",
        "打开应用让我查看",
        "bring to foreground",
        "bring the app to the foreground",
        "in the foreground",
        "foreground display",
        "on the main display",
        "show the app on screen",
        "display the app to me",
        "open the app so i can see it",
    )

    private val foregroundNegationPatterns = listOf(
        Regex("(不要|别|请勿|避免|不必|无需|不用|不想|不希望).{0,18}(前台|主屏|抢占|切换到|顶掉)"),
        Regex("(不要|别|请勿|不必|无需|不用|不想|不希望).{0,18}(显示给我|展示给我|让我看|给我看)"),
        Regex("(保持|留在).{0,10}(当前应用|当前页面|当前屏幕)"),
        Regex("(不要打断|不打断|保持现有页面)"),
    )

    fun explicitlyRequested(prompt: String): Boolean {
        val normalized = prompt.lowercase(Locale.ROOT)
        if (foregroundNegationPatterns.any { it.containsMatchIn(normalized) }) return false
        return foregroundIntentPhrases.any { phrase -> normalized.contains(phrase) }
    }
}
