package io.github.mangi.eta.agent.memory

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal data class ConversationKnowledgeGraphPoint(
    val x: Float,
    val y: Float,
)

/** Deterministic category constellations: one real, well-connected node is the hub of each cluster. */
internal object ConversationKnowledgeGraphLayout {
    private const val NODE_GAP = 4f
    private const val MAX_FIRST_ORBIT_NODES = 6

    fun layout(
        nodes: List<ConversationKnowledgeNode>,
        edges: List<ConversationKnowledgeEdge>,
        width: Float,
        height: Float,
        nodeWidth: Float,
        nodeHeight: Float,
    ): Map<String, ConversationKnowledgeGraphPoint> {
        if (nodes.isEmpty() || width <= 0f || height <= 0f) return emptyMap()
        val safeWidth = max(width, nodeWidth + NODE_GAP * 2f)
        val safeHeight = max(height, nodeHeight + NODE_GAP * 2f)
        val categoryAnchors = mapOf(
            ConversationKnowledgeCategory.MEMORY to (safeWidth * 0.26f to safeHeight * 0.26f),
            ConversationKnowledgeCategory.REQUIREMENT to (safeWidth * 0.74f to safeHeight * 0.26f),
            ConversationKnowledgeCategory.CONCLUSION to (safeWidth * 0.26f to safeHeight * 0.74f),
            ConversationKnowledgeCategory.EXPERIENCE to (safeWidth * 0.74f to safeHeight * 0.74f),
        )
        val degree = mutableMapOf<String, Int>()
        edges.forEach { edge ->
            degree[edge.fromId] = (degree[edge.fromId] ?: 0) + 1
            degree[edge.toId] = (degree[edge.toId] ?: 0) + 1
        }
        val positions = mutableMapOf<String, ConversationKnowledgeGraphPoint>()
        val maxOrbitX = (safeWidth * 0.23f - nodeWidth / 2f - NODE_GAP).coerceAtLeast(0f)
        val maxOrbitY = (safeHeight * 0.23f - nodeHeight / 2f - NODE_GAP).coerceAtLeast(0f)
        val firstOrbit = min(maxOrbitX, maxOrbitY) * 0.9f

        ConversationKnowledgeCategory.entries.forEach { category ->
            val cluster = nodes.filter { it.category == category }
                .sortedWith(
                    compareByDescending<ConversationKnowledgeNode> { degree[it.id] ?: 0 }
                        .thenBy(ConversationKnowledgeNode::order)
                        .thenBy(ConversationKnowledgeNode::id),
                )
            if (cluster.isEmpty()) return@forEach
            val center = categoryAnchors.getValue(category)
            positions[cluster.first().id] = ConversationKnowledgeGraphPoint(center.first, center.second)
            cluster.drop(1).forEachIndexed { index, node ->
                val ring = index / MAX_FIRST_ORBIT_NODES + 1
                val slot = index % MAX_FIRST_ORBIT_NODES
                val slotsInRing = min(
                    MAX_FIRST_ORBIT_NODES,
                    (cluster.size - 1 - (ring - 1) * MAX_FIRST_ORBIT_NODES).coerceAtLeast(1),
                )
                val phase = ((cluster.first().id.hashCode().toLong() and 0x7fffffffL) % 10_000L) /
                    10_000f * (PI * 2.0)
                val angle = phase + (2.0 * PI * slot / slotsInRing.coerceAtLeast(1))
                val radius = min(firstOrbit * ring, min(maxOrbitX, maxOrbitY))
                positions[node.id] = ConversationKnowledgeGraphPoint(
                    x = (center.first + cos(angle).toFloat() * radius)
                        .coerceIn(nodeWidth / 2f + NODE_GAP, safeWidth - nodeWidth / 2f - NODE_GAP),
                    y = (center.second + sin(angle).toFloat() * radius)
                        .coerceIn(nodeHeight / 2f + NODE_GAP, safeHeight - nodeHeight / 2f - NODE_GAP),
                )
            }
        }
        return resolveCollisions(
            nodes = nodes,
            positions = positions,
            width = safeWidth,
            height = safeHeight,
            nodeWidth = nodeWidth,
            nodeHeight = nodeHeight,
        )
    }

    /** Stable minimum-separation pass keeps dense clusters readable on narrow screens. */
    private fun resolveCollisions(
        nodes: List<ConversationKnowledgeNode>,
        positions: MutableMap<String, ConversationKnowledgeGraphPoint>,
        width: Float,
        height: Float,
        nodeWidth: Float,
        nodeHeight: Float,
    ): Map<String, ConversationKnowledgeGraphPoint> {
        val ordered = nodes.sortedWith(
            compareBy<ConversationKnowledgeNode> { it.category.ordinal }
                .thenBy(ConversationKnowledgeNode::order)
                .thenBy(ConversationKnowledgeNode::id),
        )
        val minX = nodeWidth / 2f + NODE_GAP
        val maxX = (width - nodeWidth / 2f - NODE_GAP).coerceAtLeast(minX)
        val minY = nodeHeight / 2f + NODE_GAP
        val maxY = (height - nodeHeight / 2f - NODE_GAP).coerceAtLeast(minY)
        val requiredX = nodeWidth + NODE_GAP
        val requiredY = nodeHeight + NODE_GAP

        repeat(MAX_COLLISION_PASSES) {
            var moved = false
            for (leftIndex in ordered.indices) {
                val leftNode = ordered[leftIndex]
                for (rightIndex in leftIndex + 1 until ordered.size) {
                    val rightNode = ordered[rightIndex]
                    val left = positions[leftNode.id] ?: continue
                    val right = positions[rightNode.id] ?: continue
                    val dx = left.x - right.x
                    val dy = left.y - right.y
                    val overlapX = requiredX - abs(dx)
                    val overlapY = requiredY - abs(dy)
                    if (overlapX <= 0f || overlapY <= 0f) continue

                    moved = true
                    if (overlapX <= overlapY) {
                        val direction = when {
                            dx < 0f -> -1f
                            dx > 0f -> 1f
                            leftNode.id < rightNode.id -> -1f
                            else -> 1f
                        }
                        val shift = overlapX / 2f + 0.5f
                        positions[leftNode.id] = left.copy(
                            x = (left.x + direction * shift).coerceIn(minX, maxX),
                        )
                        positions[rightNode.id] = right.copy(
                            x = (right.x - direction * shift).coerceIn(minX, maxX),
                        )
                    } else {
                        val direction = when {
                            dy < 0f -> -1f
                            dy > 0f -> 1f
                            leftNode.id < rightNode.id -> -1f
                            else -> 1f
                        }
                        val shift = overlapY / 2f + 0.5f
                        positions[leftNode.id] = left.copy(
                            y = (left.y + direction * shift).coerceIn(minY, maxY),
                        )
                        positions[rightNode.id] = right.copy(
                            y = (right.y - direction * shift).coerceIn(minY, maxY),
                        )
                    }
                }
            }
            if (!moved) return positions
        }
        return positions
    }

    private const val MAX_COLLISION_PASSES = 48
}
