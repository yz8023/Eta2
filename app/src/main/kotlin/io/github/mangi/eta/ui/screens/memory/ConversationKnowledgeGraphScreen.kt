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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraph
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraphBuilder
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraphNode
import io.github.mangi.eta.agent.memory.ConversationGraphSourceKind
import io.github.mangi.eta.agent.memory.ConversationKnowledgeCategory
import io.github.mangi.eta.agent.memory.ConversationKnowledgeEdge
import io.github.mangi.eta.agent.memory.ConversationKnowledgeEdgeProvenance
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraph
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphBuilder
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphCodec
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphLayout
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphScope
import io.github.mangi.eta.agent.memory.ConversationKnowledgeNode
import io.github.mangi.eta.ui.components.PageScaffold
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import io.github.mangi.eta.ui.state.ConversationKnowledgeGraphUiState
import java.util.Locale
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

/**
 * Fresh evidence-map screen. The old chronological star-field renderer was replaced wholesale:
 * recurring topics form islands, saved edges carry the only relationships, and source details stay
 * attached to each point.
 */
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
    var zoom by rememberSaveable(conversationId, graphScope) { mutableFloatStateOf(1f) }
    var panX by rememberSaveable(conversationId, graphScope) { mutableFloatStateOf(0f) }
    var panY by rememberSaveable(conversationId, graphScope) { mutableFloatStateOf(0f) }
    var selectedIds by remember(conversationId, graphScope) { mutableStateOf(selectedNodeIds.toSet()) }
    var focusedNodeId by remember(conversationId, graphScope) { mutableStateOf<String?>(null) }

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
    val needsRefresh = graphScope == ConversationKnowledgeGraphScope.CONVERSATION &&
        (conversationGraph?.schemaVersion ?: ConversationKnowledgeGraphCodec.CURRENT_VERSION) <
        ConversationKnowledgeGraphCodec.CURRENT_VERSION
    val canUseSelection = selectionEnabled && !needsRefresh
    val allNodes = graph?.nodes.orEmpty()
    val normalizedQuery = searchQuery.trim().lowercase(Locale.ROOT)
    val visibleNodes = allNodes.filter { node ->
        (selectedCategory == null || node.category == selectedCategory) &&
            (
                normalizedQuery.isBlank() ||
                    node.title.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    node.body.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    node.topics.any { it.lowercase(Locale.ROOT).contains(normalizedQuery) }
                )
    }.sortedWith(compareBy<ConversationKnowledgeNode> { it.order }.thenBy { it.id })
    val visibleIds = visibleNodes.mapTo(mutableSetOf()) { it.id }
    val validSelectedIds = selectedIds intersect allNodes.mapTo(mutableSetOf()) { it.id }
    val focusedNode = visibleNodes.firstOrNull { it.id == focusedNodeId }
    val activeNodeIds = validSelectedIds + listOfNotNull(focusedNode?.id)
    val candidateEdges = graph?.edges.orEmpty().filter {
        it.fromId in visibleIds && it.toId in visibleIds
    }
    val visibleEdges = if (activeNodeIds.isNotEmpty()) {
        candidateEdges
            .filter { it.fromId in activeNodeIds || it.toId in activeNodeIds }
            .sortedWith(
                compareBy<ConversationKnowledgeEdge> {
                    if (it.provenance == ConversationKnowledgeEdgeProvenance.EXTRACTED) 0 else 1
                }.thenByDescending { it.evidence.size },
            )
            .take(MAX_ACTIVE_EDGES)
    } else {
        emptyList()
    }
    val omittedNodes = (graph?.omittedNodeCount ?: 0) +
        (allNodes.size - visibleNodes.size).coerceAtLeast(0)
    val graphCount = if (graphScope == ConversationKnowledgeGraphScope.CONVERSATION) {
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
                    if (syncing) R.string.conversation_graph_syncing else R.string.conversation_graph_sync,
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
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = graphCount,
                    modifier = Modifier.weight(1f),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ScopeSwitch(
                    scope = graphScope,
                    onClick = {
                        graphScope = if (graphScope == ConversationKnowledgeGraphScope.CONVERSATION) {
                            ConversationKnowledgeGraphScope.LONG_TERM_MEMORY
                        } else {
                            ConversationKnowledgeGraphScope.CONVERSATION
                        }
                        focusedNodeId = null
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
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            GraphSearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                onClear = { searchQuery = "" },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            )
            CategoryFilters(
                selected = selectedCategory,
                onSelect = {
                    selectedCategory = if (it == selectedCategory) null else it
                    focusedNodeId = null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            )
            Row(
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RelationLegend(extracted = true)
                RelationLegend(extracted = false)
                Text(
                    text = stringResource(R.string.conversation_graph_local_only_badge),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 9.sp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            if (needsRefresh) {
                InfoLine(text = stringResource(R.string.conversation_graph_refresh_required), error = false)
            }
            if (omittedNodes > 0) {
                InfoLine(
                    text = stringResource(R.string.conversation_graph_omitted, omittedNodes),
                    error = false,
                )
            }
            if ((graph?.omittedSourceMessageCount ?: 0) > 0) {
                InfoLine(
                    text = stringResource(
                        R.string.conversation_graph_messages_omitted,
                        graph?.omittedSourceMessageCount ?: 0,
                    ),
                    error = false,
                )
            }
            if (hasError) {
                InfoLine(text = stringResource(R.string.conversation_graph_sync_failed), error = true)
            } else if (
                graphScope == ConversationKnowledgeGraphScope.CONVERSATION &&
                conversationId != null &&
                !syncEnabled &&
                !loading &&
                !syncing
            ) {
                InfoLine(text = stringResource(R.string.conversation_graph_sync_busy), error = false)
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF09131D)),
            ) {
                val density = LocalDensity.current
                val mapWidthDp = maxWidth
                val mapHeightDp = maxHeight
                val placedNodes = remember(
                    visibleNodes,
                    candidateEdges,
                    maxWidth,
                    maxHeight,
                    density,
                ) {
                    with(density) {
                        val points = ConversationKnowledgeGraphLayout.layout(
                            nodes = visibleNodes,
                            edges = candidateEdges,
                            width = maxWidth.toPx(),
                            height = maxHeight.toPx(),
                            nodeWidth = MAP_NODE_SIZE.toPx(),
                            nodeHeight = MAP_NODE_SIZE.toPx(),
                        )
                        visibleNodes.mapNotNull { node ->
                            points[node.id]?.let { point ->
                                PlacedNode(
                                    node = node,
                                    center = Offset(point.x, point.y),
                                    clusterId = point.clusterId,
                                    clusterTitle = point.clusterTitle,
                                    clusterCenter = Offset(point.clusterCenterX, point.clusterCenterY),
                                )
                            }
                        }
                    }
                }
                val nodeById = remember(placedNodes) { placedNodes.associateBy { it.node.id } }
                val islands = remember(placedNodes) {
                    placedNodes.groupBy(PlacedNode::clusterId).values.mapNotNull { members ->
                        members.firstOrNull()?.let { it to members }
                    }
                }
                val transform = rememberTransformableState { zoomChange, panChange, _ ->
                    zoom = (zoom * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                    panX += panChange.x
                    panY += panChange.y
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .transformable(transform),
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
                                brush = Brush.verticalGradient(
                                    listOf(Color(0xFF0C1B28), Color(0xFF07111B), Color(0xFF050B12)),
                                ),
                            )
                            islands.forEach { (representative, members) ->
                                val center = representative.clusterCenter
                                val extent = members.maxOfOrNull { member ->
                                    val dx = member.center.x - center.x
                                    val dy = member.center.y - center.y
                                    sqrt(dx * dx + dy * dy)
                                } ?: 0f
                                val radius = maxOf(40.dp.toPx(), extent + 28.dp.toPx())
                                val tint = categoryColor(representative.node.category)
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        listOf(
                                            tint.copy(alpha = 0.16f),
                                            tint.copy(alpha = 0.05f),
                                            Color.Transparent,
                                        ),
                                        center,
                                        radius,
                                    ),
                                    radius = radius,
                                    center = center,
                                )
                                drawCircle(
                                    color = tint.copy(alpha = 0.18f),
                                    radius = radius * 0.76f,
                                    center = center,
                                    style = Stroke(width = 0.8.dp.toPx()),
                                )
                            }
                            visibleEdges.forEach { edge ->
                                val from = nodeById[edge.fromId] ?: return@forEach
                                val to = nodeById[edge.toId] ?: return@forEach
                                drawEvidenceEdge(from, to, edge)
                            }
                        }

                        islands.filter { (_, members) -> members.size > 1 }.forEach { (island, members) ->
                            val center = island.clusterCenter
                            val x = with(density) { center.x.toDp() - 64.dp }
                                .coerceIn(4.dp, (mapWidthDp - 132.dp).coerceAtLeast(4.dp))
                            val y = with(density) { center.y.toDp() - 42.dp }
                                .coerceIn(4.dp, (mapHeightDp - 24.dp).coerceAtLeast(4.dp))
                            Text(
                                text = "${island.clusterTitle} · ${members.size}",
                                modifier = Modifier
                                    .offset(x = x, y = y)
                                    .width(128.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xC20A1420))
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.sp),
                                color = categoryColor(island.node.category),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }

                        placedNodes.forEach { placed ->
                            val selected = placed.node.id in validSelectedIds
                            val focused = placed.node.id == focusedNodeId
                            MapPoint(
                                title = placed.node.title,
                                category = placed.node.category,
                                selected = selected,
                                focused = focused,
                                labelVisible = selected || focused,
                                centerX = with(density) { placed.center.x.toDp() },
                                centerY = with(density) { placed.center.y.toDp() },
                                onClick = {
                                    focusedNodeId = placed.node.id
                                    selectedIds = if (selected) selectedIds - placed.node.id
                                    else selectedIds + placed.node.id
                                },
                            )
                        }
                    }

                    if (loading || syncing) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                InfiniteProgressIndicator(size = 26.dp)
                                Text(
                                    text = stringResource(
                                        if (syncing) R.string.conversation_graph_syncing
                                        else R.string.conversation_graph_loading,
                                    ),
                                    modifier = Modifier.padding(top = 8.dp),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = Color.White.copy(alpha = 0.8f),
                                )
                            }
                        }
                    } else if (
                        graphScope == ConversationKnowledgeGraphScope.CONVERSATION &&
                        conversationId == null
                    ) {
                        MapEmptyState(
                            text = stringResource(R.string.conversation_graph_empty_draft),
                            enabled = false,
                            onSync = { onSync(graphScope) },
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else if (visibleNodes.isEmpty()) {
                        val emptyText = when {
                            hasError -> R.string.conversation_graph_sync_failed
                            normalizedQuery.isNotBlank() || selectedCategory != null ->
                                R.string.conversation_graph_no_match
                            graphScope == ConversationKnowledgeGraphScope.LONG_TERM_MEMORY ->
                                R.string.conversation_graph_memory_empty
                            else -> R.string.conversation_graph_empty
                        }
                        MapEmptyState(
                            text = stringResource(emptyText),
                            enabled = canSync && normalizedQuery.isBlank() && selectedCategory == null,
                            onSync = { onSync(graphScope) },
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MapControlButton("+", stringResource(R.string.conversation_graph_zoom_in)) {
                            zoom = (zoom * 1.2f).coerceAtMost(MAX_ZOOM)
                        }
                        MapControlButton("−", stringResource(R.string.conversation_graph_zoom_out)) {
                            zoom = (zoom / 1.2f).coerceAtLeast(MIN_ZOOM)
                        }
                        MapControlButton("•", stringResource(R.string.conversation_graph_reset_view)) {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        }
                    }
                }
            }

            focusedNode?.let { node ->
                val sourceLabel = if (graphScope == ConversationKnowledgeGraphScope.CONVERSATION) {
                    node.sourceKind?.let { kind ->
                        stringResource(
                            R.string.conversation_graph_source_record,
                            stringResource(sourceKindLabel(kind)),
                            node.order + 1,
                        )
                    }
                } else {
                    longTermMemoryGraph.nodes.firstOrNull { it.id == node.id }?.let {
                        stringResource(R.string.memory_graph_source, it.startLine, it.endLine)
                    }
                }
                EvidenceDetailCard(
                    node = node,
                    sourceLabel = sourceLabel,
                    relatedEdges = graph?.edges.orEmpty().filter {
                        it.fromId == node.id || it.toId == node.id
                    },
                    nodesById = allNodes.associateBy(ConversationKnowledgeNode::id),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 3.dp),
                )
            }

            TextButton(
                text = stringResource(R.string.conversation_graph_use_selected, validSelectedIds.size),
                enabled = validSelectedIds.isNotEmpty() && canUseSelection && !loading && !syncing,
                onClick = {
                    val selectedNodes = graph?.nodes.orEmpty().filter { it.id in validSelectedIds }
                    val ids = selectedNodes.map { it.id }
                    val titles = selectedNodes.map { it.title }
                    val selectedContext = if (graphScope == ConversationKnowledgeGraphScope.LONG_TERM_MEMORY) {
                        AgentKnowledgeGraphBuilder.selectedContext(longTermMemoryGraph, validSelectedIds)
                    } else {
                        graph?.let {
                            ConversationKnowledgeGraphBuilder.selectedContext(it, validSelectedIds)
                        }.orEmpty()
                    }
                    onUseSelection(graphScope, ids, titles, selectedContext)
                },
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 3.dp, bottom = 6.dp),
                minHeight = 42.dp,
                insideMargin = PaddingValues(horizontal = 18.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
private fun ScopeSwitch(
    scope: ConversationKnowledgeGraphScope,
    onClick: () -> Unit,
) {
    TextButton(
        text = stringResource(
            if (scope == ConversationKnowledgeGraphScope.CONVERSATION) {
                R.string.conversation_graph_scope_switch_memory
            } else {
                R.string.conversation_graph_scope_switch_conversation
            },
        ),
        onClick = onClick,
        minHeight = 36.dp,
        insideMargin = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
    )
}

@Composable
private fun GraphSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val searchDescription = stringResource(R.string.conversation_graph_search)
    val clearSearchDescription = stringResource(R.string.conversation_graph_clear_search)
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceContainer)
            .border(0.6.dp, colors.outline.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Search),
            contentDescription = null,
            modifier = Modifier.size(17.dp),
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
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = searchDescription },
            )
        }
        if (query.isNotBlank()) {
            Box(
                modifier = Modifier
                    .size(36.dp)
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
private fun CategoryFilters(
    selected: ConversationKnowledgeCategory?,
    onSelect: (ConversationKnowledgeCategory?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            label = stringResource(R.string.conversation_graph_filter_all),
            color = MiuixTheme.colorScheme.primary,
            selected = selected == null,
            onClick = { onSelect(null) },
        )
        ConversationKnowledgeCategory.entries.forEach { category ->
            FilterChip(
                label = stringResource(categoryLabel(category)),
                color = categoryColor(category),
                selected = selected == category,
                onClick = { onSelect(category) },
            )
        }
    }
}

@Composable
private fun FilterChip(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(CircleShape)
            .background(if (selected) color.copy(alpha = 0.15f) else Color.Transparent)
            .border(
                0.75.dp,
                color.copy(alpha = if (selected) 0.7f else 0.32f),
                CircleShape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2.copy(
                fontSize = 10.5.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            color = if (selected) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}

@Composable
private fun RelationLegend(extracted: Boolean) {
    val label = stringResource(
        if (extracted) R.string.conversation_graph_edge_extracted else R.string.conversation_graph_edge_inferred,
    )
    val tint = if (extracted) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(Modifier.size(width = 16.dp, height = 8.dp)) {
            drawLine(
                color = tint,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 1.3.dp.toPx(),
                pathEffect = if (extracted) null else PathEffect.dashPathEffect(
                    floatArrayOf(4.dp.toPx(), 3.dp.toPx()),
                ),
            )
        }
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 9.sp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun InfoLine(text: String, error: Boolean) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        style = MiuixTheme.textStyles.footnote2,
        color = if (error) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun MapEmptyState(
    text: String,
    enabled: Boolean,
    onSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.body2,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
        )
        if (enabled) {
            TextButton(
                text = stringResource(R.string.conversation_graph_sync),
                onClick = onSync,
                minHeight = 42.dp,
            )
        }
    }
}

@Composable
private fun MapPoint(
    title: String,
    category: ConversationKnowledgeCategory,
    selected: Boolean,
    focused: Boolean,
    labelVisible: Boolean,
    centerX: Dp,
    centerY: Dp,
    onClick: () -> Unit,
) {
    val tint = categoryColor(category)
    val description = stringResource(
        R.string.conversation_graph_node_accessibility,
        title,
        stringResource(categoryLabel(category)),
    )
    Column(
        modifier = Modifier
            .offset(x = centerX - MAP_LABEL_WIDTH / 2f, y = centerY - MAP_NODE_SIZE / 2f)
            .width(MAP_LABEL_WIDTH),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(MAP_NODE_SIZE)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val core = (4.1f + if (selected) 1.2f else 0f).dp.toPx()
                val halo = if (focused || selected) core * 4f else core * 2.7f
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(tint.copy(alpha = 0.75f), tint.copy(alpha = 0.22f), Color.Transparent),
                        center,
                        halo,
                    ),
                    radius = halo,
                    center = center,
                )
                if (focused || selected) {
                    drawCircle(
                        color = tint.copy(alpha = 0.85f),
                        radius = core * 2.15f,
                        center = center,
                        style = Stroke(width = 1.3.dp.toPx()),
                    )
                }
                drawCircle(color = tint, radius = core, center = center)
                drawCircle(color = Color.White, radius = core * 0.36f, center = center)
            }
        }
        if (labelVisible) {
            Text(
                text = title,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color(0xC20A1420))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 9.sp),
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun DrawScope.drawEvidenceEdge(
    from: PlacedNode,
    to: PlacedNode,
    edge: ConversationKnowledgeEdge,
) {
    val dx = to.center.x - from.center.x
    val dy = to.center.y - from.center.y
    val distance = sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
    val unitX = dx / distance
    val unitY = dy / distance
    val inset = MAP_NODE_SIZE.toPx() * 0.46f
    val start = Offset(from.center.x + unitX * inset, from.center.y + unitY * inset)
    val end = Offset(to.center.x - unitX * inset, to.center.y - unitY * inset)
    val extracted = edge.provenance == ConversationKnowledgeEdgeProvenance.EXTRACTED
    val tint = if (extracted) categoryColor(to.node.category) else Color(0xFFADB7C4)
    drawLine(
        color = tint.copy(alpha = if (extracted) 0.68f else 0.48f),
        start = start,
        end = end,
        strokeWidth = if (extracted) 1.5.dp.toPx() else 1.1.dp.toPx(),
        cap = StrokeCap.Round,
        pathEffect = if (extracted) null else PathEffect.dashPathEffect(
            floatArrayOf(5.dp.toPx(), 4.dp.toPx()),
        ),
    )
}

