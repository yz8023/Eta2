package io.github.mangi.eta.agent.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationKnowledgeGraphTest {
    @Test
    fun syncBuildsTopicNodesAndEvidenceTaggedRelationshipsLocally() {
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
        assertEquals(2, graph.edges.size)
        val homeRelation = graph.edges.single {
            it.fromId == "conversation/m1" && it.toId == "conversation/m2"
        }
        assertEquals(ConversationKnowledgeEdgeProvenance.INFERRED, homeRelation.provenance)
        assertEquals("主题相近", homeRelation.relation)
        assertTrue(homeRelation.evidence.any { it.contains("首页") })
        val dexKitRelation = graph.edges.single { "DexKit" in it.evidence }
        assertEquals(ConversationKnowledgeEdgeProvenance.EXTRACTED, dexKitRelation.provenance)
        assertEquals("共同提及", dexKitRelation.relation)
        assertEquals(123L, graph.syncedAtMillis)
    }

    @Test
    fun explicitWikiReferenceBuildsDirectedExtractedRelationship() {
        val graph = ConversationKnowledgeGraphBuilder.build(
            listOf(
                source("source", ConversationGraphSourceKind.USER, "这个需求引用 [[会话压缩]] 的结论。", 0),
                source("target", ConversationGraphSourceKind.ASSISTANT, "会话压缩保留当前任务。", 1),
            ),
        )

        val edge = graph.edges.single()
        assertEquals("conversation/source", edge.fromId)
        assertEquals("conversation/target", edge.toId)
        assertEquals("显式引用", edge.relation)
        assertEquals(ConversationKnowledgeEdgeProvenance.EXTRACTED, edge.provenance)
        assertTrue(edge.directed)
    }

    @Test
    fun explicitCorrectionKeepsSourceAndCreatesOnlyAnInferredDirectedEdge() {
        val graph = ConversationKnowledgeGraphBuilder.build(
            listOf(
                source("first", ConversationGraphSourceKind.USER, "Eta2 发布窗口是周五。", 20),
                source("correction", ConversationGraphSourceKind.USER, "更正：Eta2 发布窗口改到周一。", 21),
            ),
        )

        val corrected = graph.nodes.single { it.id == "conversation/correction" }
        assertEquals(ConversationKnowledgeCategory.CORRECTION, corrected.category)
        assertEquals(ConversationGraphSourceKind.USER, corrected.sourceKind)
        assertEquals(21, corrected.order)
        val edge = graph.edges.single { it.relation == "后续更正" }
        assertEquals("conversation/first", edge.fromId)
        assertEquals("conversation/correction", edge.toId)
        assertEquals(ConversationKnowledgeEdgeProvenance.INFERRED, edge.provenance)
        assertTrue(edge.directed)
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
    fun graphExtractionBoundsConversationInputBeforeBuildingTheGraph() {
        val messages = (0..ConversationKnowledgeGraphBuilder.MAX_SOURCE_MESSAGES).map { index ->
            source("bounded-$index", ConversationGraphSourceKind.USER, "事项编号 $index", index)
        }

        val graph = ConversationKnowledgeGraphBuilder.build(messages)

        assertEquals(ConversationKnowledgeGraphBuilder.MAX_SOURCE_MESSAGES, graph.sourceMessageCount)
        assertEquals(1, graph.omittedSourceMessageCount)
        assertEquals(ConversationKnowledgeGraphBuilder.MAX_NODES, graph.nodes.size)
        assertEquals(
            "bounded-${ConversationKnowledgeGraphBuilder.MAX_SOURCE_MESSAGES - ConversationKnowledgeGraphBuilder.MAX_NODES + 1}",
            graph.nodes.first().messageId,
        )
        assertEquals("bounded-${ConversationKnowledgeGraphBuilder.MAX_SOURCE_MESSAGES}", graph.nodes.last().messageId)
        assertEquals(
            ConversationKnowledgeGraphBuilder.MAX_SOURCE_MESSAGES - ConversationKnowledgeGraphBuilder.MAX_NODES,
            graph.omittedNodeCount,
        )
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

    @Test
    fun legacyV1GraphLoadsWithoutInventedSequentialEdgesAndRequiresRefresh() {
        val legacy = """{"version":1,"sourceMessageCount":2,"nodes":[
            {"id":"conversation/a","category":"requirement","title":"A","body":"A","messageId":"a","order":0},
            {"id":"conversation/b","category":"conclusion","title":"B","body":"B","messageId":"b","order":1}
        ],"edges":[{"fromId":"conversation/a","toId":"conversation/b"}]}"""

        val decoded = ConversationKnowledgeGraphCodec.decode(legacy)

        assertNotNull(decoded)
        assertEquals(1, decoded!!.schemaVersion)
        assertTrue(decoded.edges.isEmpty())
    }

    private fun source(
        id: String,
        kind: ConversationGraphSourceKind,
        content: String,
        order: Int,
    ) = ConversationGraphSourceMessage(id = id, kind = kind, content = content, order = order)
}
