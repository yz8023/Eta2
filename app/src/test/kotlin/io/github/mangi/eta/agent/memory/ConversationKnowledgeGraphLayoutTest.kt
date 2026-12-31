package io.github.mangi.eta.agent.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class ConversationKnowledgeGraphLayoutTest {
    @Test
    fun starMapLayoutIsStableChronologicalAndKeepsNodesInsideViewport() {
        val nodes = (0 until 24).map { index ->
            ConversationKnowledgeNode(
                id = "node-$index",
                category = ConversationKnowledgeCategory.entries[index % ConversationKnowledgeCategory.entries.size],
                title = "Topic $index",
                body = "",
                messageId = "message-$index",
                order = index,
            )
        }

        val first = ConversationKnowledgeGraphLayout.layout(
            nodes = nodes,
            width = 360f,
            height = 480f,
            nodeWidth = 48f,
            nodeHeight = 48f,
        )
        val second = ConversationKnowledgeGraphLayout.layout(
            nodes = nodes,
            width = 360f,
            height = 480f,
            nodeWidth = 48f,
            nodeHeight = 48f,
        )

        assertEquals(first, second)
        assertEquals(nodes.map { it.id }.toSet(), first.keys)
        first.values.forEach { point ->
            assertTrue(point.x >= 29f)
            assertTrue(point.x <= 331f)
            assertTrue(point.y >= 29f)
            assertTrue(point.y <= 451f)
        }
        val center = ConversationKnowledgeGraphPoint(180f, 240f)
        val oldest = first.getValue(nodes.minBy { it.order }.id)
        val newest = first.getValue(nodes.maxBy { it.order }.id)
        val oldestRadius = sqrt(
            (oldest.x - center.x) * (oldest.x - center.x) +
                (oldest.y - center.y) * (oldest.y - center.y),
        )
        val newestRadius = sqrt(
            (newest.x - center.x) * (newest.x - center.x) +
                (newest.y - center.y) * (newest.y - center.y),
        )
        assertTrue("newer memory should be farther from the core", newestRadius > oldestRadius)
    }

    @Test
    fun layoutHandlesViewportsSmallerThanTheNodeTouchTarget() {
        val node = ConversationKnowledgeNode(
            id = "single",
            category = ConversationKnowledgeCategory.MEMORY,
            title = "Single",
            body = "",
            messageId = "single",
            order = 0,
        )

        val positions = ConversationKnowledgeGraphLayout.layout(
            nodes = listOf(node),
            width = 2f,
            height = 2f,
            nodeWidth = 48f,
            nodeHeight = 48f,
        )

        val point = positions.getValue(node.id)
        assertTrue(point.x in 0f..2f)
        assertTrue(point.y in 0f..2f)
    }
}
