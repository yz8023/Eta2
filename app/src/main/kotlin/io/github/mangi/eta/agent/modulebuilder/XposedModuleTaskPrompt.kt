package io.github.mangi.eta.agent.modulebuilder

import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind

/** One-click task brief; the APK itself is attached through Eta's normal app-reference flow. */
internal object XposedModuleTaskPrompt {
    const val BUILTIN_SKILL_ID = "xposed-module-builder"
    const val LIBXPOSED_API_VERSION = "102.0.0"

    private val packageNamePattern = Regex(
        "[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+",
    )

    fun build(target: AgentFileReference): String {
        require(target.kind == AgentFileReferenceKind.App) { "目标必须是已安装应用" }
        val packageName = target.packageName
            ?.takeIf(packageNamePattern::matches)
            ?: throw IllegalArgumentException("目标应用包名无效")
        return "为已选应用 $packageName 生成独立的界面精简 LSPosed 模块。先只读分析所附安装包，按证据隐藏广告、推荐和开屏推广；保留核心导航、个人信息、登录、订单/支付及安全功能，不修改原 APK。使用现代 libxposed API 102（compileOnly io.github.libxposed:api:$LIBXPOSED_API_VERSION），禁止旧 API 82；DexKit 仅在静态定位不足时引入。自动运行单测、Release 构建、模块元数据/作用域/签名检查；只有目标包已在 LSPosed 启用并实测效果才报告功能测试通过，否则标明未验证。交付源码、APK 和测试报告。"
    }
}
