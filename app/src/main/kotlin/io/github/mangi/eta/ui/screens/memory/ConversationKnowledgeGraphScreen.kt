package io.github.mangi.eta.ui.screens.memory

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.memory.ConversationKnowledgeCategory
import io.github.mangi.eta.agent.memory.ConversationKnowledgeEdge
import io.github.mangi.eta.agent.memory.ConversationKnowledgeEdgeProvenance
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphLayout
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphScope
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraph
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphBuilder
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphCodec
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraph
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraphBuilder
import io.github.mangi.eta.agent.memory.ConversationKnowledgeNode
import io.github.mangi.eta.ui.components.PageScaffold
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import io.github.mangi.eta.ui.state.ConversationKnowledgeGraphUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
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
    var searchQuery by rememberSaveable(conversationId, graphScope) { mutableStateOf("") }
    var selectedCategory by rememberSaveable(conversationId, graphScope) {
        mutableStateOf<ConversationKnowledgeCategory?>(null)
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
    val graphNeedsRefresh = graphScope == ConversationKnowledgeGraphScope.CONVERSATION &&
        (conversationGraph?.schemaVersion ?: ConversationKnowledgeGraphCodec.CURRENT_VERSION) <
        ConversationKnowledgeGraphCodec.CURRENT_VERSION
    val canUseGraphSelection = selectionEnabled && !graphNeedsRefresh
    var zoom by rememberSaveable(conversationId) { mutableFloatStateOf(1f) }
    var panX by rememberSaveable(conversationId) { mutableFloatStateOf(0f) }
    var panY by rememberSaveable(conversationId) { mutableFloatStateOf(0f) }
    var selectedIds by remember(conversationId) { mutableStateOf(selectedNodeIds.toSet()) }
    var focusedNodeId by remember(conversationId) { mutableStateOf<String?>(null) }
    val allNodes = graph?.nodes.orEmpty()
    val normalizedQuery = searchQuery.trim().lowercase(Locale.ROOT)
    val filteredNodes = allNodes.filter { node ->
        (selectedCategory == null || node.category == selectedCategory) &&
            (
                normalizedQuery.isBlank() ||
                    node.title.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    node.body.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    node.topics.any { it.lowercase(Locale.ROOT).contains(normalizedQuery) }
                )
    }
    val degreeByNodeId = remember(graph?.edges) {
        graph?.edges.orEmpty()
            .flatMap { listOf(it.fromId, it.toId) }
            .groupingBy { it }
            .eachCount()
    }
    val visibleNodes = ConversationKnowledgeCategory.entries.flatMap { category ->
        filteredNodes
            .asSequence()
            .filter { it.category == category }
            .sortedWith(
                compareByDescending<ConversationKnowledgeNode> { degreeByNodeId[it.id] ?: 0 }
                    .thenByDescending(ConversationKnowledgeNode::order),
            )
            .take(MAX_VISIBLE_PER_CATEGORY)
            .toList()
    }
    val visibleIds = visibleNodes.mapTo(mutableSetOf()) { it.id }
    val validSelectedIds = selectedIds intersect allNodes.mapTo(mutableSetOf()) { it.id }
    val visibleSelectedIds = validSelectedIds intersect visibleIds
    val focusedEdgeNodeIds = visibleSelectedIds + listOfNotNull(focusedNodeId?.takeIf { it in visibleIds })
    val candidateEdges = graph?.edges.orEmpty().filter { it.fromId in visibleIds && it.toId in visibleIds }
    val visibleEdges = if (focusedEdgeNodeIds.isNotEmpty()) {
        candidateEdges
            .sortedWith(
                compareByDescending<ConversationKnowledgeEdge> {
                    it.fromId in focusedEdgeNodeIds || it.toId in focusedEdgeNodeIds
                }.thenBy {
                    if (it.provenance == ConversationKnowledgeEdgeProvenance.EXTRACTED) 0 else 1
                }.thenByDescending { it.evidence.size },
            )
            .filter { edge ->
                edge.fromId in focusedEdgeNodeIds ||
                    edge.toId in focusedEdgeNodeIds ||
                    edge.provenance == ConversationKnowledgeEdgeProvenance.EXTRACTED
            }
            .take(MAX_FOCUSED_GRAPH_EDGES)
    } else {
        candidateEdges.asSequence()
            .filter { it.provenance == ConversationKnowledgeEdgeProvenance.EXTRACTED }
            .sortedWith(compareByDescending<ConversationKnowledgeEdge> { it.evidence.size }.thenBy { it.fromId })
            .take(MAX_UNFOCUSED_EXTRACTED_EDGES)
            .toList() +
            candidateEdges.asSequence()
                .filter { it.provenance == ConversationKnowledgeEdgeProvenance.INFERRED }
                .sortedWith(compareByDescending<ConversationKnowledgeEdge> { it.evidence.size }.thenBy { it.fromId })
                .take(MAX_UNFOCUSED_INFERRED_EDGES)
                .toList()
    }
    val omittedNodes = (graph?.omittedNodeCount ?: 0) +
        (filteredNodes.size - visibleNodes.size).coerceAtLeast(0)
    val omittedMessages = graph?.omittedSourceMessageCount ?: 0
    val focusedNode = visibleNodes.firstOrNull { it.id == focusedNodeId }
    val clusterHubIds = visibleNodes.groupBy(ConversationKnowledgeNode::category)
        .values
        .mapNotNull { it.firstOrNull()?.id }
        .toSet()
    val labeledNodeIds = clusterHubIds + listOfNotNull(focusedNode?.id)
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
            GraphSearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                onClear = { searchQuery = "" },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
            GraphLegend(
                selectedCategory = selectedCategory,
                onSelectCategory = { selectedCategory = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
            )
            GraphRelationLegend(
                modifier = Modifier.padding(start = 16.dp, bottom = 4.dp),
            )
            if (graphNeedsRefresh) {
                Text(
                    text = stringResource(R.string.conversation_graph_refresh_required),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (omittedNodes > 0) {
                Text(
                    text = stringResource(R.string.conversation_graph_omitted, omittedNodes),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }
            if (omittedMessages > 0) {
                Text(
                    text = stringResource(R.string.conversation_graph_messages_omitted, omittedMessages),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }
            if (hasError) {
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
                !syncEnabled &&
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
                    .background(Color(0xFF0C1420)),
            ) {
                val mapWidth = maxWidth
                val mapHeight = maxHeight
                val density = LocalDensity.current
                val placements = remember(visibleNodes, visibleEdges, mapWidth, mapHeight, density) {
                    with(density) {
                        val points = ConversationKnowledgeGraphLayout.layout(
                            nodes = visibleNodes,
                            edges = visibleEdges,
                            width = mapWidth.toPx(),
                            height = mapHeight.toPx(),
                            nodeWidth = GRAPH_NODE_WIDTH.toPx(),
                            nodeHeight = GRAPH_NODE_HEIGHT.toPx(),
                        )
                        visibleNodes.mapNotNull { node ->
                            val point = points[node.id] ?: return@mapNotNull null
                            PlacedConversationNode(
                                node = node,
                                x = (point.x - GRAPH_NODE_WIDTH.toPx() / 2f).toDp(),
                                y = (point.y - GRAPH_NODE_HEIGHT.toPx() / 2f).toDp(),
                                center = Offset(point.x, point.y),
                            )
                        }
                    }
                }
                val placementsById = remember(placements) { placements.associateBy { it.node.id } }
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
                                brush = Brush.linearGradient(
                                    colors = listOf(Color(0xFF0B1420), Color(0xFF14202E)),
                                    start = Offset.Zero,
                                    end = Offset(size.width, size.height),
                                ),
                            )
                            placements.groupBy { it.node.category }.forEach { (category, entries) ->
                                if (entries.size > 1) {
                                    val center = Offset(
                                        entries.map { it.center.x }.average().toFloat(),
                                        entries.map { it.center.y }.average().toFloat(),
                                    )
                                    val cloudRadius = 40.dp.toPx() + sqrt(entries.size.toFloat()) * 7.dp.toPx()
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                categoryColor(category).copy(alpha = 0.1f),
                                                categoryColor(category).copy(alpha = 0.035f),
                                                Color.Transparent,
                                            ),
                                            center = center,
                                            radius = cloudRadius,
                                        ),
                                        radius = cloudRadius,
                                        center = center,
                                    )
                                }
                            }
                            visibleEdges.forEach { edge ->
                                val from = placementsById[edge.fromId] ?: return@forEach
                                val to = placementsById[edge.toId] ?: return@forEach
                                val dx = to.center.x - from.center.x
                                val dy = to.center.y - from.center.y
                                val length = sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
                                val unitX = dx / length
                                val unitY = dy / length
                                val halfWidth = GRAPH_NODE_WIDTH.toPx() / 2f
                                val halfHeight = GRAPH_NODE_HEIGHT.toPx() / 2f
                                val edgeInset = min(
                                    halfWidth / abs(unitX).coerceAtLeast(0.001f),
                                    halfHeight / abs(unitY).coerceAtLeast(0.001f),
                                )
                                val start = Offset(from.center.x + unitX * edgeInset, from.center.y + unitY * edgeInset)
                                val end = Offset(to.center.x - unitX * edgeInset, to.center.y - unitY * edgeInset)
                                val isExtracted = edge.provenance == ConversationKnowledgeEdgeProvenance.EXTRACTED
                                val edgeSelected = from.node.id in validSelectedIds || to.node.id in validSelectedIds
                                val lineColor = if (isExtracted) {
                                    categoryColor(to.node.category).copy(alpha = if (edgeSelected) 0.82f else 0.48f)
                                } else {
                                    Color(0xFF9EACBC).copy(alpha = if (edgeSelected) 0.66f else 0.28f)
                                }
                                drawLine(
                                    color = lineColor,
                                    start = start,
                                    end = end,
                                    style = Stroke(
                                        width = if (isExtracted) 1.5.dp.toPx() else 0.9.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        pathEffect = if (isExtracted) {
                                            null
                                        } else {
                                            PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                                        },
                                    ),
                                )
                                if (edge.directed) {
                                    val arrowLength = 7.dp.toPx()
                                    val arrowHalfWidth = 3.5.dp.toPx()
                                    val arrowUnitX = unitX
                                    val arrowUnitY = unitY
                                    val arrowPerpendicularX = -arrowUnitY
                                    val arrowPerpendicularY = arrowUnitX
                                    val base = Offset(
                                        end.x - arrowUnitX * arrowLength,
                                        end.y - arrowUnitY * arrowLength,
                                    )
                                    listOf(-1f, 1f).forEach { side ->
                                        drawLine(
                                            color = lineColor,
                                            start = end,
                                            end = Offset(
                                                base.x + arrowPerpendicularX * arrowHalfWidth * side,
                                                base.y + arrowPerpendicularY * arrowHalfWidth * side,
                                            ),
                                            strokeWidth = 1.4.dp.toPx(),
                                        )
                                    }
                                }
                            }
                        }

                        placements.forEach { placement ->
                            val node = placement.node
                            val selected = node.id in visibleSelectedIds
                            val nodeDescription = stringResource(
                                R.string.conversation_graph_node_accessibility,
                                node.title,
                                stringResource(categoryLabel(node.category)),
                            )
                            val nodeColor = categoryColor(node.category)
                            val labelVisible = node.id in labeledNodeIds || zoom >= GRAPH_LABEL_ZOOM
                            Box(
                                modifier = Modifier
                                    .offset(x = placement.x, y = placement.y)
                                    .size(GRAPH_NODE_WIDTH, GRAPH_NODE_HEIGHT)
                                    .clip(CircleShape)
                                    .clickable(
                                        enabled = canUseGraphSelection && !loading && !syncing,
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
                                    .semantics { contentDescription = nodeDescription },
                                contentAlignment = Alignment.Center,
                            ) {
                                Canvas(Modifier.fillMaxSize()) {
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val radius = size.minDimension
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                nodeColor.copy(alpha = if (selected) 0.5f else 0.36f),
                                                nodeColor.copy(alpha = if (selected) 0.2f else 0.12f),
                                                Color.Transparent,
                                            ),
                                            center = center,
                                            radius = radius * 0.62f,
                                        ),
                                        radius = radius * 0.62f,
                                        center = center,
                                    )
                                    if (selected) {
                                        drawCircle(
                                            color = nodeColor.copy(alpha = 0.85f),
                                            radius = radius * 0.43f,
                                            center = center,
                                            style = Stroke(width = 1.6.dp.toPx()),
                                        )
                                    }
                                    drawLine(
                                        color = Color.White.copy(alpha = 0.8f),
                                        start = Offset(center.x, center.y - radius * 0.24f),
                                        end = Offset(center.x, center.y + radius * 0.24f),
                                        strokeWidth = 1.2.dp.toPx(),
                                        cap = StrokeCap.Round,
                                    )
                                    drawLine(
                                        color = Color.White.copy(alpha = 0.8f),
                                        start = Offset(center.x - radius * 0.24f, center.y),
                                        end = Offset(center.x + radius * 0.24f, center.y),
                                        strokeWidth = 1.2.dp.toPx(),
                                        cap = StrokeCap.Round,
                                    )
                                    drawCircle(
                                        color = nodeColor,
                                        radius = radius * 0.19f,
                                        center = center,
                                    )
                                    drawCircle(
                                        color = Color.White,
                                        radius = radius * 0.07f,
                                        center = center,
                                    )
                                }
                            }
                            if (labelVisible) {
                                Text(
                                    text = node.title,
                                    modifier = Modifier
                                        .offset(
                                            x = placement.x + GRAPH_NODE_WIDTH / 2f - GRAPH_LABEL_WIDTH / 2f,
                                            y = placement.y + GRAPH_NODE_HEIGHT + 2.dp,
                                        )
                                        .width(GRAPH_LABEL_WIDTH)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xCC111B27))
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.sp),
                                    fontWeight = if (selected || node.id in clusterHubIds) {
                                        FontWeight.Medium
                                    } else {
                                        FontWeight.Normal
                                    },
                                    color = if (selected) nodeColor else Color.White.copy(alpha = 0.9f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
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
                                    filteredNodes.isEmpty() &&
                                        (normalizedQuery.isNotBlank() || selectedCategory != null) ->
                                        R.string.conversation_graph_no_match
                                    graphScope == ConversationKnowledgeGraphScope.LONG_TERM_MEMORY ->
                                        R.string.conversation_graph_memory_empty
                                    else -> R.string.conversation_graph_empty
                                },
                            ),
                            onSync = { onSync(graphScope) },
                            enabled = canSync && normalizedQuery.isBlank() && selectedCategory == null,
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

            if (focusedNode != null) {
                val relatedEdges = graph?.edges.orEmpty().filter {
                    it.fromId == focusedNode.id || it.toId == focusedNode.id
                }
                FocusedGraphNode(
                    node = focusedNode,
                    relatedEdges = relatedEdges,
                    nodesById = allNodes.associateBy(ConversationKnowledgeNode::id),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 8.dp),
                )
            }

            TextButton(
                text = stringResource(R.string.conversation_graph_use_selected, validSelectedIds.size),
                enabled = validSelectedIds.isNotEmpty() && canUseGraphSelection && !syncing && !loading,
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
private fun GraphSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val searchDescription = stringResource(R.string.conversation_graph_search)
    val clearSearchDescription = stringResource(R.string.conversation_graph_clear_search)
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.onSurface.copy(alpha = if (isDark) 0.07f else 0.045f))
            .border(0.5.dp, colors.outline.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Search),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = colors.onSurfaceVariantSummary,
        )
        Box(modifier = Modifier.weight(1f)) {
            if (query.isBlank()) {
                Text(
                    text = stringResource(R.string.conversation_graph_search),
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MiuixTheme.textStyles.footnote1.copy(color = colors.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = searchDescription
                    },
            )
        }
        if (query.isNotBlank()) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onClear)
                    .semantics { contentDescription = clearSearchDescription },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = colors.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun GraphLegend(
    selectedCategory: ConversationKnowledgeCategory?,
    onSelectCategory: (ConversationKnowledgeCategory?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GraphFilterChip(
            label = stringResource(R.string.conversation_graph_filter_all),
            color = MiuixTheme.colorScheme.primary,
            selected = selectedCategory == null,
            onClick = { onSelectCategory(null) },
        )
        ConversationKnowledgeCategory.entries.forEach { category ->
            GraphFilterChip(
                label = stringResource(categoryLabel(category)),
                color = categoryColor(category),
                selected = selectedCategory == category,
                onClick = {
                    onSelectCategory(if (selectedCategory == category) null else category)
                },
            )
        }
    }
}

