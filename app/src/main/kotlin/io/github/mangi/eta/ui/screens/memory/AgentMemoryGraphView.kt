package io.github.mangi.eta.ui.screens.memory

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.memory.AgentKnowledgeEdgeKind
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraph
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraphBuilder
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraphNode
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AgentMemoryGraphView(
    content: String,
    modifier: Modifier = Modifier,
) {
    val graph = remember(content) { AgentKnowledgeGraphBuilder.build(content) }
    val visibleNodes = remember(graph) { graph.nodes.take(MAX_GRAPH_VIEW_NODES) }
    val visibleIds = remember(visibleNodes) { visibleNodes.mapTo(mutableSetOf()) { it.id } }
    val visibleGraph = remember(graph, visibleIds) {
        graph.copy(
            nodes = visibleNodes,
            edges = graph.edges.filter { it.fromId in visibleIds && it.toId in visibleIds },
        )
    }
    var selectedNodeId by rememberSaveable(graph.nodes.firstOrNull()?.id) {
        mutableStateOf(graph.nodes.firstOrNull()?.id)
    }
    val selectedNode = graph.nodes.firstOrNull { it.id == selectedNodeId }
    val omittedCount = graph.omittedNodeCount + (graph.nodes.size - visibleNodes.size)
    val colors = MiuixTheme.colorScheme

    Column(modifier = modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(
            text = stringResource(R.string.memory_graph_summary, graph.nodes.size, graph.edges.size),
            style = MiuixTheme.textStyles.footnote1,
            color = colors.onSurfaceVariantSummary,
        )
        if (omittedCount > 0) {
            Text(
                text = stringResource(R.string.memory_graph_omitted, omittedCount),
                style = MiuixTheme.textStyles.footnote2,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        if (graph.nodes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.memory_graph_no_headings),
                    style = MiuixTheme.textStyles.body2,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            return@Column
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(top = 8.dp),
        ) {
            val layout = remember(visibleGraph, maxWidth) {
                memoryGraphLayout(visibleGraph, maxWidth)
            }
            val horizontalScroll = rememberScrollState()
            val verticalScroll = rememberScrollState()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceContainer)
                    .horizontalScroll(horizontalScroll)
                    .verticalScroll(verticalScroll),
            ) {
                Box(
                    modifier = Modifier
                        .width(layout.width)
                        .height(layout.height),
                ) {
                    Canvas(Modifier.matchParentSize()) {
                        visibleGraph.edges.forEach { edge ->
                            val from = layout.positions[edge.fromId] ?: return@forEach
                            val to = layout.positions[edge.toId] ?: return@forEach
                            val isReference = edge.kind == AgentKnowledgeEdgeKind.REFERENCE
                            drawLine(
                                color = if (isReference) {
                                    colors.onSurfaceVariantSummary.copy(alpha = 0.42f)
                                } else {
                                    colors.primary.copy(alpha = 0.38f)
                                },
                                start = Offset(
                                    x = from.x.toPx(),
                                    y = (from.y + if (isReference) GRAPH_NODE_HEIGHT / 2 else GRAPH_NODE_HEIGHT).toPx(),
                                ),
                                end = Offset(
                                    x = to.x.toPx(),
                                    y = (to.y + if (isReference) GRAPH_NODE_HEIGHT / 2 else 0.dp).toPx(),
                                ),
                                strokeWidth = (if (isReference) 1.dp else 1.5.dp).toPx(),
                                pathEffect = if (isReference) {
                                    PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                                } else {
                                    null
                                },
                            )
                        }
                    }
                    visibleGraph.nodes.forEach { node ->
                        val position = layout.positions[node.id] ?: return@forEach
                        val selected = selectedNodeId == node.id
                        Column(
                            modifier = Modifier
                                .offset(
                                    x = position.x - GRAPH_NODE_WIDTH / 2,
                                    y = position.y,
                                )
                                .width(GRAPH_NODE_WIDTH)
                                .height(GRAPH_NODE_HEIGHT)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) colors.primary.copy(alpha = 0.16f) else colors.surface,
                                )
                                .clickable(onClick = { selectedNodeId = node.id })
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = node.title,
                                style = MiuixTheme.textStyles.footnote1,
                                fontWeight = FontWeight.Medium,
                                color = if (selected) colors.primary else colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${node.startLine}–${node.endLine}",
                                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.sp),
                                color = colors.onSurfaceVariantSummary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        selectedNode?.let { node ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 9.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = node.title,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.memory_graph_source, node.startLine, node.endLine),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                )
                node.body.takeIf(String::isNotBlank)?.let { body ->
                    Text(
                        text = body,
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.onSurface,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val references = graph.edges
                    .filter { it.fromId == node.id && it.kind == AgentKnowledgeEdgeKind.REFERENCE }
                    .mapNotNull { edge -> graph.nodes.firstOrNull { it.id == edge.toId }?.title }
                if (references.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.memory_graph_reference, references.joinToString("、")),
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private data class MemoryGraphLayout(
    val width: Dp,
    val height: Dp,
    val positions: Map<String, MemoryGraphPoint>,
)

private data class MemoryGraphPoint(
    val x: Dp,
    val y: Dp,
)

private fun memoryGraphLayout(graph: AgentKnowledgeGraph, viewportWidth: Dp): MemoryGraphLayout {
    val nodesById = graph.nodes.associateBy { it.id }
    val children = graph.nodes
        .filter { it.parentId in nodesById }
        .groupBy { requireNotNull(it.parentId) }
    val positions = mutableMapOf<String, MemoryGraphPoint>()
    var leafIndex = 0
    var maxDepth = 0

    fun place(node: AgentKnowledgeGraphNode, depth: Int): Dp {
        maxDepth = maxOf(maxDepth, depth)
        val childNodes = children[node.id].orEmpty()
        val centerX = if (childNodes.isEmpty()) {
            val center = GRAPH_MARGIN + GRAPH_LEAF_SPACING * leafIndex + GRAPH_NODE_WIDTH / 2
            leafIndex += 1
            center
        } else {
            childNodes.map { child -> place(child, depth + 1) }
                .fold(0.dp) { total, x -> total + x } / childNodes.size
        }
        positions[node.id] = MemoryGraphPoint(
            x = centerX,
            y = GRAPH_MARGIN + GRAPH_ROW_SPACING * depth,
        )
        return centerX
    }

    graph.nodes.filter { it.parentId !in nodesById }.forEach { root -> place(root, 0) }
    val width = maxOf(
        viewportWidth,
        GRAPH_MARGIN * 2 + GRAPH_LEAF_SPACING * maxOf(leafIndex, 1),
    )
    val height = GRAPH_MARGIN * 2 + GRAPH_ROW_SPACING * (maxDepth + 1)
    return MemoryGraphLayout(width, height, positions)
}

private val GRAPH_NODE_WIDTH = 142.dp
private val GRAPH_NODE_HEIGHT = 58.dp
private val GRAPH_MARGIN = 20.dp
private val GRAPH_LEAF_SPACING = 166.dp
private val GRAPH_ROW_SPACING = 96.dp
private const val MAX_GRAPH_VIEW_NODES = AgentKnowledgeGraphBuilder.MAX_NODES
