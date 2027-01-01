package io.github.mangi.eta.agent.memory

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal data class ConversationKnowledgeGraphPoint(
    val x: Float,
    val y: Float,
    val clusterId: String,
    val clusterTitle: String,
    val clusterCenterX: Float,
    val clusterCenterY: Float,
)

/**
 * Evidence-first topic islands. Nodes are grouped by recurring explicit topics, positioned as a
 * connected map, and only related to one another through saved graph edges. No chronological
 * spiral, category quadrant, or decorative relation is synthesized here.
 */
internal object ConversationKnowledgeGraphLayout {
    private const val GOLDEN_ANGLE = 2.3999632f
    private const val FORCE_PASSES = 72
    private const val REPULSION = 0.10f
    private const val CLUSTER_PULL = 0.012f
    private const val EDGE_PULL = 0.018f

    fun layout(
        nodes: List<ConversationKnowledgeNode>,
        width: Float,
        height: Float,
        nodeWidth: Float,
        nodeHeight: Float,
        edges: List<ConversationKnowledgeEdge> = emptyList(),
    ): Map<String, ConversationKnowledgeGraphPoint> {
        if (nodes.isEmpty() || width <= 0f || height <= 0f) return emptyMap()
        val ordered = nodes.sortedWith(
            compareBy<ConversationKnowledgeNode>(ConversationKnowledgeNode::order)
                .thenBy(ConversationKnowledgeNode::id),
        )
        val halfWidth = min(nodeWidth.coerceAtLeast(1f) / 2f, width / 2f)
        val halfHeight = min(nodeHeight.coerceAtLeast(1f) / 2f, height / 2f)
        val bounds = Bounds(
            left = halfWidth,
            top = halfHeight,
            right = (width - halfWidth).coerceAtLeast(halfWidth),
            bottom = (height - halfHeight).coerceAtLeast(halfHeight),
        )
        val clusters = cluster(ordered)
        val initial = seedClusters(clusters, width, height, bounds)
        val centers = clusters.associate { cluster ->
            cluster.id to cluster.center
        }
        val positions = initial.mapValuesTo(linkedMapOf()) { it.value }
        val connectedPairs = edges
            .filter { it.fromId in positions && it.toId in positions }
            .map { orderedPair(it.fromId, it.toId) }
            .toSet()
        val minDistance = (min(nodeWidth, nodeHeight) * 0.78f).coerceAtLeast(8f)

        repeat(FORCE_PASSES) { pass ->
            val delta = positions.keys.associateWith { MutablePoint(0f, 0f) }
            val ids = ordered.map { it.id }
            for (leftIndex in ids.indices) {
                val leftId = ids[leftIndex]
                val left = positions[leftId] ?: continue
                for (rightIndex in leftIndex + 1 until ids.size) {
                    val rightId = ids[rightIndex]
                    val right = positions[rightId] ?: continue
                    var dx = left.x - right.x
                    var dy = left.y - right.y
                    var distance = sqrt(dx * dx + dy * dy)
                    if (distance < 0.01f) {
                        val angle = ((leftId.hashCode() xor rightId.hashCode()).ushr(1) % 6283) / 1000f
                        dx = cos(angle)
                        dy = sin(angle)
                        distance = 1f
                    }
                    if (distance >= minDistance) continue
                    val strength = (minDistance - distance) / distance * REPULSION
                    delta.getValue(leftId).also {
                        it.x += dx * strength
                        it.y += dy * strength
                    }
                    delta.getValue(rightId).also {
                        it.x -= dx * strength
                        it.y -= dy * strength
                    }
                }
            }

            connectedPairs.forEach { (fromId, toId) ->
                val from = positions[fromId] ?: return@forEach
                val to = positions[toId] ?: return@forEach
                val dx = to.x - from.x
                val dy = to.y - from.y
                val fromDelta = delta.getValue(fromId)
                val toDelta = delta.getValue(toId)
                fromDelta.x += dx * EDGE_PULL
                fromDelta.y += dy * EDGE_PULL
                toDelta.x -= dx * EDGE_PULL
                toDelta.y -= dy * EDGE_PULL
            }

            val cooling = 1f - pass.toFloat() / (FORCE_PASSES * 1.5f)
            positions.keys.toList().forEach { id ->
                val current = positions.getValue(id)
                val center = centers.getValue(clusters.first { id in it.nodeIds }.id)
                val movement = delta.getValue(id)
                val nextX = current.x + movement.x * cooling + (center.x - current.x) * CLUSTER_PULL
                val nextY = current.y + movement.y * cooling + (center.y - current.y) * CLUSTER_PULL
                positions[id] = Point(
                    x = nextX.coerceIn(bounds.left, bounds.right),
                    y = nextY.coerceIn(bounds.top, bounds.bottom),
                )
            }
        }

        val clusterByNode = clusters.flatMap { cluster ->
            cluster.nodeIds.map { it to cluster }
        }.toMap()
        return ordered.mapNotNull { node ->
            val point = positions[node.id] ?: return@mapNotNull null
            val cluster = clusterByNode[node.id] ?: return@mapNotNull null
            node.id to ConversationKnowledgeGraphPoint(
                x = point.x,
                y = point.y,
                clusterId = cluster.id,
                clusterTitle = cluster.title,
                clusterCenterX = cluster.center.x,
                clusterCenterY = cluster.center.y,
            )
        }.toMap()
    }

