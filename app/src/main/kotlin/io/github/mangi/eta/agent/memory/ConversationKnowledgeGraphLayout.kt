package io.github.mangi.eta.agent.memory

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal data class ConversationKnowledgeGraphPoint(
    val x: Float,
    val y: Float,
)

/**
 * Deterministic chronological star field. Older knowledge stays near the core and newer items
 * grow outward; category affects the phase, while the saved graph order remains the source of truth.
 */
internal object ConversationKnowledgeGraphLayout {
    private const val EDGE_GUTTER = 5f
    private const val MIN_SEPARATION_RATIO = 0.62f
    private const val GOLDEN_ANGLE = 2.3999632
    private const val COLLISION_PASSES = 36

    fun layout(
        nodes: List<ConversationKnowledgeNode>,
        width: Float,
        height: Float,
        nodeWidth: Float,
        nodeHeight: Float,
    ): Map<String, ConversationKnowledgeGraphPoint> {
        if (nodes.isEmpty() || width <= 0f || height <= 0f) return emptyMap()

        val safeNodeWidth = min(nodeWidth.coerceAtLeast(1f), width)
        val safeNodeHeight = min(nodeHeight.coerceAtLeast(1f), height)
        val horizontalGutter = min(EDGE_GUTTER, (width - safeNodeWidth) / 2f)
        val verticalGutter = min(EDGE_GUTTER, (height - safeNodeHeight) / 2f)
        val left = safeNodeWidth / 2f + horizontalGutter
        val right = width - safeNodeWidth / 2f - horizontalGutter
        val top = safeNodeHeight / 2f + verticalGutter
        val bottom = height - safeNodeHeight / 2f - verticalGutter
        val centerX = (left + right) / 2f
        val centerY = (top + bottom) / 2f
        val radiusX = ((right - left) / 2f * 0.96f).coerceAtLeast(0f)
        val radiusY = ((bottom - top) / 2f * 0.96f).coerceAtLeast(0f)
        val orderedNodes = nodes.sortedWith(
            compareBy<ConversationKnowledgeNode>(ConversationKnowledgeNode::order)
                .thenBy(ConversationKnowledgeNode::id),
        )
        val positions = linkedMapOf<String, ConversationKnowledgeGraphPoint>()
        val lastIndex = (orderedNodes.lastIndex).coerceAtLeast(1)

        orderedNodes.forEachIndexed { index, node ->
            val progress = index.toFloat() / lastIndex
            val radius = sqrt(progress)
            val angle = index * GOLDEN_ANGLE +
                node.category.ordinal * (2.0 * PI / ConversationKnowledgeCategory.entries.size)
            positions[node.id] = ConversationKnowledgeGraphPoint(
                x = centerX + cos(angle).toFloat() * radiusX * radius,
                y = centerY + sin(angle).toFloat() * radiusY * radius,
            )
        }

        return resolveCollisions(
            nodes = orderedNodes,
            positions = positions,
            left = left,
            right = right,
            top = top,
            bottom = bottom,
            requiredX = safeNodeWidth * MIN_SEPARATION_RATIO,
            requiredY = safeNodeHeight * MIN_SEPARATION_RATIO,
        )
    }

    /** Stable small-node spacing pass; any remaining close stars can be separated by zooming in. */
    private fun resolveCollisions(
        nodes: List<ConversationKnowledgeNode>,
        positions: MutableMap<String, ConversationKnowledgeGraphPoint>,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        requiredX: Float,
        requiredY: Float,
    ): Map<String, ConversationKnowledgeGraphPoint> {
        repeat(COLLISION_PASSES) {
            var moved = false
            for (leftIndex in nodes.indices) {
                val leftNode = nodes[leftIndex]
                for (rightIndex in leftIndex + 1 until nodes.size) {
                    val rightNode = nodes[rightIndex]
                    val leftPoint = positions[leftNode.id] ?: continue
                    val rightPoint = positions[rightNode.id] ?: continue
                    val overlapX = requiredX - abs(leftPoint.x - rightPoint.x)
                    val overlapY = requiredY - abs(leftPoint.y - rightPoint.y)
                    if (overlapX <= 0f || overlapY <= 0f) continue
                    moved = true

                    if (overlapX <= overlapY) {
                        val direction = when {
                            leftPoint.x < rightPoint.x -> -1f
                            leftPoint.x > rightPoint.x -> 1f
                            leftNode.id < rightNode.id -> -1f
                            else -> 1f
                        }
                        val shift = overlapX / 2f + 0.5f
                        positions[leftNode.id] = leftPoint.copy(
                            x = (leftPoint.x + direction * shift).coerceIn(left, right),
                        )
                        positions[rightNode.id] = rightPoint.copy(
                            x = (rightPoint.x - direction * shift).coerceIn(left, right),
                        )
                    } else {
                        val direction = when {
                            leftPoint.y < rightPoint.y -> -1f
                            leftPoint.y > rightPoint.y -> 1f
                            leftNode.id < rightNode.id -> -1f
                            else -> 1f
                        }
                        val shift = overlapY / 2f + 0.5f
                        positions[leftNode.id] = leftPoint.copy(
                            y = (leftPoint.y + direction * shift).coerceIn(top, bottom),
                        )
                        positions[rightNode.id] = rightPoint.copy(
                            y = (rightPoint.y - direction * shift).coerceIn(top, bottom),
                        )
                    }
                }
            }
            if (!moved) return positions
        }
        return positions
    }
}
