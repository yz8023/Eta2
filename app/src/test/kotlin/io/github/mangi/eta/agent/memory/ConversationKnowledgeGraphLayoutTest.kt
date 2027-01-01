package io.github.mangi.eta.agent.memory

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationKnowledgeGraphLayoutTest {
    @Test
    fun topicIslandsAreStableKeepEvidenceLinksNearAndStayInsideViewport() {
        val nodes = listOf(
            node("dex-a", "DexKit", 0),
            node("dex-b", "DexKit", 1),
            node("workspace-a", "Workspace", 2),
            node("workspace-b", "Workspace", 3),
            node("other", "", 4, ConversationKnowledgeCategory.CORRECTION),
        )
        val edges = listOf(
            ConversationKnowledgeEdge(
                fromId = "dex-a",
                toId = "dex-b",
                provenance = ConversationKnowledgeEdgeProvenance.EXTRACTED,
            ),
        )

        val first = ConversationKnowledgeGraphLayout.layout(
            nodes = nodes,
            edges = edges,
            width = 360f,
            height = 480f,
            nodeWidth = 32f,
            nodeHeight = 32f,
        )
        val second = ConversationKnowledgeGraphLayout.layout(
            nodes = nodes,
            edges = edges,
            width = 360f,
            height = 480f,
            nodeWidth = 32f,
            nodeHeight = 32f,
        )

        assertEquals(first, second)
        assertEquals(nodes.map { it.id }.toSet(), first.keys)
        assertEquals(first.getValue("dex-a").clusterId, first.getValue("dex-b").clusterId)
        assertEquals(first.getValue("workspace-a").clusterId, first.getValue("workspace-b").clusterId)
        assertNotEquals(first.getValue("dex-a").clusterId, first.getValue("workspace-a").clusterId)
        assertTrue(distance(first.getValue("dex-a"), first.getValue("dex-b")) < 180f)
        first.values.forEach { point ->
            assertTrue(point.x in 16f..344f)
            assertTrue(point.y in 16f..464f)
            assertTrue(point.clusterCenterX in 16f..344f)
            assertTrue(point.clusterCenterY in 16f..464f)
        }
    }

    @Test
    fun layoutHandlesViewportsSmallerThanTheNodeTouchTarget() {
        val positions = ConversationKnowledgeGraphLayout.layout(
            nodes = listOf(node("single", "one", 0)),
            width = 2f,
            height = 2f,
            nodeWidth = 48f,
            nodeHeight = 48f,
        )

        val point = positions.getValue("single")
        assertTrue(point.x in 0f..2f)
        assertTrue(point.y in 0f..2f)
    }

    private fun node(
        id: String,
        topic: String,
        order: Int,
        category: ConversationKnowledgeCategory = ConversationKnowledgeCategory.MEMORY,
    ) = ConversationKnowledgeNode(
        id = id,
        category = category,
        title = id,
        body = "",
        messageId = id,
        order = order,
        topics = topic.takeIf(String::isNotBlank)?.let(::listOf).orEmpty(),
    )

    private fun distance(left: ConversationKnowledgeGraphPoint, right: ConversationKnowledgeGraphPoint): Float {
        val dx = left.x - right.x
        val dy = left.y - right.y
        return sqrt(dx * dx + dy * dy)
    }
}