@Composable
private fun EvidenceDetailCard(
    node: ConversationKnowledgeNode,
    sourceLabel: String?,
    relatedEdges: List<ConversationKnowledgeEdge>,
    nodesById: Map<String, ConversationKnowledgeNode>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "${stringResource(categoryLabel(node.category))} · ${node.title}",
            style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium),
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        sourceLabel?.let {
            Text(
                text = it,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SelectionContainer {
            Text(
                text = node.body,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (node.topics.isNotEmpty()) {
            Text(
                text = stringResource(R.string.conversation_graph_topics, node.topics.take(5).joinToString(" · ")),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        relatedEdges.take(3).forEach { edge ->
            val otherId = if (edge.fromId == node.id) edge.toId else edge.fromId
            val other = nodesById[otherId] ?: return@forEach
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
                    edge.evidence.take(3).ifEmpty { listOf(other.title) }.joinToString(" · "),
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
private fun MapControlButton(
    symbol: String,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(Color(0xD5101E2B))
            .border(0.8.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(text = symbol, style = MiuixTheme.textStyles.body1, color = Color.White)
    }
}

private data class PlacedNode(
    val node: ConversationKnowledgeNode,
    val center: Offset,
    val clusterId: String,
    val clusterTitle: String,
    val clusterCenter: Offset,
)

private fun categoryColor(category: ConversationKnowledgeCategory): Color = when (category) {
    ConversationKnowledgeCategory.MEMORY -> Color(0xFF73B4FF)
    ConversationKnowledgeCategory.REQUIREMENT -> Color(0xFFFFC86A)
    ConversationKnowledgeCategory.CONCLUSION -> Color(0xFF57D3C2)
    ConversationKnowledgeCategory.EXPERIENCE -> Color(0xFFC2A1FF)
    ConversationKnowledgeCategory.CORRECTION -> Color(0xFFFF907D)
}

private fun categoryLabel(category: ConversationKnowledgeCategory): Int = when (category) {
    ConversationKnowledgeCategory.MEMORY -> R.string.conversation_graph_category_memory
    ConversationKnowledgeCategory.REQUIREMENT -> R.string.conversation_graph_category_requirement
    ConversationKnowledgeCategory.CONCLUSION -> R.string.conversation_graph_category_conclusion
    ConversationKnowledgeCategory.EXPERIENCE -> R.string.conversation_graph_category_experience
    ConversationKnowledgeCategory.CORRECTION -> R.string.conversation_graph_category_correction
}

private fun sourceKindLabel(kind: ConversationGraphSourceKind): Int = when (kind) {
    ConversationGraphSourceKind.USER -> R.string.conversation_graph_source_user
    ConversationGraphSourceKind.ASSISTANT -> R.string.conversation_graph_source_assistant
    ConversationGraphSourceKind.EXPERIENCE -> R.string.conversation_graph_source_tool
}

private fun longTermGraphAsConversationGraph(graph: AgentKnowledgeGraph): ConversationKnowledgeGraph {
    val nodesById = graph.nodes.associateBy(AgentKnowledgeGraphNode::id)
    return ConversationKnowledgeGraph(
        nodes = graph.nodes.mapIndexed { index, node ->
            val parentTopic = node.parentId?.let(nodesById::get)?.title
                ?: node.title.takeIf { node.level <= 2 }
            ConversationKnowledgeNode(
                id = node.id,
                category = ConversationKnowledgeCategory.MEMORY,
                title = node.title,
                body = node.body,
                messageId = node.id,
                order = node.startLine.takeIf { it > 0 } ?: index,
                topics = listOfNotNull(parentTopic),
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
                evidence = listOfNotNull(nodesById[edge.toId]?.title),
                provenance = ConversationKnowledgeEdgeProvenance.EXTRACTED,
                directed = true,
            )
        },
        sourceMessageCount = graph.nodes.size,
        omittedNodeCount = graph.omittedNodeCount,
        syncedAtMillis = 0L,
    )
}

private const val MAX_ACTIVE_EDGES = 36
private const val MIN_ZOOM = 0.65f
private const val MAX_ZOOM = 3.5f
private val MAP_NODE_SIZE = 40.dp
private val MAP_LABEL_WIDTH = 110.dp
