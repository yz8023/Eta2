package io.github.mangi.eta.agent.memory

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal data class ConversationKnowledgeGraphPoint(
    val x: Float,
    val y: Float,
)

/**
 * Small deterministic spring layout for the mobile graph canvas.
 * Category anchors keep related kinds visually grouped; relationship edges pull
 * connected messages together; collision forces keep labels from stacking.
 */
internal object ConversationKnowledgeGraphLayout {
    private const val ITERATIONS = 120
    private const val NODE_GAP = 10f
    private const val REPULSION_DISTANCE = 126f
    private const val CATEGORY_ANCHOR_STRENGTH = 0.0018f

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
            ConversationKnowledgeCategory.MEMORY to (safeWidth * 0.28f to safeHeight * 0.28f),
            ConversationKnowledgeCategory.REQUIREMENT to (safeWidth * 0.72f to safeHeight * 0.28f),
            ConversationKnowledgeCategory.CONCLUSION to (safeWidth * 0.28f to safeHeight * 0.72f),
            ConversationKnowledgeCategory.EXPERIENCE to (safeWidth * 0.72f to safeHeight * 0.72f),
        )
        val x = FloatArray(nodes.size)
        val y = FloatArray(nodes.size)
        val indexById = nodes.mapIndexed { index, node -> node.id to index }.toMap()
        val groups = nodes.withIndex().groupBy { it.value.category }
        groups.forEach { (category, entries) ->
            val anchor = categoryAnchors.getValue(category)
            val radius = min(safeWidth, safeHeight) * 0.105f
            entries.forEachIndexed { position, entry ->
                val stableHash = entry.value.id.hashCode().toLong() and 0x7fffffffL
                val phase = (stableHash % 10_000L) / 10_000f * (PI * 2.0)
                val angle = phase + (2.0 * PI * position / entries.size.coerceAtLeast(1))
                val ring = radius * (1f + 0.18f * sqrt(position.toFloat()))
                x[entry.index] = anchor.first + cos(angle).toFloat() * ring
                y[entry.index] = anchor.second + sin(angle).toFloat() * ring
            }
        }
        val validEdges = edges.mapNotNull { edge ->
            val from = indexById[edge.fromId] ?: return@mapNotNull null
            val to = indexById[edge.toId] ?: return@mapNotNull null
            if (from == to) null else Triple(from, to, edge.provenance)
        }
        val forceX = FloatArray(nodes.size)
        val forceY = FloatArray(nodes.size)

        repeat(ITERATIONS) { iteration ->
            forceX.fill(0f)
            forceY.fill(0f)
            val cooling = 1f - (iteration.toFloat() / ITERATIONS) * 0.45f
            for (left in nodes.indices) {
                for (right in left + 1 until nodes.size) {
                    var dx = x[left] - x[right]
                    var dy = y[left] - y[right]
                    var distance = sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
                    val overlapX = nodeWidth + NODE_GAP - abs(dx)
                    val overlapY = nodeHeight + NODE_GAP - abs(dy)
                    if (overlapX > 0f && overlapY > 0f) {
                        if (overlapX < overlapY) {
                            val push = min(10f, overlapX * 0.20f) * cooling
                            val direction = if (dx == 0f) {
                                if (nodes[left].id < nodes[right].id) 1f else -1f
                            } else {
                                dx.signValue()
                            }
                            forceX[left] += direction * push
                            forceX[right] -= direction * push
                        } else {
                            val push = min(10f, overlapY * 0.20f) * cooling
                            val direction = if (dy == 0f) {
                                if (nodes[left].id < nodes[right].id) 1f else -1f
                            } else {
                                dy.signValue()
                            }
                            forceY[left] += direction * push
                            forceY[right] -= direction * push
                        }
                    } else if (distance < REPULSION_DISTANCE) {
                        val push = (REPULSION_DISTANCE - distance) * 0.012f * cooling
                        dx /= distance
                        dy /= distance
                        forceX[left] += dx * push
                        forceY[left] += dy * push
                        forceX[right] -= dx * push
                        forceY[right] -= dy * push
                    }
                }
            }
            validEdges.forEach { (from, to, provenance) ->
                val dx = x[to] - x[from]
                val dy = y[to] - y[from]
                val distance = sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
                val target = if (provenance == ConversationKnowledgeEdgeProvenance.EXTRACTED) 102f else 132f
                val pull = (distance - target) * 0.010f * cooling
                forceX[from] += dx / distance * pull
                forceY[from] += dy / distance * pull
                forceX[to] -= dx / distance * pull
                forceY[to] -= dy / distance * pull
            }
            nodes.forEachIndexed { index, node ->
                val anchor = categoryAnchors.getValue(node.category)
                forceX[index] += (anchor.first - x[index]) * CATEGORY_ANCHOR_STRENGTH
                forceY[index] += (anchor.second - y[index]) * CATEGORY_ANCHOR_STRENGTH
                val halfWidth = nodeWidth / 2f + NODE_GAP
                val halfHeight = nodeHeight / 2f + NODE_GAP
                x[index] = (x[index] + forceX[index]).coerceIn(halfWidth, safeWidth - halfWidth)
                y[index] = (y[index] + forceY[index]).coerceIn(halfHeight, safeHeight - halfHeight)
            }
        }
        return nodes.indices.associate { index ->
            nodes[index].id to ConversationKnowledgeGraphPoint(x[index], y[index])
        }
    }

    private fun Float.signValue(): Float = if (this < 0f) -1f else 1f
}
