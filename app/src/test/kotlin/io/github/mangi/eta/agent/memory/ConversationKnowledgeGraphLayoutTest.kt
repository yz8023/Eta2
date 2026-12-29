package io.github.mangi.eta.agent.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ConversationKnowledgeGraphLayoutTest {
    @Test
    fun constellationLayoutIsStableCollisionAwareAndKeepsNodesInsideViewport() {
        val nodes = (0 until 12).map { index ->
            ConversationKnowledgeNode(
                id = "node-$index",
                category = ConversationKnowledgeCategory.entries[index % ConversationKnowledgeCategory.entries.size],
                title = "Topic $index",
                body = "",
                messageId = "message-$index",
                order = index,
            )
        }
        val edges = nodes.zipWithNext { from, to ->
            ConversationKnowledgeEdge(
                fromId = from.id,
                toId = to.id,
                relation = "shared topic",
                evidence = listOf("topic"),
                provenance = ConversationKnowledgeEdgeProvenance.INFERRED,
            )
        }

        val first = ConversationKnowledgeGraphLayout.layout(
            nodes = nodes,
            edges = edges,
            width = 360f,
            height = 480f,
            nodeWidth = 104f,
            nodeHeight = 52f,
        )
        val second = ConversationKnowledgeGraphLayout.layout(
            nodes = nodes,
            edges = edges,
            width = 360f,
            height = 480f,
            nodeWidth = 104f,
            nodeHeight = 52f,
        )

        assertEquals(first, second)
        assertEquals(nodes.map { it.id }.toSet(), first.keys)
        first.values.forEach { point ->
            assertTrue(point.x >= 56f)
            assertTrue(point.x <= 304f)
            assertTrue(point.y >= 30f)
            assertTrue(point.y <= 450f)
        }
        nodes.indices.forEach { left ->
            for (right in left + 1 until nodes.size) {
                val leftPoint = first.getValue(nodes[left].id)
                val rightPoint = first.getValue(nodes[right].id)
                assertFalse(
                    "nodes ${nodes[left].id} and ${nodes[right].id} overlap",
                    abs(leftPoint.x - rightPoint.x) < 108f &&
                        abs(leftPoint.y - rightPoint.y) < 56f,
                )
            }
        }
    }
}
