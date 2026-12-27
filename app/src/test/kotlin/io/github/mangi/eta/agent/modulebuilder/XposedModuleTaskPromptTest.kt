package io.github.mangi.eta.agent.modulebuilder

import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XposedModuleTaskPromptTest {
    private val target = AgentFileReference(
        displayName = "Target app",
        absolutePath = "/data/app/example/base.apk",
        kind = AgentFileReferenceKind.App,
        packageName = "com.example.target",
    )

    @Test
    fun promptUsesApi102AndRequiresEvidenceForRuntimeSuccess() {
        val prompt = XposedModuleTaskPrompt.build(target)

        assertTrue(prompt.contains("com.example.target"))
        assertTrue(prompt.contains("io.github.libxposed:api:102.0.0"))
        assertTrue(prompt.contains("默认接入 DexKit ${XposedModuleTaskPrompt.DEXKIT_VERSION}"))
        assertTrue(prompt.contains("DexKitBridge + MethodMatcher"))
        assertTrue(prompt.contains("singleOrNull 后复核完整签名"))
        assertTrue(prompt.contains("缓存绑定目标 DEX 内容，更新即失效"))
        assertTrue(prompt.contains("未命中/歧义时保持原界面"))
        assertTrue(prompt.contains("保留当前版本签名回退"))
        assertTrue(prompt.contains("禁止旧 API 82"))
        assertFalse(prompt.contains("io.github.libxposed:api:82"))
        assertTrue(prompt.contains("只有目标包已在 LSPosed 启用并实测效果才报告功能测试通过"))
        assertTrue(prompt.contains("测试报告"))
        assertTrue(prompt.length <= 600)
    }

    @Test
    fun promptRejectsNonAppAndMalformedPackageReferences() {
        val nonApp = target.copy(kind = AgentFileReferenceKind.File)
        val malformedPackage = target.copy(packageName = "com..target")

        assertIllegalArgument { XposedModuleTaskPrompt.build(nonApp) }
        assertIllegalArgument { XposedModuleTaskPrompt.build(malformedPackage) }
    }

    private fun assertIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // Expected validation failure.
        }
    }
}
