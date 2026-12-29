package io.github.mangi.eta.agent.modulebuilder

import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XposedModuleTaskPromptTest {
    private val target = AgentFileReference(
        displayName = "Demo",
        absolutePath = "/data/app/demo/base.apk",
        kind = AgentFileReferenceKind.App,
        packageName = "example.demo",
    )

    @Test
    fun buildUsesTargetEvidenceAndDoesNotHardcodeAFeatureChecklist() {
        val prompt = XposedModuleTaskPrompt.build(target)

        assertTrue(prompt.contains("example.demo"))
        assertTrue(prompt.contains("按目标实际页面与调用证据决定范围"))
        assertTrue(prompt.contains("开屏广告"))
        assertTrue(prompt.contains("广告 SDK"))
        assertTrue(prompt.contains("libxposed API ${XposedModuleTaskPrompt.LIBXPOSED_API_VERSION}"))
        assertTrue(prompt.contains("DexKit ${XposedModuleTaskPrompt.DEXKIT_VERSION}"))
        assertFalse(prompt.contains("只读分析所附 APK"))
        assertFalse(prompt.contains("保留导航、个人信息、登录、订单"))
    }

    @Test
    fun appendToDraftPreservesUserTextAndLeavesAReadableSeparator() {
        val merged = XposedModuleTaskPrompt.appendToDraft("已有要求：只保留首页", target)

        assertTrue(merged.startsWith("已有要求：只保留首页\n\n"))
        assertTrue(merged.endsWith(XposedModuleTaskPrompt.build(target)))
        assertEquals(XposedModuleTaskPrompt.build(target), XposedModuleTaskPrompt.appendToDraft(" \n", target))
    }
}
