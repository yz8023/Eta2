package io.github.mangi.eta.agent.modulebuilder

import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind

/** One-click task brief; the APK itself is attached through Eta's normal app-reference flow. */
internal object XposedModuleTaskPrompt {
    const val BUILTIN_SKILL_ID = "xposed-module-builder"
    const val LIBXPOSED_API_VERSION = "102.0.0"
    const val DEXKIT_VERSION = "2.3.1"

    private val packageNamePattern = Regex(
        "[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+",
    )

    fun build(target: AgentFileReference): String {
        require(target.kind == AgentFileReferenceKind.App) { "目标必须是已安装应用" }
        val packageName = target.packageName
            ?.takeIf(packageNamePattern::matches)
            ?: throw IllegalArgumentException("目标应用包名无效")
        return "为已选应用 $packageName 生成独立 LSPosed 精简模块。先检查可用源码/工程、APK、日志和本机工具/Skills；按目标实际页面与调用证据决定范围，不套固定页面清单。默认处理开屏广告和已确认的广告 SDK 初始化/加载；保留未要求删除的功能。按当前授权在 Workspace 自主分析、修改模块源码、构建和验证，不改写原 APK；常规技术路线自行择优。使用 libxposed API $LIBXPOSED_API_VERSION 与 DexKit $DEXKIT_VERSION；唯一命中并校验完整签名，按目标 DEX 使缓存失效，失败时保持原行为。勿绕过登录、支付、DRM 或受保护界面。自动做可运行测试、Release 构建和 API/作用域/ABI/签名检查；没有目标包实测证据就标明运行效果未验证。"
    }

    fun appendToDraft(existing: String, target: AgentFileReference): String {
        val prompt = build(target)
        val current = existing.trimEnd()
        return if (current.isBlank()) prompt else "$current\n\n$prompt"
    }
}
