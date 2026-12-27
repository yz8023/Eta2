package io.github.mangi.eta.agent.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationKnowledgeGraphTest {
    @Test
    fun syncBuildsConversationNodesAndSequentialLinksLocally() {
        val graph = ConversationKnowledgeGraphBuilder.build(
            listOf(
                source("m1", ConversationGraphSourceKind.USER, "帮我保留首页和我的，删除广告。", 0),
                source("m2", ConversationGraphSourceKind.ASSISTANT, "已确认应保留首页与个人中心，并仅隐藏营销卡片。", 1),
                source("m3", ConversationGraphSourceKind.USER, "记住我希望以后默认使用 DexKit 适配。", 2),
                source("m4", ConversationGraphSourceKind.EXPERIENCE, "terminal: DexKit 目标签名不唯一，已增加参数校验。", 3),
            ),
            syncedAtMillis = 123L,
        )

        assertEquals(4, graph.nodes.size)
        assertEquals(ConversationKnowledgeCategory.REQUIREMENT, graph.nodes[0].category)
        assertEquals(ConversationKnowledgeCategory.CONCLUSION, graph.nodes[1].category)
        assertEquals(ConversationKnowledgeCategory.MEMORY, graph.nodes[2].category)
        assertEquals(ConversationKnowledgeCategory.EXPERIENCE, graph.nodes[3].category)
        assertEquals(3, graph.edges.size)
        assertEquals(123L, graph.syncedAtMillis)
    }

    @Test
    fun selectedContextContainsOnlyChosenNodesAndIsBounded() {
        val graph = ConversationKnowledgeGraphBuilder.build(
            listOf(
                source("request", ConversationGraphSourceKind.USER, "修复底栏广告过滤。", 0),
                source("result", ConversationGraphSourceKind.ASSISTANT, "过滤已修复并通过验证。", 1),
            ),
        )

        val context = ConversationKnowledgeGraphBuilder.selectedContext(
            graph = graph,
            selectedNodeIds = setOf(graph.nodes.last().id),
            maxChars = 500,
        )

        assertTrue(context.contains("经验"))
        assertTrue(context.contains("过滤已修复"))
        assertFalse(context.contains("修复底栏广告过滤"))
        assertTrue(context.length <= 500)
        assertTrue(ConversationKnowledgeGraphBuilder.selectedContext(graph, emptySet()).isEmpty())
    }

    @Test
    fun graphKeepsOnlyTheMostRecentBoundedNodeWindow() {
        val messages = (0 until ConversationKnowledgeGraphBuilder.MAX_NODES + 10).map { index ->
            ConversationGraphSourceMessage(
                id = "message-$index",
                kind = ConversationGraphSourceKind.USER,
                content = "事项 $index",
                order = index,
            )
        }

        val graph = ConversationKnowledgeGraphBuilder.build(messages)

        assertEquals(ConversationKnowledgeGraphBuilder.MAX_NODES, graph.nodes.size)
        assertEquals(10, graph.omittedNodeCount)
        assertEquals("message-10", graph.nodes.first().messageId)
        assertEquals("message-89", graph.nodes.last().messageId)
    }

    @Test
    fun graphCodecRoundTripsAndRejectsCorruptOrOversizedData() {
        val graph = ConversationKnowledgeGraphBuilder.build(
            listOf(source("m1", ConversationGraphSourceKind.USER, "保留首页和我的。", 0)),
            syncedAtMillis = 456L,
        )

        val decoded = ConversationKnowledgeGraphCodec.decode(ConversationKnowledgeGraphCodec.encode(graph))

        assertNotNull(decoded)
        assertEquals(graph, decoded)
        assertNull(ConversationKnowledgeGraphCodec.decode("{bad json"))
        assertNull(ConversationKnowledgeGraphCodec.decode("x".repeat(1_000_001)))
    }

    private fun source(
        id: String,
        kind: ConversationGraphSourceKind,
        content: String,
        order: Int,
    ) = ConversationGraphSourceMessage(id = id, kind = kind, content = content, order = order)
}
