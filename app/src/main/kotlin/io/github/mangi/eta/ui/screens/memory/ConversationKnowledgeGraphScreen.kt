package io.github.mangi.eta.ui.screens.memory

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.memory.ConversationKnowledgeCategory
import io.github.mangi.eta.agent.memory.ConversationKnowledgeEdge
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphScope
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraph
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphBuilder
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraph
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraphBuilder
import io.github.mangi.eta.agent.memory.ConversationKnowledgeNode
import io.github.mangi.eta.ui.components.PageScaffold
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import io.github.mangi.eta.ui.state.ConversationKnowledgeGraphUiState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ConversationKnowledgeGraphScreen(
    conversationId: String?,
    state: ConversationKnowledgeGraphUiState,
    longTermMemoryGraph: AgentKnowledgeGraph,
    selectedNodeIds: List<String>,
    syncEnabled: Boolean,
    selectionEnabled: Boolean,
    onBack: () -> Unit,
    onSync: (ConversationKnowledgeGraphScope) -> Unit,
    onUseSelection: (
        ConversationKnowledgeGraphScope,
        List<String>,
        List<String>,
        String,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    var graphScope by rememberSaveable(conversationId) {
        mutableStateOf(ConversationKnowledgeGraphScope.CONVERSATION)
    }
    val conversationGraph = state.graph.takeIf { state.conversationId == conversationId }
    val memoryGraph = remember(longTermMemoryGraph) { longTermGraphAsConversationGraph(longTermMemoryGraph) }
    val graph = when (graphScope) {
        ConversationKnowledgeGraphScope.CONVERSATION -> conversationGraph
        ConversationKnowledgeGraphScope.LONG_TERM_MEMORY -> memoryGraph
    }
    val loading = graphScope == ConversationKnowledgeGraphScope.CONVERSATION &&
        (state.isLoading || (conversationId != null && state.conversationId != conversationId))
    val syncing = graphScope == ConversationKnowledgeGraphScope.CONVERSATION &&
        state.isSyncing &&
        state.conversationId == conversationId
    val hasError = graphScope == ConversationKnowledgeGraphScope.CONVERSATION &&
        state.hasError &&
        state.conversationId == conversationId
    var zoom by rememberSaveable(conversationId) { mutableFloatStateOf(1f) }
    var panX by rememberSaveable(conversationId) { mutableFloatStateOf(0f) }
    var panY by rememberSaveable(conversationId) { mutableFloatStateOf(0f) }
    var selectedIds by remember(conversationId) { mutableStateOf(selectedNodeIds.toSet()) }
    var focusedNodeId by remember(conversationId) { mutableStateOf<String?>(null) }
    val visibleNodes = graph?.nodes.orEmpty().takeLast(MAX_VISIBLE_GRAPH_NODES)
    val visibleIds = visibleNodes.mapTo(mutableSetOf()) { it.id }
    val omittedNodes = (graph?.omittedNodeCount ?: 0) +
        ((graph?.nodes?.size ?: 0) - visibleNodes.size).coerceAtLeast(0)
    val validSelectedIds = selectedIds intersect visibleIds
    val focusedNode = visibleNodes.firstOrNull { it.id == focusedNodeId }
    val colors = MiuixTheme.colorScheme
    val graphSummary = if (graphScope == ConversationKnowledgeGraphScope.CONVERSATION) {
        stringResource(
            R.string.conversation_graph_count,
            graph?.nodes?.size ?: 0,
            graph?.sourceMessageCount ?: 0,
        )
    } else {
        stringResource(R.string.conversation_graph_count_memory, graph?.nodes?.size ?: 0)
    }
    val canSync = when (graphScope) {
        ConversationKnowledgeGraphScope.CONVERSATION -> conversationId != null && syncEnabled
        ConversationKnowledgeGraphScope.LONG_TERM_MEMORY -> true
    } && !loading && !syncing

    PageScaffold(
        title = stringResource(R.string.conversation_graph_title),
        onBack = onBack,
        modifier = modifier,
        actions = {
            TextButton(
                text = stringResource(
                    if (syncing) R.string.conversation_graph_syncing
                    else R.string.conversation_graph_sync,
                ),
                enabled = canSync,
                onClick = { onSync(graphScope) },
                minHeight = 40.dp,
                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            )
        },
    ) { padding, _, sidePadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .horizontalCutoutPadding()
                .padding(
                    start = sidePadding,
                    top = padding.calculateTopPadding(),
                    end = sidePadding,
                    bottom = padding.calculateBottomPadding(),
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = graphSummary,
                    modifier = Modifier.weight(1f),
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                GraphScopePill(
                    scope = graphScope,
                    onClick = {
                        graphScope = if (graphScope == ConversationKnowledgeGraphScope.CONVERSATION) {
                            ConversationKnowledgeGraphScope.LONG_TERM_MEMORY
                        } else {
                            ConversationKnowledgeGraphScope.CONVERSATION
                        }
                    },
                )
            }
            Text(
                text = stringResource(
                    if (graphScope == ConversationKnowledgeGraphScope.CONVERSATION) {
                        R.string.conversation_graph_local_summary
                    } else {
                        R.string.conversation_graph_memory_summary
                    },
                ),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                style = MiuixTheme.textStyles.footnote2,
                color = colors.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (omittedNodes > 0) {
                Text(
                    text = stringResource(R.string.conversation_graph_omitted, omittedNodes),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }
            if (state.hasError) {
                Text(
                    text = stringResource(R.string.conversation_graph_sync_failed),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (
                graphScope == ConversationKnowledgeGraphScope.CONVERSATION &&
                conversationId != null &&
                (!syncEnabled || !selectionEnabled) &&
                !syncing &&
                !loading
            ) {
                Text(
                    text = stringResource(R.string.conversation_graph_sync_busy),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF081126)),
            ) {
                val mapWidth = maxWidth
                val mapHeight = maxHeight
                val placements = remember(visibleNodes, mapWidth, mapHeight) {
                    placeNodes(visibleNodes, mapWidth, mapHeight)
                }
                val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                    zoom = (zoom * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                    panX += panChange.x
                    panY += panChange.y
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .transformable(transformState),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = panX
                                translationY = panY
                            },
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF0B1125), Color(0xFF14224B), Color(0xFF151934)),
                                ),
                            )
                            for (index in 0 until STAR_COUNT) {
                                val x = ((index * 73 + 19) % size.width.toInt().coerceAtLeast(1)).toFloat()
                                val y = ((index * 131 + 41) % size.height.toInt().coerceAtLeast(1)).toFloat()
                                val radius = if (index % 11 == 0) 2.2f else 0.8f + (index % 3) * 0.35f
                                val alpha = if (index % 7 == 0) 0.75f else 0.3f
                                drawCircle(Color(0xFFB9D7FF).copy(alpha = alpha), radius, Offset(x, y))
                            }
                            val center = Offset(size.width * 0.5f, size.height * 0.51f)
                            val baseRadius = min(size.width, size.height) * 0.21f
                            listOf(0.8f, 1.2f, 1.62f).forEachIndexed { index, factor ->
                                drawOval(
                                    color = ORBIT_COLORS[index].copy(alpha = 0.45f),
                                    topLeft = Offset(
                                        center.x - baseRadius * factor * 1.25f,
                                        center.y - baseRadius * factor * 0.54f,
                                    ),
                                    size = androidx.compose.ui.geometry.Size(
                                        baseRadius * factor * 2.5f,
                                        baseRadius * factor * 1.08f,
                                    ),
                                    style = Stroke(width = 1.1.dp.toPx()),
                                )
                            }
                            drawCircle(
                                color = Color(0xFF94AFFF).copy(alpha = 0.16f),
                                radius = 28.dp.toPx(),
                                center = center,
                            )
                            drawCircle(
                                color = Color(0xFFDDE8FF).copy(alpha = 0.95f),
                                radius = 6.dp.toPx(),
                                center = center,
                            )
                            placements.forEach { placement ->
                                drawLine(
                                    color = categoryColor(placement.node.category).copy(alpha = 0.28f),
                                    start = center,
                                    end = Offset(placement.centerX.toPx(), placement.centerY.toPx()),
                                    strokeWidth = 0.8.dp.toPx(),
                                )
                            }
                        }

                        placements.forEach { placement ->
                            val node = placement.node
                            val selected = node.id in validSelectedIds
                            val nodeDescription = stringResource(
                                R.string.conversation_graph_node_accessibility,
                                node.title,
                                stringResource(categoryLabel(node.category)),
                            )
                            Column(
                                modifier = Modifier
                                    .offset(x = placement.x, y = placement.y)
                                    .size(width = GRAPH_NODE_WIDTH, height = GRAPH_NODE_HEIGHT)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xE61A2340))
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = categoryColor(node.category).copy(
                                            alpha = if (selected) 0.95f else 0.68f,
                                        ),
                                        shape = RoundedCornerShape(16.dp),
                                    )
                                    .clickable(
                                        role = Role.Button,
                                        onClick = {
                                            focusedNodeId = node.id
                                            selectedIds = if (selected) {
                                                selectedIds - node.id
                                            } else {
                                                selectedIds + node.id
                                            }
                                        },
                                    )
                                    .semantics { contentDescription = nodeDescription }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = node.title,
                                    style = MiuixTheme.textStyles.footnote1.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(categoryLabel(node.category)),
                                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 9.sp),
                                    color = categoryColor(node.category),
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    if (loading || syncing) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            InfiniteProgressIndicator(size = 24.dp)
                        }
                    } else if (
                        graphScope == ConversationKnowledgeGraphScope.CONVERSATION &&
                        conversationId == null
                    ) {
                        EmptyGraphMessage(
                            text = stringResource(R.string.conversation_graph_empty_draft),
                            onSync = { onSync(graphScope) },
                            enabled = false,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else if (visibleNodes.isEmpty()) {
                        EmptyGraphMessage(
                            text = stringResource(
                                when {
                                    hasError -> R.string.conversation_graph_sync_failed
                                    graphScope == ConversationKnowledgeGraphScope.LONG_TERM_MEMORY ->
                                        R.string.conversation_graph_memory_empty
                                    else -> R.string.conversation_graph_empty
                                },
                            ),
                            onSync = { onSync(graphScope) },
                            enabled = canSync,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        GraphControlButton("+", stringResource(R.string.conversation_graph_zoom_in)) {
                            zoom = (zoom * 1.2f).coerceAtMost(MAX_ZOOM)
                        }
                        GraphControlButton("−", stringResource(R.string.conversation_graph_zoom_out)) {
                            zoom = (zoom / 1.2f).coerceAtLeast(MIN_ZOOM)
                        }
                        GraphControlButton("↻", stringResource(R.string.conversation_graph_reset_view)) {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        }
                    }
                }
            }

            GraphLegend(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )

            if (focusedNode != null) {
                FocusedGraphNode(
                    node = focusedNode,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 8.dp),
                )
            }

            TextButton(
                text = stringResource(R.string.conversation_graph_use_selected, validSelectedIds.size),
                enabled = validSelectedIds.isNotEmpty() && selectionEnabled && !syncing && !loading,
                onClick = {
                    val selectedNodes = graph?.nodes.orEmpty().filter { it.id in validSelectedIds }
                    val ids = selectedNodes.map { it.id }
                    val titles = selectedNodes.map { it.title }
                    val context = if (graphScope == ConversationKnowledgeGraphScope.LONG_TERM_MEMORY) {
                        AgentKnowledgeGraphBuilder.selectedContext(longTermMemoryGraph, validSelectedIds)
                    } else {
                        graph?.let {
                            ConversationKnowledgeGraphBuilder.selectedContext(it, validSelectedIds)
                        }.orEmpty()
                    }
                    onUseSelection(graphScope, ids, titles, context)
                },
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp),
                minHeight = 44.dp,
                insideMargin = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun GraphScopePill(
    scope: ConversationKnowledgeGraphScope,
    onClick: () -> Unit,
) {
    TextButton(
        text = stringResource(
            if (scope == ConversationKnowledgeGraphScope.CONVERSATION) {
                R.string.conversation_graph_scope_switch_conversation
            } else {
                R.string.conversation_graph_scope_switch_memory
            },
        ),
        onClick = onClick,
        minHeight = 36.dp,
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun EmptyGraphMessage(
    text: String,
    onSync: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.body2,
            color = Color.White.copy(alpha = 0.82f),
        )
        if (enabled) {
            TextButton(
                text = stringResource(R.string.conversation_graph_sync),
                onClick = onSync,
                minHeight = 44.dp,
                insideMargin = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun GraphLegend(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ConversationKnowledgeCategory.entries.forEach { category ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(categoryColor(category)),
                )
                Text(
                    text = stringResource(categoryLabel(category)),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.sp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FocusedGraphNode(
    node: ConversationKnowledgeNode,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = "${stringResource(categoryLabel(node.category))} · ${node.title}",
            style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium),
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = node.body,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun GraphControlButton(
    symbol: String,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color(0xE61A2340))
            .border(1.dp, Color(0xFF5B6E9A), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            style = MiuixTheme.textStyles.body1,
            color = Color.White,
        )
    }
}

private data class PlacedConversationNode(
    val node: ConversationKnowledgeNode,
    val x: Dp,
    val y: Dp,
    val centerX: Dp,
    val centerY: Dp,
)

private fun placeNodes(
    nodes: List<ConversationKnowledgeNode>,
    width: Dp,
    height: Dp,
): List<PlacedConversationNode> {
    if (nodes.isEmpty()) return emptyList()
    val grouped = nodes.groupBy(ConversationKnowledgeNode::category)
    val centerX = width.value * 0.5f
    val centerY = height.value * 0.51f
    val radiusBase = min(width.value, height.value) * 0.20f
    return buildList {
        ConversationKnowledgeCategory.entries.forEachIndexed { categoryIndex, category ->
            val entries = grouped[category].orEmpty()
            entries.forEachIndexed { index, node ->
                val angle = (2.0 * PI * index / entries.size.coerceAtLeast(1)) -
                    (PI / 2.0) + (categoryIndex * 0.22)
                val radius = radiusBase * (0.78f + categoryIndex * 0.28f) +
                    (index % 2) * 18f
                val nodeCenterX = centerX + cos(angle).toFloat() * radius
                val nodeCenterY = centerY + sin(angle).toFloat() * radius
                val x = (nodeCenterX - GRAPH_NODE_WIDTH.value / 2f)
                    .coerceIn(6f, (width.value - GRAPH_NODE_WIDTH.value - 6f).coerceAtLeast(6f))
                val y = (nodeCenterY - GRAPH_NODE_HEIGHT.value / 2f)
                    .coerceIn(6f, (height.value - GRAPH_NODE_HEIGHT.value - 6f).coerceAtLeast(6f))
                add(
                    PlacedConversationNode(
                        node = node,
                        x = x.dp,
                        y = y.dp,
                        centerX = nodeCenterX.dp,
                        centerY = nodeCenterY.dp,
                    ),
                )
            }
        }
    }
}

private fun categoryColor(category: ConversationKnowledgeCategory): Color = when (category) {
    ConversationKnowledgeCategory.MEMORY -> Color(0xFF6EA5FF)
    ConversationKnowledgeCategory.REQUIREMENT -> Color(0xFFFFC45B)
    ConversationKnowledgeCategory.CONCLUSION -> Color(0xFF52D2C1)
    ConversationKnowledgeCategory.EXPERIENCE -> Color(0xFFC49BFF)
}

private fun categoryLabel(category: ConversationKnowledgeCategory): Int = when (category) {
    ConversationKnowledgeCategory.MEMORY -> R.string.conversation_graph_category_memory
    ConversationKnowledgeCategory.REQUIREMENT -> R.string.conversation_graph_category_requirement
    ConversationKnowledgeCategory.CONCLUSION -> R.string.conversation_graph_category_conclusion
    ConversationKnowledgeCategory.EXPERIENCE -> R.string.conversation_graph_category_experience
}

private fun longTermGraphAsConversationGraph(graph: AgentKnowledgeGraph): ConversationKnowledgeGraph =
    ConversationKnowledgeGraph(
        nodes = graph.nodes.mapIndexed { index, node ->
            ConversationKnowledgeNode(
                id = node.id,
                category = ConversationKnowledgeCategory.MEMORY,
                title = node.title,
                body = node.body,
                messageId = node.id,
                order = index,
            )
        },
        edges = graph.edges.map { edge ->
            ConversationKnowledgeEdge(fromId = edge.fromId, toId = edge.toId)
        },
        sourceMessageCount = graph.nodes.size,
        omittedNodeCount = graph.omittedNodeCount,
        syncedAtMillis = 0L,
    )

private const val MAX_VISIBLE_GRAPH_NODES = 36
private const val MIN_ZOOM = 0.6f
private const val MAX_ZOOM = 2.0f
private const val STAR_COUNT = 120
private val GRAPH_NODE_WIDTH = 116.dp
private val GRAPH_NODE_HEIGHT = 64.dp
private val ORBIT_COLORS = listOf(Color(0xFF38C4BA), Color(0xFF7289F5), Color(0xFFAF73E9))