    private fun cluster(nodes: List<ConversationKnowledgeNode>): List<TopicCluster> {
        val normalizedTopicCount = nodes.flatMap { node ->
            node.topics.mapNotNull { topic -> topic.trim().takeIf(String::isNotBlank)?.let(::topicKey) }.distinct()
        }.groupingBy { it }.eachCount()
        val grouped = linkedMapOf<String, MutableList<ConversationKnowledgeNode>>()
        val titles = mutableMapOf<String, String>()
        nodes.forEach { node ->
            val recurring = node.topics.firstNotNullOfOrNull { topic ->
                val normalized = topicKey(topic)
                normalized.takeIf { (normalizedTopicCount[it] ?: 0) > 1 }?.let { it to topic.trim() }
            }
            val id = recurring?.first?.let { "topic:$it" } ?: "category:${node.category.wireValue}"
            val title = recurring?.second ?: node.category.contextLabel
            grouped.getOrPut(id) { mutableListOf() } += node
            titles.putIfAbsent(id, title)
        }
        return grouped.map { (id, members) ->
            TopicCluster(
                id = id,
                title = titles.getValue(id),
                nodeIds = members.map(ConversationKnowledgeNode::id),
                firstOrder = members.minOf(ConversationKnowledgeNode::order),
            )
        }.sortedWith(compareBy<TopicCluster> { it.firstOrder }.thenBy { it.id })
    }

    private fun seedClusters(
        clusters: List<TopicCluster>,
        width: Float,
        height: Float,
        bounds: Bounds,
    ): LinkedHashMap<String, Point> {
        val columns = ceil(sqrt(clusters.size * width / height.coerceAtLeast(1f)))
            .toInt()
            .coerceIn(1, clusters.size)
        val rows = ceil(clusters.size.toFloat() / columns).toInt().coerceAtLeast(1)
        val cellWidth = width / columns
        val cellHeight = height / rows
        val result = linkedMapOf<String, Point>()
        clusters.forEachIndexed { clusterIndex, cluster ->
            val column = clusterIndex % columns
            val row = clusterIndex / columns
            val center = Point(
                x = (column + 0.5f) * cellWidth,
                y = (row + 0.5f) * cellHeight,
            ).bounded(bounds)
            cluster.center = center
            val count = cluster.nodeIds.size
            cluster.nodeIds.forEachIndexed { index, id ->
                val progress = if (count <= 1) 0f else sqrt(index.toFloat() / (count - 1))
                val radius = min(cellWidth, cellHeight) * 0.27f * progress
                val angle = index * GOLDEN_ANGLE
                val x = center.x + cos(angle) * radius
                val y = center.y + sin(angle) * radius
                result[id] = Point(x, y).bounded(bounds)
            }
        }
        return result
    }

    private fun topicKey(topic: String): String =
        topic.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    private fun orderedPair(first: String, second: String): Pair<String, String> =
        if (first <= second) first to second else second to first

    private data class TopicCluster(
        val id: String,
        val title: String,
        val nodeIds: List<String>,
        val firstOrder: Int,
        var center: Point = Point(0f, 0f),
    )

    private data class Point(val x: Float, val y: Float) {
        fun bounded(bounds: Bounds) = Point(
            x = x.coerceIn(bounds.left, bounds.right),
            y = y.coerceIn(bounds.top, bounds.bottom),
        )
    }

    private data class MutablePoint(var x: Float, var y: Float)

    private data class Bounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    )
}
