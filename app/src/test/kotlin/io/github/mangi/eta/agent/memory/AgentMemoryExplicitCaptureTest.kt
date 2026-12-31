package io.github.mangi.eta.agent.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentMemoryExplicitCaptureTest {
    @Test
    fun extractsStablePreferencesAndFixedPathsFromExplicitRequests() {
        assertEquals(
            "以后开发 Eta 时先检查回归台账",
            AgentMemoryExplicitCapture.extractPreference("记住：以后开发 Eta 时先检查回归台账。"),
        )
        assertEquals(
            "每次导出的文件放在 /sdcard/Download/Eta",
            AgentMemoryExplicitCapture.extractPreference("每次导出的文件放在 /sdcard/Download/Eta"),
        )
    }

    @Test
    fun ignoresOneOffAndSensitiveMemoryRequests() {
        assertNull(AgentMemoryExplicitCapture.extractPreference("记住这次的临时结果，明天就不用了"))
        assertNull(AgentMemoryExplicitCapture.extractPreference("以后把这个 API key 保存到记忆"))
        assertNull(AgentMemoryExplicitCapture.extractPreference("记住以后用 ghp_0123456789abcdefghijklmnop"))
        assertNull(AgentMemoryExplicitCapture.extractPreference("记住以后使用 github_pat_0123456789abcdefghijklmnop"))
        assertNull(AgentMemoryExplicitCapture.extractPreference("记住以后 password=synthetic-placeholder"))
        assertNull(AgentMemoryExplicitCapture.extractPreference("这次帮我打开设置"))
    }

    @Test
    fun mergePlacesPreferenceInCoreMemoryAndIsIdempotent() {
        val old = "# 项目\nEta2"
        val once = AgentMemoryExplicitCapture.mergeIntoCore(old, "以后保留固定下载目录")
        val twice = AgentMemoryExplicitCapture.mergeIntoCore(once, "以后保留固定下载目录")

        assertTrue(once.contains("# 核心记忆"))
        assertTrue(once.contains("- 用户明确要求：以后保留固定下载目录"))
        assertEquals(once, twice)
        assertTrue(once.contains("# 项目\nEta2"))
    }
}