@Composable
private fun GraphFilterChip(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(
                if (selected) color.copy(alpha = 0.18f)
                else colors.onSurface.copy(alpha = 0.04f),
            )
            .border(
                width = 0.75.dp,
                color = color.copy(alpha = if (selected) 0.72f else 0.32f),
                shape = CircleShape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2.copy(
                fontSize = 10.5.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            color = if (selected) colors.onSurface else colors.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}

@Composable
private fun GraphRelationLegend(modifier: Modifier = Modifier) {
    val textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        RelationLineSample(extracted = true)
        Text(
            text = stringResource(R.string.conversation_graph_edge_extracted),
            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 9.sp),
            color = textColor,
        )
        RelationLineSample(extracted = false)
        Text(
            text = stringResource(R.string.conversation_graph_edge_inferred),
            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 9.sp),
            color = textColor,
        )
    }
}

@Composable
private fun RelationLineSample(extracted: Boolean) {
    val color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (extracted) 0.75f else 0.45f)
    Canvas(Modifier.size(width = 18.dp, height = 8.dp)) {
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = if (extracted) 1.6.dp.toPx() else 1.dp.toPx(),
            pathEffect = if (extracted) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
        )
    }
}

@Composable
private fun FocusedGraphNode(
    node: ConversationKnowledgeNode,
    relatedEdges: List<ConversationKnowledgeEdge>,
    nodesById: Map<String, ConversationKnowledgeNode>,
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
        if (node.topics.isNotEmpty()) {
            Text(
                text = stringResource(
                    R.string.conversation_graph_topics,
                    node.topics.take(5).joinToString(" · "),
                ),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        relatedEdges.take(3).forEach { edge ->
            val otherId = if (edge.fromId == node.id) edge.toId else edge.fromId
            val otherTitle = nodesById[otherId]?.title ?: return@forEach
            val provenance = stringResource(
                if (edge.provenance == ConversationKnowledgeEdgeProvenance.EXTRACTED) {
                    R.string.conversation_graph_edge_extracted
                } else {
                    R.string.conversation_graph_edge_inferred
                },
            )
            Text(
                text = stringResource(
                    R.string.conversation_graph_relation_detail,
                    provenance,
                    edge.relation,
                    edge.evidence.take(3).ifEmpty { listOf(otherTitle) }.joinToString(" · "),
                ),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
    val center: Offset,
)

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

private fun longTermGraphAsConversationGraph(graph: AgentKnowledgeGraph): ConversationKnowledgeGraph {
    val titlesById = graph.nodes.associate { it.id to it.title }
    return ConversationKnowledgeGraph(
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
            ConversationKnowledgeEdge(
                fromId = edge.fromId,
                toId = edge.toId,
                relation = when (edge.kind) {
                    io.github.mangi.eta.agent.memory.AgentKnowledgeEdgeKind.HIERARCHY -> "章节层级"
                    io.github.mangi.eta.agent.memory.AgentKnowledgeEdgeKind.REFERENCE -> "显式引用"
                },
                evidence = listOfNotNull(titlesById[edge.toId]),
                provenance = ConversationKnowledgeEdgeProvenance.EXTRACTED,
                directed = true,
            )
        },
        sourceMessageCount = graph.nodes.size,
        omittedNodeCount = graph.omittedNodeCount,
        syncedAtMillis = 0L,
    )
}

private const val MAX_VISIBLE_PER_CATEGORY = 5
private const val MAX_FOCUSED_GRAPH_EDGES = 72
private const val MAX_UNFOCUSED_EXTRACTED_EDGES = 40
private const val MAX_UNFOCUSED_INFERRED_EDGES = 24
private const val GRAPH_LABEL_ZOOM = 1.35f
private const val MIN_ZOOM = 0.6f
private const val MAX_ZOOM = 3.0f
private val GRAPH_NODE_WIDTH = 48.dp
private val GRAPH_NODE_HEIGHT = 48.dp
private val GRAPH_LABEL_WIDTH = 126.dp
