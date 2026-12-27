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
        return "为已选应用 $packageName 生成独立界面精简 LSPosed 模块。只读分析所附 APK；隐藏广告/推荐/开屏推广，保留导航、个人信息、登录、订单/支付与安全，不改原 APK。用 libxposed API 102（compileOnly io.github.libxposed:api:$LIBXPOSED_API_VERSION），默认接入 DexKit $DEXKIT_VERSION；用 DexKitBridge + MethodMatcher 组合类/参数/返回值/字符串特征，singleOrNull 后复核完整签名；缓存绑定目标 DEX 内容，更新即失效。未命中/歧义时保持原界面，并保留当前版本签名回退；仅回退到已实测签名。禁止旧 API 82。自动跑单测、Release 构建、元数据/作用域/DexKit ABI/签名检查；只有目标包已在 LSPosed 启用并实测效果才报告功能测试通过，否则标未验证。交付源码、APK、测试报告。"
    }
}
