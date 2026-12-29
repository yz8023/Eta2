package io.github.mangi.eta.ui.components.pane

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastRoundToInt
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.model.ConversationPaneUiState
import io.github.mangi.eta.ui.model.ConversationHistoryAiOrganizationUiState
import io.github.mangi.eta.ui.model.ConversationHistoryGroup
import io.github.mangi.eta.ui.model.ConversationHistoryGroupKind
import io.github.mangi.eta.ui.model.ConversationHistoryOrganizer
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.ui.model.ExternalHistorySourceUi
import io.github.mangi.eta.ui.model.ConversationSummaryUi
import io.github.mangi.eta.ui.model.ProjectSummaryUi
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassPopup
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.glassPress
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.DigitalStatistics
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.AddFolder
import top.yukonga.miuix.kmp.icon.symbol.Bookmark
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.ExpandList
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.NewMessage
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.MoveFile
import top.yukonga.miuix.kmp.icon.symbol.MultiSelect
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Remove2
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Waiting
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import io.github.mangi.eta.ui.components.rememberSymbolVector
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import io.github.mangi.eta.ui.components.CharacterAvatar
import io.github.mangi.eta.ui.components.TopLayer
import io.github.mangi.eta.ui.components.captureGlassBackdrop
import io.github.mangi.eta.ui.components.color
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.label
import io.github.mangi.eta.ui.components.rememberGlassBackdrop
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Stable
private class PaneBarInsets(
    initialTop: Dp = 0.dp,
    initialBottom: Dp = 0.dp,
) {
    var top by mutableStateOf(initialTop)
    var bottom by mutableStateOf(initialBottom)

    companion object {
        // 路由切换短暂离场重建后保留最近一次测得的顶/底栏高度，避免列表内边距与底栏模糊首帧归零跳变。
        val Saver: Saver<PaneBarInsets, Any> = listSaver(
            save = { listOf(it.top.value, it.bottom.value) },
            restore = { saved ->
                PaneBarInsets(
                    initialTop = saved.getOrElse(0) { 0f }.dp,
                    initialBottom = saved.getOrElse(1) { 0f }.dp,
                )
            },
        )
    }
}

@Composable
internal fun ConversationPanePanel(
    state: ConversationPaneUiState,
    width: Dp,
    listState: LazyListState,
    isRevealed: Boolean,
    hasPermissionAttention: Boolean,
    onSearchChange: (String) -> Unit,
    onNewConversation: () -> Unit,
    onConversationSelected: (String) -> Unit,
    onContinueInNewConversation: (String) -> Unit = {},
    onConversationTogglePin: (ConversationSummaryUi) -> Unit,
    onConversationRename: (ConversationSummaryUi) -> Unit,
    onConversationExport: (ConversationSummaryUi) -> Unit,
    onConversationDelete: (ConversationSummaryUi) -> Unit,
    onConversationsDelete: (List<ConversationSummaryUi>, () -> Unit) -> Unit = { _, _ -> },
    onConversationsExport: (List<ConversationSummaryUi>, () -> Unit) -> Unit = { _, _ -> },
    onCreateProject: () -> Unit = {},
    onProjectNewConversation: (String) -> Unit = {},
    onProjectEdit: (String) -> Unit = {},
    onProjectDelete: (String) -> Unit = {},
    onOpenWorkspaceFiles: () -> Unit = {},
    onOpenTerminal: () -> Unit = {},
    onConversationMoveToProject: (ConversationSummaryUi) -> Unit = {},
    onConversationRemoveFromProject: (ConversationSummaryUi) -> Unit = {},
    onConversationsMoveToProject: (List<ConversationSummaryUi>, () -> Unit) -> Unit = { _, _ -> },
    onOpenSettings: () -> Unit,
    onOpenModelProviders: () -> Unit,
    onOpenTools: () -> Unit = {},
    onOpenSkills: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    onOpenScheduledTasks: () -> Unit = {},
    onOpenPermissions: () -> Unit,
    externalHistorySources: List<io.github.mangi.eta.ui.model.ExternalHistorySourceUi> = emptyList(),
    externalHistorySourcesLoading: Boolean = false,
    selectedExternalHistorySource: io.github.mangi.eta.ui.model.ExternalHistorySourceUi? = null,
    externalConversations: List<ConversationSummaryUi> = emptyList(),
    externalHistoryLoading: Boolean = false,
    onSelectExternalHistorySource: (io.github.mangi.eta.ui.model.ExternalHistorySourceUi?) -> Unit = {},
    onRefreshExternalHistorySources: () -> Unit = {},
    onOpenExternalConversation: (io.github.mangi.eta.ui.model.ExternalHistorySourceUi, String) -> Unit = { _, _ -> },
    onOrganizeHistoryWithAi: () -> Unit = {},
    onCancelHistoryAiOrganization: () -> Unit = {},
    showEdgeBorder: Boolean = true,
    modifier: Modifier = Modifier,
) {
    // state.conversations 已由 AgentAppState 按标题、预览与消息内容过滤。
    val query = state.searchQuery.trim()
    val isSearching = query.isNotBlank()
    val externalHistoryMode = selectedExternalHistorySource != null
    val displayConversations = if (externalHistoryMode) externalConversations else state.conversations
    var organizedHistoryMode by rememberSaveable { mutableStateOf(false) }
    var expandedOrganizedGroupIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val organizedGroups = remember(displayConversations, selectedExternalHistorySource?.label) {
        ConversationHistoryOrganizer.group(
            conversations = displayConversations,
            sourceAppLabel = selectedExternalHistorySource?.label,
        )
    }
    LaunchedEffect(state.selectedConversationId, organizedGroups) {
        val selectedGroupId = organizedGroups.firstOrNull { group ->
            group.conversations.any { it.id == state.selectedConversationId }
        }?.id ?: return@LaunchedEffect
        if (selectedGroupId !in expandedOrganizedGroupIds) {
            expandedOrganizedGroupIds = expandedOrganizedGroupIds + selectedGroupId
        }
    }
    val pinnedConversations = remember(displayConversations, externalHistoryMode, organizedHistoryMode) {
        if (externalHistoryMode || organizedHistoryMode) emptyList() else displayConversations.filter { it.isPinned }
    }
    val historyConversations = remember(displayConversations, isSearching, externalHistoryMode, organizedHistoryMode) {
        when {
            organizedHistoryMode -> emptyList()
            externalHistoryMode -> displayConversations
            isSearching -> displayConversations.filterNot { it.isPinned }
            else -> displayConversations.filter { !it.isPinned && it.projectId == null }
        }
    }
    val conversationsByProjectId = remember(displayConversations, externalHistoryMode, organizedHistoryMode) {
        if (externalHistoryMode || organizedHistoryMode) {
            emptyMap()
        } else {
            displayConversations
                .filter { it.projectId != null }
                .groupBy { requireNotNull(it.projectId) }
        }
    }
    val containerColor = conversationPaneContainerColor()
    val paneBackdrop = rememberGlassBackdrop(containerColor)
    val barInsets = rememberSaveable(saver = PaneBarInsets.Saver) { PaneBarInsets() }
    val keyboard = LocalSoftwareKeyboardController.current
    val blurFadeDistancePx = with(LocalDensity.current) { 24.dp.toPx() }.coerceAtLeast(1f)
    // 仅在列表实际滚离顶/底边时连续淡入渐进模糊，静止在边界时保持紧致间距且不被外延模糊误伤。
    val topBlurAlphaProvider: () -> Float = {
        if (listState.firstVisibleItemIndex > 0) 1f
        else (listState.firstVisibleItemScrollOffset / blurFadeDistancePx).coerceIn(0f, 1f)
    }
    val bottomBlurAlphaProvider: () -> Float = {
        val layoutInfo = listState.layoutInfo
        val lastItem = layoutInfo.visibleItemsInfo.lastOrNull()
        val total = layoutInfo.totalItemsCount
        when {
            lastItem == null || total == 0 -> 0f
            lastItem.index < total - 1 -> 1f
            else -> {
                val contentBottom = lastItem.offset + lastItem.size + layoutInfo.afterContentPadding
                ((contentBottom - layoutInfo.viewportEndOffset) / blurFadeDistancePx).coerceIn(0f, 1f)
            }
        }
    }

    var pinnedExpanded by rememberSaveable { mutableStateOf(true) }
    var projectsExpanded by rememberSaveable { mutableStateOf(true) }
    var expandedProjectIds by rememberSaveable { mutableStateOf(listOfNotNull(state.activeProjectId)) }
    var showAllProjectIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(state.activeProjectId) {
        val activeId = state.activeProjectId ?: return@LaunchedEffect
        if (activeId !in expandedProjectIds) {
            expandedProjectIds = expandedProjectIds + activeId
        }
    }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 动画值仅通过 lambda 在布局/绘制阶段读取，避免进出多选期间整个 LazyColumn 逐帧重组。
    val selectionProgressState = animateFloatAsState(
        targetValue = if (selectionMode) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.92f, stiffness = 420f),
        label = "PaneSelectionProgress",
    )
    val isSelectionTransitionActive by remember {
        derivedStateOf { selectionMode || selectionProgressState.value > 0.005f }
    }
    val selectionProgressProvider: () -> Float = { selectionProgressState.value }
    val visibleConversationIds = remember(
        pinnedConversations,
        historyConversations,
        conversationsByProjectId,
        state.projects,
        isSearching,
        projectsExpanded,
        expandedProjectIds,
        showAllProjectIds,
        organizedHistoryMode,
        organizedGroups,
    ) {
        linkedSetOf<String>().apply {
            pinnedConversations.forEach { add(it.id) }
            if (organizedHistoryMode) {
                organizedGroups.forEach { group -> group.conversations.forEach { add(it.id) } }
            } else if (!isSearching && projectsExpanded) {
                state.projects.forEach { project ->
                    if (project.id in expandedProjectIds) {
                        val list = conversationsByProjectId[project.id].orEmpty()
                        val visible = if (project.id in showAllProjectIds) list else list.take(PROJECT_COLLAPSED_PREVIEW_LIMIT)
                        visible.forEach { add(it.id) }
                    }
                }
            }
            historyConversations.forEach { add(it.id) }
        }
    }
    LaunchedEffect(isRevealed) {
        if (!isRevealed && selectionMode) {
            selectionMode = false
        }
    }
    // 等退场弹簧完全落定后再清空已选集合，避免退场首帧触发 Checkbox 内部取消勾选跳变。
    LaunchedEffect(isSelectionTransitionActive) {
        if (!isSelectionTransitionActive && selectedIds.isNotEmpty()) {
            selectedIds = emptySet()
        }
    }
    LaunchedEffect(visibleConversationIds, selectionMode) {
        if (!selectionMode) return@LaunchedEffect
        val kept = selectedIds.intersect(visibleConversationIds)
        if (kept != selectedIds) selectedIds = kept
        if (visibleConversationIds.isEmpty()) {
            selectionMode = false
        }
    }
    val exitSelectionMode: () -> Unit = {
        selectionMode = false
    }
    val allSelected = visibleConversationIds.isNotEmpty() && selectedIds.size == visibleConversationIds.size
    val toggleSelectAll: () -> Unit = {
        selectedIds = if (allSelected) emptySet() else visibleConversationIds
    }
    val requestBatchMove: () -> Unit = {
        val targets = state.conversations.filter { it.id in selectedIds }
        if (targets.isNotEmpty()) {
            onConversationsMoveToProject(targets, exitSelectionMode)
        }
    }
    val requestBatchDelete: () -> Unit = {
        val targets = state.conversations.filter { it.id in selectedIds }
        if (targets.isNotEmpty()) {
            onConversationsDelete(targets, exitSelectionMode)
        }
    }
    val selectedLocalConversations = remember(state.conversations, selectedIds) {
        state.conversations.filter { it.id in selectedIds }
    }
    val requestBatchExport: () -> Unit = {
        if (selectedLocalConversations.isNotEmpty()) {
            onConversationsExport(selectedLocalConversations, exitSelectionMode)
        }
    }
    val selectionBackState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = selectionBackState,
        isBackEnabled = isRevealed && selectionMode,
        onBackCompleted = exitSelectionMode,
    )

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) keyboard?.hide()
    }
    val bodyCaptureModifier = if (isRevealed && paneBackdrop != null) {
        Modifier.captureGlassBackdrop(paneBackdrop)
    } else {
        Modifier
    }
    val listScrollModifier = Modifier
        .scrollEndHaptic()
        .overScrollVertical()
    val flingBehavior = androidx.compose.foundation.gestures.ScrollableDefaults.flingBehavior()

    Box(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .background(containerColor),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 测量顶栏与底栏真实高度（含安全区与 IME）同步给滚动画布；模糊层随滚动距离动态淡入，无需多垫外延空白。
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(containerColor)
                            .then(bodyCaptureModifier),
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds()
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(WindowInsetsSides.Left),
                                )
                                .then(listScrollModifier),
                            contentPadding = PaddingValues(
                                top = barInsets.top + 4.dp,
                                bottom = barInsets.bottom + 4.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(ConversationPanelMetrics.RowGap),
                            flingBehavior = flingBehavior,
                            overscrollEffect = null,
                        ) {
                            if (!isSearching) {
                                // 多选期间保留快捷入口占位并柔和降权，避免 LazyColumn 首项删插引发滚动锚点跳动。
                                item(key = "pane_shortcuts") {
                                    PaneShortcutsSection(
                                        enabled = !selectionMode,
                                        selectionProgress = selectionProgressProvider,
                                        onOpenModelProviders = onOpenModelProviders,
                                        onOpenScheduledTasks = onOpenScheduledTasks,
                                        onOpenStats = onOpenStats,
                                    )
                                }
                                item(key = "pane_history_sources") {
                                    HistorySourceRow(
                                        sources = externalHistorySources,
                                        sourcesLoading = externalHistorySourcesLoading,
                                        selectedSource = selectedExternalHistorySource,
                                        enabled = !selectionMode,
                                        onSelect = onSelectExternalHistorySource,
                                        onRefresh = onRefreshExternalHistorySources,
                                    )
                                }
                            }

                            item(key = "history-view-mode") {
                                PaneHistoryViewModeToggle(
                                    organized = organizedHistoryMode,
                                    enabled = !selectionMode,
                                    organizationState = state.historyAiOrganization,
                                    canOrganize = !selectionMode && !externalHistoryMode,
                                    onSelect = { organizedHistoryMode = it },
                                    onOrganize = onOrganizeHistoryWithAi,
                                    onCancelOrganization = onCancelHistoryAiOrganization,
                                )
                            }

                            if (pinnedConversations.isNotEmpty()) {
                                val showPinnedItems = pinnedExpanded || selectionMode
                                item(key = "section-pinned") {
                                    PaneSectionHeader(
                                        label = stringResource(R.string.conversation_section_pinned),
                                        isFirstSection = true,
                                        hasShortcutsAbove = !isSearching,
                                        collapsible = !selectionMode,
                                        expanded = showPinnedItems,
                                        onToggleExpand = { pinnedExpanded = !pinnedExpanded },
                                    )
                                }
                                if (showPinnedItems) {
                                    items(
                                        items = pinnedConversations,
                                        key = { it.id },
                                    ) { conversation ->
                                        val isChecked = conversation.id in selectedIds
                                        ConversationHistoryRow(
                                            conversation = conversation,
                                            isCurrentConversation = conversation.id == state.selectedConversationId,
                                            onContinueInNewConversation = {
                                                onContinueInNewConversation(conversation.id)
                                            },
                                            showProjectBadge = isSearching || conversation.projectName != null,
                                            selectionMode = selectionMode,
                                            keepSelectionSlot = isSelectionTransitionActive,
                                            selectionProgress = selectionProgressProvider,
                                            checked = isChecked,
                                            backdrop = paneBackdrop,
                                            onClick = {
                                                if (selectionMode) {
                                                    selectedIds = if (isChecked) {
                                                        selectedIds - conversation.id
                                                    } else {
                                                        selectedIds + conversation.id
                                                    }
                                                } else if (externalHistoryMode) {
                                                    onOpenExternalConversation(
                                                        selectedExternalHistorySource,
                                                        conversation.id,
                                                    )
                                                } else {
                                                    onConversationSelected(conversation.id)
                                                }
                                            },
                                            onTogglePin = { onConversationTogglePin(conversation) },
                                            onRename = { onConversationRename(conversation) },
                                            onMoveToProject = { onConversationMoveToProject(conversation) },
                                            onRemoveFromProject = { onConversationRemoveFromProject(conversation) },
                                            onExport = { onConversationExport(conversation) },
                                            onEnterSelectionMode = {
                                                selectionMode = true
                                                selectedIds = setOf(conversation.id)
                                            },
                                            onDelete = { onConversationDelete(conversation) },
                                        )
                                    }
                                }
                            }

                            if (!isSearching && !externalHistoryMode && !organizedHistoryMode) {
                                item(key = "section-projects") {
                                    PaneSectionHeader(
                                        label = stringResource(R.string.project_section_title),
                                        isFirstSection = pinnedConversations.isEmpty(),
                                        hasShortcutsAbove = true,
                                        collapsible = !selectionMode,
                                        expanded = projectsExpanded,
                                        dimmedBySelection = selectionProgressProvider,
                                        onToggleExpand = { projectsExpanded = !projectsExpanded },
                                        trailingAction = if (state.projects.isNotEmpty()) {
                                            {
                                                val createLabel = stringResource(R.string.project_create)
                                                Box(
                                                    modifier = Modifier.size(20.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .requiredSize(32.dp)
                                                            .clip(CircleShape)
                                                            .clickable(
                                                                enabled = !selectionMode,
                                                                role = Role.Button,
                                                                onClickLabel = createLabel,
                                                                onClick = onCreateProject,
                                                            ),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(
                                                            painter = rememberSymbolPainter(MiuixIcons.Symbol.AddFolder),
                                                            contentDescription = createLabel,
                                                            modifier = Modifier.size(18.dp),
                                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                        )
                                                    }
                                                }
                                            }
                                        } else null,
                                    )
                                }
                                if (projectsExpanded) {
                                    if (state.projects.isEmpty()) {
                                        item(key = "project_create_row") {
                                            PaneCreateProjectRow(
                                                enabled = !selectionMode,
                                                selectionProgress = selectionProgressProvider,
                                                onClick = onCreateProject,
                                            )
                                        }
                                    } else {
                                        state.projects.forEach { project ->
                                            val isProjectExpanded = project.id in expandedProjectIds
                                            val isDraftActive = state.selectedConversationId == null &&
                                                state.activeProjectId == project.id
                                            val isActiveProject = state.activeProjectId == project.id
                                            val allProjectChats = conversationsByProjectId[project.id].orEmpty()
                                            item(key = "project-${project.id}") {
                                                PaneProjectRow(
                                                    project = project,
                                                    expanded = isProjectExpanded,
                                                    isDraftActive = !selectionMode && isDraftActive,
                                                    isActiveProject = !selectionMode && isActiveProject,
                                                    enabled = !selectionMode,
                                                    selectionProgress = selectionProgressProvider,
                                                    backdrop = paneBackdrop,
                                                    onToggleExpand = {
                                                        expandedProjectIds = if (isProjectExpanded) {
                                                            expandedProjectIds - project.id
                                                        } else {
                                                            expandedProjectIds + project.id
                                                        }
                                                    },
                                                    onNewConversation = {
                                                        if (project.id !in expandedProjectIds) {
                                                            expandedProjectIds = expandedProjectIds + project.id
                                                        }
                                                        onProjectNewConversation(project.id)
                                                    },
                                                    onEdit = { onProjectEdit(project.id) },
                                                    onOpenFiles = onOpenWorkspaceFiles,
                                                    onOpenTerminal = onOpenTerminal,
                                                    onDelete = { onProjectDelete(project.id) },
                                                )
                                            }
                                            if (isProjectExpanded) {
                                                if (allProjectChats.isEmpty()) {
                                                    item(key = "project-empty-${project.id}") {
                                                        PaneProjectEmptyRow(
                                                            enabled = !selectionMode,
                                                            selectionProgress = selectionProgressProvider,
                                                            onClick = { onProjectNewConversation(project.id) },
                                                        )
                                                    }
                                                } else {
                                                    val showingAll = project.id in showAllProjectIds
                                                    val visibleChats = if (showingAll) {
                                                        allProjectChats
                                                    } else {
                                                        allProjectChats.take(PROJECT_COLLAPSED_PREVIEW_LIMIT)
                                                    }
                                                    items(
                                                        items = visibleChats,
                                                        key = { "project-${project.id}-${it.id}" },
                                                    ) { conversation ->
                                                        val isChecked = conversation.id in selectedIds
                                                        ConversationHistoryRow(
                                                            conversation = conversation,
                                                            isCurrentConversation = conversation.id == state.selectedConversationId,
                                                            onContinueInNewConversation = {
                                                                onContinueInNewConversation(conversation.id)
                                                            },
                                                            showProjectBadge = false,
                                                            leadingIndent = ProjectChildIndent,
                                                            selectionMode = selectionMode,
                                                            keepSelectionSlot = isSelectionTransitionActive,
                                                            selectionProgress = selectionProgressProvider,
                                                            checked = isChecked,
                                                            backdrop = paneBackdrop,
                                                            onClick = {
                                                                if (selectionMode) {
                                                                    selectedIds = if (isChecked) {
                                                                        selectedIds - conversation.id
                                                                    } else {
                                                                        selectedIds + conversation.id
                                                                    }
                                                                } else onConversationSelected(conversation.id)
                                                            },
                                                            onTogglePin = { onConversationTogglePin(conversation) },
                                                            onRename = { onConversationRename(conversation) },
                                                            onMoveToProject = { onConversationMoveToProject(conversation) },
                                                            onRemoveFromProject = { onConversationRemoveFromProject(conversation) },
                                                            onExport = { onConversationExport(conversation) },
                                                            onEnterSelectionMode = {
                                                                selectionMode = true
                                                                selectedIds = setOf(conversation.id)
                                                            },
                                                            onDelete = { onConversationDelete(conversation) },
                                                        )
                                                    }
                                                    val hiddenCount = allProjectChats.size - PROJECT_COLLAPSED_PREVIEW_LIMIT
                                                    if (hiddenCount > 0) {
                                                        item(key = "project-more-${project.id}") {
                                                            PaneProjectMoreRow(
                                                                showingAll = showingAll,
                                                                hiddenCount = hiddenCount,
                                                                enabled = !selectionMode,
                                                                selectionProgress = selectionProgressProvider,
                                                                onClick = {
                                                                    showAllProjectIds = if (showingAll) {
                                                                        showAllProjectIds - project.id
                                                                    } else {
                                                                        showAllProjectIds + project.id
                                                                    }
                                                                },
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (externalHistoryMode && externalHistoryLoading) {
                                item(key = "external-history-loading") {
                                    Text(
                                        text = stringResource(R.string.conversation_history_loading),
                                        modifier = Modifier.padding(
                                            horizontal = ConversationPanelMetrics.RowHorizontalPadding,
                                            vertical = 12.dp,
                                        ),
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                                    )
                                }
                            }
                            if (organizedHistoryMode) {
                                item(key = "section-history-organized") {
                                    PaneSectionHeader(
                                        label = stringResource(R.string.conversation_organized_section),
                                        isFirstSection = pinnedConversations.isEmpty(),
                                        hasShortcutsAbove = !isSearching,
                                        collapsible = false,
                                        expanded = true,
                                        onToggleExpand = {},
                                    )
                                }
                                organizedGroups.forEach { group ->
                                    val expanded = group.id in expandedOrganizedGroupIds
                                    item(key = "organized-group-${group.id}") {
                                        PaneOrganizedGroupHeader(
                                            group = group,
                                            expanded = expanded,
                                            enabled = !selectionMode,
                                            onToggle = {
                                                expandedOrganizedGroupIds =
                                                    if (expanded) {
                                                        expandedOrganizedGroupIds - group.id
                                                    } else {
                                                        expandedOrganizedGroupIds + group.id
                                                    }
                                            },
                                        )
                                    }
                                    if (expanded) {
                                        items(
                                            items = group.conversations,
                                            key = { "organized-${group.id}-${it.id}" },
                                        ) { conversation ->
                                            val isChecked = conversation.id in selectedIds
                                            ConversationHistoryRow(
                                                conversation = conversation,
                                                isCurrentConversation = conversation.id == state.selectedConversationId,
                                                onContinueInNewConversation = {
                                                    onContinueInNewConversation(conversation.id)
                                                },
                                                showProjectBadge = false,
                                                selectionMode = selectionMode,
                                                allowContextActions = !externalHistoryMode,
                                                keepSelectionSlot = isSelectionTransitionActive,
                                                selectionProgress = selectionProgressProvider,
                                                checked = isChecked,
                                                backdrop = paneBackdrop,
                                                onClick = {
                                                    if (selectionMode) {
                                                        selectedIds = if (isChecked) {
                                                            selectedIds - conversation.id
                                                        } else {
                                                            selectedIds + conversation.id
                                                        }
                                                    } else if (externalHistoryMode) {
                                                        onOpenExternalConversation(
                                                            selectedExternalHistorySource,
                                                            conversation.id,
                                                        )
                                                    } else {
                                                        onConversationSelected(conversation.id)
                                                    }
                                                },
                                                onTogglePin = { onConversationTogglePin(conversation) },
                                                onRename = { onConversationRename(conversation) },
                                                onMoveToProject = { onConversationMoveToProject(conversation) },
                                                onRemoveFromProject = { onConversationRemoveFromProject(conversation) },
                                                onExport = { onConversationExport(conversation) },
                                                onEnterSelectionMode = {
                                                    selectionMode = true
                                                    selectedIds = setOf(conversation.id)
                                                },
                                                onDelete = { onConversationDelete(conversation) },
                                            )
                                        }
                                    }
                                }
                                if (organizedGroups.isEmpty()) {
                                    item(key = "pane_empty_organized_conversations") {
                                        EmptyConversations(isSearching = isSearching)
                                    }
                                }
                            }
                            if (!organizedHistoryMode && historyConversations.isNotEmpty()) {
                                item(key = "section-history") {
                                    PaneSectionHeader(
                                        label = stringResource(R.string.conversation_section_history),
                                        isFirstSection = isSearching && pinnedConversations.isEmpty(),
                                        hasShortcutsAbove = !isSearching,
                                        collapsible = false,
                                        expanded = true,
                                        onToggleExpand = {},
                                    )
                                }
                                items(
                                    items = historyConversations,
                                    key = { it.id },
                                ) { conversation ->
                                    val isChecked = conversation.id in selectedIds
                                    ConversationHistoryRow(
                                        conversation = conversation,
                                        isCurrentConversation = conversation.id == state.selectedConversationId,
                                        onContinueInNewConversation = {
                                            onContinueInNewConversation(conversation.id)
                                        },
                                        showProjectBadge = isSearching,
                                        selectionMode = selectionMode,
                                        allowContextActions = !externalHistoryMode,
                                        keepSelectionSlot = isSelectionTransitionActive,
                                        selectionProgress = selectionProgressProvider,
                                        checked = isChecked,
                                        backdrop = paneBackdrop,
                                        onClick = {
                                            if (selectionMode) {
                                                selectedIds = if (isChecked) {
                                                    selectedIds - conversation.id
                                                } else {
                                                    selectedIds + conversation.id
                                                }
                                            } else {
                                                if (externalHistoryMode) {
                                                    onOpenExternalConversation(
                                                        selectedExternalHistorySource,
                                                        conversation.id,
                                                    )
                                                } else {
                                                    onConversationSelected(conversation.id)
                                                }
                                            }
                                        },
                                        onTogglePin = { onConversationTogglePin(conversation) },
                                        onRename = { onConversationRename(conversation) },
                                        onMoveToProject = { onConversationMoveToProject(conversation) },
                                        onRemoveFromProject = { onConversationRemoveFromProject(conversation) },
                                        onExport = { onConversationExport(conversation) },
                                        onEnterSelectionMode = {
                                            selectionMode = true
                                            selectedIds = setOf(conversation.id)
                                        },
                                        onDelete = { onConversationDelete(conversation) },
                                    )
                                }
                            } else if (!organizedHistoryMode &&
                                pinnedConversations.isEmpty() &&
                                (isSearching || state.projects.isEmpty())
                            ) {
                                item(key = "pane_empty_conversations") {
                                    EmptyConversations(isSearching = isSearching)
                                }
                            }
                        }
                    }
                    ConversationPaneTopBar(
                        containerColor = containerColor,
                        backdrop = paneBackdrop,
                        onNewConversation = onNewConversation,
                        backdropAlpha = topBlurAlphaProvider,
                        selectionMode = selectionMode,
                        keepBothBarsMounted = isSelectionTransitionActive,
                        selectionProgress = selectionProgressProvider,
                        selectedCount = selectedIds.size,
                        allSelected = allSelected,
                        onCancelSelection = exitSelectionMode,
                        onToggleSelectAll = toggleSelectAll,
                    )
                    ConversationPaneBottomDock(
                        query = state.searchQuery,
                        isRevealed = isRevealed,
                        hasPermissionAttention = hasPermissionAttention,
                        containerColor = containerColor,
                        backdrop = paneBackdrop,
                        onSearchChange = onSearchChange,
                        onOpenPermissions = onOpenPermissions,
                        onOpenSettings = onOpenSettings,
                        backdropAlpha = bottomBlurAlphaProvider,
                        selectionMode = selectionMode,
                        keepBothBarsMounted = isSelectionTransitionActive,
                        selectionProgress = selectionProgressProvider,
                        selectedCount = selectedIds.size,
                        exportEnabled = selectedLocalConversations.isNotEmpty(),
                        onBatchExport = requestBatchExport,
                        onBatchMove = requestBatchMove,
                        onBatchDelete = requestBatchDelete,
                    )
                },
            ) { measurables, constraints ->
                val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                val topBar = measurables[1].measure(looseConstraints)
                val bottomDock = measurables[2].measure(looseConstraints)
                val topDp = topBar.height.toDp()
                val bottomDp = bottomDock.height.toDp()
                if (barInsets.top != topDp) barInsets.top = topDp
                if (barInsets.bottom != bottomDp) barInsets.bottom = bottomDp
                val body = measurables[0].measure(constraints)
                layout(constraints.maxWidth, constraints.maxHeight) {
                    body.placeRelative(0, 0)
                    topBar.placeRelative(0, 0)
                    bottomDock.placeRelative(0, constraints.maxHeight - bottomDock.height)
                }
            }

            if (showEdgeBorder) {
                // 侧栏物理右侧细微收边，保证浅/深/纯黑模式下与右侧聊天舞台始终保持利落边界。
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(0.5.dp)
                        .background(conversationPaneEdgeBorderColor()),
                )
            }
        }
    }
}

private data class PaneShortcutEntry(
    val icon: VariableSymbol,
    val title: String,
    val onClick: () -> Unit,
)

@Composable
private fun HistorySourceRow(
    sources: List<ExternalHistorySourceUi>,
    sourcesLoading: Boolean,
    selectedSource: ExternalHistorySourceUi?,
    enabled: Boolean,
    onSelect: (ExternalHistorySourceUi?) -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val rootState by RootAccess.state.collectAsState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val cardColor = conversationPaneCardColor()
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(220),
        label = "historySourceChevron",
    )
    val selectedLabel = selectedSource?.label ?: "Eta2"
    // 与上方快捷入口保持同一张 Miuix 圆角卡片，点击整行展开来源列表，替代原先的小胶囊。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding)
            .squircleSurface(
                color = cardColor,
                cornerRadius = ConversationPanelMetrics.ShortcutCardCornerRadius,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(ConversationPanelMetrics.ShortcutRowHeight)
                .clickable(enabled = enabled, role = Role.Button) { expanded = !expanded }
                .padding(horizontal = ConversationPanelMetrics.RowHorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Computer),
                contentDescription = null,
                modifier = Modifier.size(ConversationPanelMetrics.ShortcutIconSize),
                tint = colors.onSurface.copy(alpha = 0.88f),
            )
            Spacer(Modifier.width(ConversationPanelMetrics.ShortcutIconGap))
            Text(
                text = stringResource(R.string.conversation_history_sources),
                style = MiuixTheme.textStyles.body1.copy(fontSize = 15.5.sp),
                fontWeight = FontWeight.Normal,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = selectedLabel,
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 104.dp),
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward),
                contentDescription = null,
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = chevronRotation },
                tint = colors.onSurfaceVariantActions,
            )
        }
        if (expanded) {
            HorizontalDivider(
                modifier = Modifier.padding(
                    start = ConversationPanelMetrics.RowHorizontalPadding,
                    end = ConversationPanelMetrics.RowHorizontalPadding,
                ),
                thickness = 0.5.dp,
                color = colors.dividerLine.copy(alpha = 0.45f),
            )
            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                HistorySourceListRow(
                    label = "Eta2",
                    summary = stringResource(R.string.history_source_local_summary),
                    selected = selectedSource == null,
                    enabled = enabled,
                    onClick = { onSelect(null) },
                )
                if (!rootState.isGranted) {
                    HistorySourceListRow(
                        label = stringResource(R.string.history_request_root),
                        summary = stringResource(R.string.history_request_root_summary),
                        selected = false,
                        enabled = enabled,
                        onClick = { RootAccess.request(context) },
                    )
                }
                sources.forEach { source ->
                    HistorySourceListRow(
                        label = source.label,
                        summary = source.packageName,
                        packageName = source.packageName,
                        selected = selectedSource?.id == source.id,
                        enabled = enabled,
                        onClick = { onSelect(if (selectedSource?.id == source.id) null else source) },
                    )
                }
                if (rootState.isGranted && sourcesLoading) {
                    HistorySourceListRow(
                        label = stringResource(
                            if (sources.isEmpty()) {
                                R.string.history_sources_scanning
                            } else {
                                R.string.history_sources_refreshing
                            },
                        ),
                        summary = null,
                        selected = false,
                        enabled = false,
                        onClick = {},
                        leadingIcon = MiuixIcons.Symbol.Refresh,
                    )
                }
                if (rootState.isGranted && sources.isEmpty() && !sourcesLoading) {
                    HistorySourceListRow(
                        label = stringResource(R.string.history_no_external_sources),
                        summary = stringResource(R.string.history_no_supported_database),
                        selected = false,
                        enabled = false,
                        onClick = {},
                    )
                }
                if (rootState.isGranted) {
                    HistorySourceListRow(
                        label = stringResource(R.string.history_refresh_sources),
                        summary = stringResource(R.string.history_refresh_sources_summary),
                        selected = false,
                        enabled = enabled && !sourcesLoading,
                        onClick = onRefresh,
                        leadingIcon = MiuixIcons.Symbol.Refresh,
                    )
                }
            }
        }
    }
}

@Composable
private fun HistorySourceListRow(
    label: String,
    summary: String?,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    packageName: String? = null,
    leadingIcon: VariableSymbol? = null,
) {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val background = if (selected) {
        colors.primary.copy(alpha = if (isDark) 0.20f else 0.12f)
    } else {
        Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(
                horizontal = ConversationPanelMetrics.RowHorizontalPadding,
                vertical = 9.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberSymbolPainter(leadingIcon),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = colors.primary,
                )
            }
        } else if (packageName != null) {
            HistorySourceIcon(packageName = packageName)
        } else {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Computer),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = colors.primary,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.body2,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary != null) {
                Text(
                    text = summary,
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(6.dp))
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = colors.primary,
            )
        }
    }
}

@Composable
private fun HistorySourceIcon(packageName: String) {
    val context = LocalContext.current
    val icon = remember(packageName) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val size = 64
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            bitmap.asImageBitmap()
        }.getOrNull()
    }
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape),
        )
    }
}

@Composable
private fun PaneShortcutsSection(
    enabled: Boolean,
    selectionProgress: () -> Float,
    onOpenModelProviders: () -> Unit,
    onOpenScheduledTasks: () -> Unit,
    onOpenStats: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val entries = listOf(
        PaneShortcutEntry(
            icon = MiuixIcons.Symbol.Processor,
            title = stringResource(R.string.conversation_dock_models),
            onClick = onOpenModelProviders,
        ),
        PaneShortcutEntry(
            icon = MiuixIcons.Symbol.Waiting,
            title = stringResource(R.string.route_scheduled_tasks),
            onClick = onOpenScheduledTasks,
        ),
        PaneShortcutEntry(
            icon = MiuixIcons.Symbol.DigitalStatistics,
            title = stringResource(R.string.route_stats),
            onClick = onOpenStats,
        ),
    )

    val cardColor = conversationPaneCardColor()
    val dividerColor = colors.dividerLine.copy(alpha = 0.45f)
    val dividerStartPadding = ConversationPanelMetrics.RowHorizontalPadding +
        ConversationPanelMetrics.ShortcutIconSize +
        ConversationPanelMetrics.ShortcutIconGap

    // 顶部固定功能入口收拢为一张 Miuix 圆角分组卡片，与下方动态对话树清晰分层。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding)
            .graphicsLayer {
                alpha = 1f - 0.58f * selectionProgress()
            }
            .squircleSurface(
                color = cardColor,
                cornerRadius = ConversationPanelMetrics.ShortcutCardCornerRadius,
            ),
    ) {
        entries.forEachIndexed { index, entry ->
            val interactionSource = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ConversationPanelMetrics.ShortcutRowHeight)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        enabled = enabled,
                        role = Role.Button,
                        onClick = entry.onClick,
                    )
                    .padding(horizontal = ConversationPanelMetrics.RowHorizontalPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = rememberSymbolPainter(entry.icon),
                    contentDescription = null,
                    modifier = Modifier.size(ConversationPanelMetrics.ShortcutIconSize),
                    tint = colors.onSurface.copy(alpha = 0.88f),
                )
                Spacer(Modifier.width(ConversationPanelMetrics.ShortcutIconGap))
                Text(
                    text = entry.title,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 15.5.sp),
                    fontWeight = FontWeight.Normal,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = colors.onSurfaceVariantActions,
                )
            }
            if (index < entries.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(
                        start = dividerStartPadding,
                        end = ConversationPanelMetrics.RowHorizontalPadding,
                    ),
                    thickness = 0.5.dp,
                    color = dividerColor,
                )
            }
        }
    }
}

private const val PROJECT_COLLAPSED_PREVIEW_LIMIT = 5
// 子对话左缩进对齐上方项目文件夹名的文字首边缘（Folder 22dp + 间距 13dp）。
private val ProjectChildIndent = ConversationPanelMetrics.ShortcutIconSize + ConversationPanelMetrics.ShortcutIconGap

@Composable
private fun PaneHistoryViewModeToggle(
    organized: Boolean,
    enabled: Boolean,
    organizationState: ConversationHistoryAiOrganizationUiState,
    canOrganize: Boolean,
    onSelect: (Boolean) -> Unit,
    onOrganize: () -> Unit,
    onCancelOrganization: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val hapticFeedback = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = ConversationPanelMetrics.PaneHorizontalPadding +
                    ConversationPanelMetrics.RowHorizontalPadding,
                vertical = 4.dp,
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.conversation_view_mode_label),
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.weight(1f))
            PaneHistoryViewModeChip(
                label = stringResource(R.string.conversation_view_mode_flat),
                selected = !organized,
                enabled = enabled,
                onClick = { onSelect(false) },
            )
            Spacer(Modifier.width(6.dp))
            PaneHistoryViewModeChip(
                label = stringResource(R.string.conversation_view_mode_organized),
                selected = organized,
                enabled = enabled,
                onClick = { onSelect(true) },
                onLongClick = if (canOrganize && !organizationState.isRunning) {
                    {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                        onOrganize()
                    }
                } else {
                    null
                },
            )
        }
        if (organizationState.isRunning) {
            Row(
                modifier = Modifier.padding(top = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.conversation_ai_organize_progress,
                        organizationState.completed,
                        organizationState.total,
                    ),
                    modifier = Modifier.weight(1f),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(
                    text = stringResource(R.string.conversation_ai_organize_cancel),
                    onClick = onCancelOrganization,
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .heightIn(min = 16.dp),
            ) {
                val helperText = if (canOrganize) {
                    organizationState.notice
                        ?: stringResource(R.string.conversation_view_mode_organized_long_press)
                } else {
                    null
                }
                helperText?.let {
                    Text(
                        text = it,
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaneHistoryViewModeChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val tint = if (selected) colors.primary else colors.onSurfaceVariantSummary
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(
                if (selected) colors.primary.copy(alpha = 0.12f)
                else colors.onSurface.copy(alpha = 0.045f),
            )
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            color = tint,
        )
    }
}

@Composable
private fun PaneOrganizedGroupHeader(
    group: ConversationHistoryGroup,
    expanded: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val title = when (group.kind) {
        ConversationHistoryGroupKind.PROJECT ->
            stringResource(R.string.conversation_group_project, group.label)
        ConversationHistoryGroupKind.APPLICATION ->
            stringResource(R.string.conversation_group_application, group.label)
        ConversationHistoryGroupKind.CATEGORY -> stringResource(
            when (group.label) {
                "images" -> R.string.conversation_group_category_images
                "linux" -> R.string.conversation_group_category_linux
                "engineering" -> R.string.conversation_group_category_engineering
                else -> R.string.conversation_group_category_model_api
            },
        )
        ConversationHistoryGroupKind.TOPIC ->
            stringResource(R.string.conversation_group_topic, group.label)
    }
    val outline = group.outline.joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding)
            .heightIn(min = ConversationPanelMetrics.RowMinHeight)
            .clip(RoundedCornerShape(ConversationPanelMetrics.RowCornerRadius))
            .background(colors.surfaceContainer)
            .clickable(enabled = enabled, role = Role.Button, onClick = onToggle)
            .padding(horizontal = ConversationPanelMetrics.RowHorizontalPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Folder),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = colors.primary,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.body1.copy(fontSize = 14.5.sp),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(
                    R.string.conversation_group_outline,
                    group.conversations.size,
                    outline,
                ),
                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 11.5.sp),
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward),
            contentDescription = null,
            modifier = Modifier
                .size(15.dp)
                .graphicsLayer { rotationZ = if (expanded) 90f else 0f },
            tint = colors.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun PaneSectionHeader(
    label: String,
    isFirstSection: Boolean,
    hasShortcutsAbove: Boolean,
    collapsible: Boolean = false,
    expanded: Boolean = true,
    dimmedBySelection: (() -> Float)? = null,
    onToggleExpand: () -> Unit = {},
    trailingAction: (@Composable () -> Unit)? = null,
) {
    val topPadding = when {
        isFirstSection && hasShortcutsAbove -> ConversationPanelMetrics.FirstSectionTopPadding
        isFirstSection -> 4.dp
        else -> ConversationPanelMetrics.SectionTopPadding
    }
    val horizontalInset = ConversationPanelMetrics.PaneHorizontalPadding +
        ConversationPanelMetrics.RowHorizontalPadding
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 460f),
        label = "SectionChevronRotation",
    )
    val headerColor = MiuixTheme.colorScheme.onSurfaceVariantSummary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (dimmedBySelection != null) {
                    Modifier.graphicsLayer { alpha = 1f - 0.52f * dimmedBySelection() }
                } else {
                    Modifier
                },
            )
            .padding(
                start = horizontalInset,
                top = topPadding,
                end = horizontalInset,
                bottom = ConversationPanelMetrics.SectionBottomPadding,
            )
            .height(20.dp)
            .semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .then(
                    if (collapsible) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClick = onToggleExpand,
                        )
                    } else {
                        Modifier
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 13.sp),
                fontWeight = FontWeight.Medium,
                color = headerColor,
            )
            if (collapsible) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.ExpandList),
                    contentDescription = null,
                    modifier = Modifier
                        .size(13.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                    tint = headerColor.copy(alpha = headerColor.alpha * 0.85f),
                )
            }
        }
        if (trailingAction != null) {
            Spacer(Modifier.weight(1f))
            trailingAction()
        }
    }
}

@Composable
private fun PaneCreateProjectRow(
    enabled: Boolean,
    selectionProgress: () -> Float,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding)
            .graphicsLayer { alpha = 1f - 0.52f * selectionProgress() },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ConversationPanelMetrics.RowMinHeight)
                .squircleSurface(color = Color.Transparent, cornerRadius = ConversationPanelMetrics.RowCornerRadius)
                .glassPress(interactionSource, enabled = enabled)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = ConversationPanelMetrics.RowHorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.AddFolder),
                contentDescription = null,
                modifier = Modifier.size(ConversationPanelMetrics.ShortcutIconSize),
                tint = colors.onSurface.copy(alpha = 0.82f),
            )
            Spacer(Modifier.width(ConversationPanelMetrics.ShortcutIconGap))
            Text(
                text = stringResource(R.string.project_create),
                style = MiuixTheme.textStyles.body1.copy(fontSize = 15.5.sp),
                fontWeight = FontWeight.Normal,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaneProjectRow(
    project: ProjectSummaryUi,
    expanded: Boolean,
    isDraftActive: Boolean,
    isActiveProject: Boolean,
    enabled: Boolean,
    selectionProgress: () -> Float,
    backdrop: Backdrop?,
    onToggleExpand: () -> Unit,
    onNewConversation: () -> Unit,
    onEdit: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenTerminal: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val hapticFeedback = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val moreAnchor = rememberGlassPopupAnchor()
    var showMenu by remember { mutableStateOf(false) }
    var rowBounds by remember { mutableStateOf(Rect.Zero) }
    val showMoreButton = expanded || isActiveProject
    val selectedRowColor = if (isDark) Color.White.copy(alpha = 0.09f) else conversationPaneCardColor()
    val highlightAlpha by animateFloatAsState(
        targetValue = if (isDraftActive) 1f else 0f,
        animationSpec = tween(140),
        label = "PaneProjectRowHighlight",
    )
    val pressAlpha by animateFloatAsState(
        targetValue = if (isPressed && enabled) {
            if (isDark) 0.06f else 0.045f
        } else {
            0f
        },
        animationSpec = tween(durationMillis = if (isPressed) 60 else 90),
        label = "PaneProjectRowPress",
    )
    val bg = resolvePaneRowBackground(
        activeColor = selectedRowColor,
        highlightAlpha = highlightAlpha,
        pressColor = if (isDark) Color.White else Color.Black,
        pressAlpha = if (isPressed || !isDraftActive) pressAlpha else 0f,
    )
    // 展开态下将文件夹标题 softly 降权，让下方缩进展开的子对话成为清晰焦点。
    val labelColor = when {
        isDraftActive -> colors.onSurface
        expanded -> colors.onSurfaceVariantSummary
        else -> colors.onSurface
    }
    val folderTint = when {
        isDraftActive -> colors.primary
        expanded -> colors.onSurfaceVariantSummary.let { it.copy(alpha = it.alpha * 0.85f) }
        else -> colors.onSurface.copy(alpha = 0.82f)
    }
    val actionTint = colors.onSurfaceVariantActions
    val moreLabel = stringResource(R.string.action_more)
    val newChatLabel = stringResource(R.string.project_new_chat_desc, project.name)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding)
            .graphicsLayer { alpha = 1f - 0.52f * selectionProgress() },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ConversationPanelMetrics.RowMinHeight)
                .onGloballyPositioned { rowBounds = it.boundsInWindow() }
                .squircleSurface(color = bg, cornerRadius = ConversationPanelMetrics.RowCornerRadius)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = onToggleExpand,
                    onLongClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                        showMenu = true
                    },
                )
                .padding(start = ConversationPanelMetrics.RowHorizontalPadding, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Folder),
                contentDescription = null,
                modifier = Modifier.size(ConversationPanelMetrics.ShortcutIconSize),
                tint = folderTint,
            )
            Spacer(Modifier.width(ConversationPanelMetrics.ShortcutIconGap))
            Text(
                text = project.name,
                style = MiuixTheme.textStyles.body1.copy(fontSize = 15.5.sp),
                fontWeight = if (isDraftActive) FontWeight.Medium else FontWeight.Normal,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showMoreButton) {
                Box(
                    modifier = Modifier
                        .glassPopupAnchor(anchor = moreAnchor, cornerRadius = 14.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = enabled,
                            role = Role.Button,
                            onClickLabel = moreLabel,
                            onClick = { showMenu = true },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.More),
                        contentDescription = moreLabel,
                        modifier = Modifier
                            .size(18.dp)
                            .glassPopupAnchorContent(moreAnchor),
                        tint = actionTint,
                    )
                }
            }
            Spacer(Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClickLabel = newChatLabel,
                        onClick = onNewConversation,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Add),
                    contentDescription = newChatLabel,
                    modifier = Modifier.size(18.dp),
                    tint = actionTint,
                )
            }
        }

        val overlayBackdrop = currentGlassOverlayBackdrop() ?: backdrop
        val menuContent: @Composable ColumnScope.() -> Unit = {
            GlassPopupItem(
                text = stringResource(R.string.project_edit),
                icon = rememberSymbolVector(MiuixIcons.Symbol.Edit),
                onClick = {
                    showMenu = false
                    onEdit()
                },
            )
            if (!project.workingDirLabel.isNullOrBlank()) {
                GlassPopupItem(
                    text = stringResource(R.string.project_hub_open_files),
                    icon = rememberSymbolVector(MiuixIcons.Symbol.Folder),
                    onClick = {
                        showMenu = false
                        onOpenFiles()
                    },
                )
                GlassPopupItem(
                    text = stringResource(R.string.project_hub_open_terminal),
                    icon = rememberSymbolVector(MiuixIcons.Symbol.Computer),
                    onClick = {
                        showMenu = false
                        onOpenTerminal()
                    },
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(
                    horizontal = GlassPopupDefaults.DividerPaddingHorizontal,
                    vertical = GlassPopupDefaults.DividerPaddingVertical,
                ),
                thickness = GlassPopupDefaults.DividerThickness,
            )
            GlassPopupItem(
                text = stringResource(R.string.project_delete),
                icon = rememberSymbolVector(MiuixIcons.Symbol.Delete),
                contentColor = colors.error,
                onClick = {
                    showMenu = false
                    onDelete()
                },
            )
        }
        TopLayer {
            if (showMoreButton && enabled) {
                GlassTransformPopup(
                    show = showMenu,
                    onDismissRequest = { showMenu = false },
                    anchor = moreAnchor,
                    backdrop = overlayBackdrop,
                    anchorContent = {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.More),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = actionTint,
                        )
                    },
                    content = menuContent,
                )
            } else {
                GlassPopup(
                    show = showMenu && enabled,
                    onDismissRequest = { showMenu = false },
                    anchorBounds = rowBounds,
                    backdrop = overlayBackdrop,
                    content = menuContent,
                )
            }
        }
    }
}

@Composable
private fun PaneProjectEmptyRow(
    enabled: Boolean,
    selectionProgress: () -> Float,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding)
            .graphicsLayer { alpha = 1f - 0.52f * selectionProgress() }
            .heightIn(min = 38.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(
                start = ConversationPanelMetrics.RowHorizontalPadding + ProjectChildIndent,
                end = ConversationPanelMetrics.RowHorizontalPadding,
                top = 6.dp,
                bottom = 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val emptySummaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
        Text(
            text = stringResource(R.string.project_empty_chats),
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 13.sp),
            color = emptySummaryColor.copy(alpha = emptySummaryColor.alpha * 0.75f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PaneProjectMoreRow(
    showingAll: Boolean,
    hiddenCount: Int,
    enabled: Boolean,
    selectionProgress: () -> Float,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding)
            .graphicsLayer { alpha = 1f - 0.52f * selectionProgress() }
            .heightIn(min = 36.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(
                start = ConversationPanelMetrics.RowHorizontalPadding + ProjectChildIndent,
                end = ConversationPanelMetrics.RowHorizontalPadding,
                top = 6.dp,
                bottom = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (showingAll) {
                stringResource(R.string.project_show_less)
            } else {
                stringResource(R.string.project_show_more, hiddenCount)
            },
            style = MiuixTheme.textStyles.footnote1.copy(
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationHistoryRow(
    conversation: ConversationSummaryUi,
    isCurrentConversation: Boolean,
    showProjectBadge: Boolean,
    leadingIndent: Dp = 0.dp,
    selectionMode: Boolean,
    allowContextActions: Boolean = true,
    keepSelectionSlot: Boolean,
    selectionProgress: () -> Float,
    checked: Boolean,
    backdrop: Backdrop?,
    onClick: () -> Unit,
    onContinueInNewConversation: () -> Unit,
    onTogglePin: () -> Unit,
    onRename: () -> Unit,
    onMoveToProject: () -> Unit,
    onRemoveFromProject: () -> Unit,
    onExport: () -> Unit,
    onEnterSelectionMode: () -> Unit,
    onDelete: () -> Unit,
) {
    var showActionMenu by remember { mutableStateOf(false) }
    var rowBounds by remember { mutableStateOf(Rect.Zero) }
    val hapticFeedback = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val moreAnchor = rememberGlassPopupAnchor()
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val isDark = colors.surface.luminance() < 0.5f
    val selected = !selectionMode && isCurrentConversation
    val isHighlighted = if (selectionMode) checked else selected

    // 同色相透明度过渡：避免浅色纯白块与 Color.Transparent（透明黑 #00000000）在 Oklab 插值时经由深灰/黑灰闪现。
    val activeColor = when {
        selectionMode -> colors.primary.copy(alpha = if (isDark) 0.16f else 0.09f)
        isDark -> Color.White.copy(alpha = 0.09f)
        else -> conversationPaneCardColor()
    }
    val highlightAlpha by animateFloatAsState(
        targetValue = if (isHighlighted) 1f else 0f,
        animationSpec = tween(140),
        label = "PaneRowHighlight",
    )
    // 仅按住期间给出轻量按压态；松手切入选中态时立刻归零，避免 MiuixIndication 的 200ms 延迟释放暗层盖在纯白浮块上。
    val pressAlpha by animateFloatAsState(
        targetValue = if (isPressed) {
            if (isDark) 0.06f else 0.045f
        } else {
            0f
        },
        animationSpec = tween(durationMillis = if (isPressed) 60 else 90),
        label = "PaneRowPress",
    )
    val rowBackground = resolvePaneRowBackground(
        activeColor = activeColor,
        highlightAlpha = highlightAlpha,
        pressColor = if (isDark) Color.White else Color.Black,
        pressAlpha = if (isPressed || !selected) pressAlpha else 0f,
    )
    val rowModifier = Modifier.squircleSurface(
        color = rowBackground,
        cornerRadius = ConversationPanelMetrics.RowCornerRadius,
    )

    val titleColor = colors.onSurface
    val summaryColor = colors.onSurfaceVariantSummary
    val accentColor = colors.primary
    val avatarBorderColor = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding),
    ) {
        // 纵向内边距只放在文本列上，保证 Checkbox(26dp) 与更多按钮(28dp) 进出时行高恒定为 46dp，彻底消除列表抖动。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ConversationPanelMetrics.RowMinHeight)
                .onGloballyPositioned { rowBounds = it.boundsInWindow() }
                .then(rowModifier)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                    onLongClick = if (selectionMode || !allowContextActions) {
                        null
                    } else {
                        {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            showActionMenu = true
                        }
                    },
                )
                .padding(
                    start = ConversationPanelMetrics.RowHorizontalPadding + leadingIndent,
                    end = if (isCurrentConversation) 8.dp else ConversationPanelMetrics.RowHorizontalPadding,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (keepSelectionSlot) {
                Box(
                    modifier = Modifier.layout { measurable, constraints ->
                        val p = selectionProgress().coerceIn(0f, 1f)
                        val placeable = measurable.measure(constraints.copy(minWidth = 0))
                        val slotWidth = ((placeable.width + 11.dp.roundToPx()) * p).fastRoundToInt()
                        layout(slotWidth, placeable.height) {
                            placeable.placeRelativeWithLayer(0, 0) {
                                alpha = p
                                val scale = 0.72f + 0.28f * p
                                scaleX = scale
                                scaleY = scale
                            }
                        }
                    },
                ) {
                    Checkbox(
                        state = ToggleableState(checked),
                        onClick = null,
                    )
                }
            }

            if (conversation.characterName != null) {
                CharacterAvatar(
                    name = conversation.characterName,
                    avatarPath = conversation.characterAvatarPath,
                    size = ConversationPanelMetrics.CharacterAvatarSize,
                    shape = CircleShape,
                    borderWidth = 0.5.dp,
                    borderColor = avatarBorderColor,
                )
                Spacer(Modifier.width(ConversationPanelMetrics.CharacterAvatarGap))
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = ConversationPanelMetrics.RowVerticalPadding),
            ) {
                val title = conversation.title.ifBlank { conversation.preview }
                Text(
                    text = title,
                    color = titleColor,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 15.5.sp),
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 标题与角色名相同（如尚未发起首轮对话的角色会话）时不再重复第二行。
                val subtitle = listOfNotNull(
                    conversation.characterName?.takeIf { it != title },
                    conversation.projectName?.takeIf { showProjectBadge },
                ).joinToString(" · ")
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                        color = summaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                conversation.runStatus?.let { status ->
                    Text(
                        text = status,
                        style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            if (conversation.isActiveRun) {
                Box(
                    modifier = Modifier
                        .padding(start = ConversationPanelMetrics.ActiveDotGap)
                        .size(ConversationPanelMetrics.ActiveDotSize)
                        .clip(CircleShape)
                        .background(accentColor),
                )
            }

            if (isCurrentConversation && allowContextActions) {
                val moreLabel = stringResource(R.string.action_more)
                Box(
                    modifier = Modifier
                        .then(if (selectionMode) Modifier.clearAndSetSemantics {} else Modifier)
                        .layout { measurable, constraints ->
                            val p = (1f - selectionProgress()).coerceIn(0f, 1f)
                            val placeable = measurable.measure(constraints.copy(minWidth = 0))
                            val slotWidth = ((placeable.width + 4.dp.roundToPx()) * p).fastRoundToInt()
                            layout(slotWidth, placeable.height) {
                                placeable.placeRelativeWithLayer(slotWidth - placeable.width, 0) {
                                    alpha = p
                                    val scale = 0.75f + 0.25f * p
                                    scaleX = scale
                                    scaleY = scale
                                }
                            }
                        }
                        .glassPopupAnchor(
                            anchor = moreAnchor,
                            cornerRadius = 14.dp,
                        )
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = !selectionMode,
                            role = Role.Button,
                            onClickLabel = moreLabel,
                        ) {
                            showActionMenu = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.More),
                        contentDescription = moreLabel,
                        modifier = Modifier
                            .size(20.dp)
                            .glassPopupAnchorContent(moreAnchor),
                        tint = summaryColor,
                    )
                }
            }
        }

        val pinText = stringResource(
            if (conversation.isPinned) {
                R.string.action_unpin_conversation
            } else {
                R.string.action_pin_conversation
            },
        )
        val renameText = stringResource(R.string.action_rename)
        val moveText = stringResource(R.string.project_move_action)
        val removeFromProjectText = stringResource(R.string.project_remove_action)
        val exportText = stringResource(R.string.action_export)
        val multiSelectText = stringResource(R.string.action_multi_select)
        val deleteText = stringResource(R.string.action_delete)
        val conversationIdCopiedText = stringResource(R.string.conversation_id_copied)
        val overlayBackdrop = currentGlassOverlayBackdrop() ?: backdrop
        val menuContent: @Composable ColumnScope.() -> Unit = {
            GlassPopupItem(
                text = pinText,
                icon = rememberSymbolVector(MiuixIcons.Symbol.Bookmark),
                onClick = {
                    showActionMenu = false
                    onTogglePin()
                },
            )
            GlassPopupItem(
                text = renameText,
                icon = rememberSymbolVector(MiuixIcons.Symbol.Edit),
                onClick = {
                    showActionMenu = false
                    onRename()
                },
            )
            GlassPopupItem(
                text = stringResource(R.string.action_copy_conversation_id),
                icon = rememberSymbolVector(MiuixIcons.Symbol.Copy),
                onClick = {
                    showActionMenu = false
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(
                        ClipData.newPlainText("Eta2 conversation id", "@${conversation.id}"),
                    )
                    Toast.makeText(
                        context,
                        conversationIdCopiedText,
                        Toast.LENGTH_SHORT,
                    ).show()
                },
            )
            GlassPopupItem(
                text = stringResource(R.string.action_continue_in_new_conversation),
                icon = rememberSymbolVector(MiuixIcons.Symbol.NewMessage),
                onClick = {
                    showActionMenu = false
                    onContinueInNewConversation()
                },
            )
            GlassPopupItem(
                text = moveText,
                icon = rememberSymbolVector(MiuixIcons.Symbol.MoveFile),
                onClick = {
                    showActionMenu = false
                    onMoveToProject()
                },
            )
            if (conversation.projectId != null) {
                GlassPopupItem(
                    text = removeFromProjectText,
                    icon = rememberSymbolVector(MiuixIcons.Symbol.Remove2),
                    onClick = {
                        showActionMenu = false
                        onRemoveFromProject()
                    },
                )
            }
            GlassPopupItem(
                text = exportText,
                icon = rememberSymbolVector(MiuixIcons.Symbol.Download),
                onClick = {
                    showActionMenu = false
                    onExport()
                },
            )
            GlassPopupItem(
                text = multiSelectText,
                icon = rememberSymbolVector(MiuixIcons.Symbol.MultiSelect),
                onClick = {
                    showActionMenu = false
                    onEnterSelectionMode()
                },
            )
            HorizontalDivider(
                modifier = Modifier.padding(
                    horizontal = GlassPopupDefaults.DividerPaddingHorizontal,
                    vertical = GlassPopupDefaults.DividerPaddingVertical,
                ),
                thickness = GlassPopupDefaults.DividerThickness,
            )
            GlassPopupItem(
                text = deleteText,
                icon = rememberSymbolVector(MiuixIcons.Symbol.Delete),
                contentColor = MiuixTheme.colorScheme.error,
                onClick = {
                    showActionMenu = false
                    onDelete()
                },
            )
        }
        TopLayer {
            if (selected && !selectionMode && allowContextActions) {
                GlassTransformPopup(
                    show = showActionMenu,
                    onDismissRequest = { showActionMenu = false },
                    anchor = moreAnchor,
                    backdrop = overlayBackdrop,
                    anchorContent = {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.More),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = summaryColor,
                        )
                    },
                    content = menuContent,
                )
            } else {
                GlassPopup(
                    show = showActionMenu && !selectionMode,
                    onDismissRequest = { showActionMenu = false },
                    anchorBounds = rowBounds,
                    backdrop = overlayBackdrop,
                    content = menuContent,
                )
            }
        }
    }
}

@Composable
private fun EmptyConversations(isSearching: Boolean) {
    val primaryTextColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val secondaryTextColor = primaryTextColor.copy(alpha = primaryTextColor.alpha * 0.78f)
    val badgeBg = conversationPaneCardColor()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = ConversationPanelMetrics.PaneHorizontalPadding + 12.dp,
                vertical = ConversationPanelMetrics.EmptyVerticalPadding,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .squircleSurface(color = badgeBg, cornerRadius = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (isSearching) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Search),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = secondaryTextColor,
                )
            } else {
                Icon(
                    imageVector = ConversationPaneIcons.BrandEta,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = secondaryTextColor,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(
                if (isSearching) R.string.conversation_no_results else R.string.conversation_empty,
            ),
            color = primaryTextColor,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
        if (!isSearching) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.conversation_empty_hint),
                color = secondaryTextColor,
                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                textAlign = TextAlign.Center,
            )
        }
    }
}

internal fun resolvePaneRowBackground(
    activeColor: Color,
    highlightAlpha: Float,
    pressColor: Color,
    pressAlpha: Float,
): Color {
    val base = activeColor.copy(alpha = activeColor.alpha * highlightAlpha.coerceIn(0f, 1f))
    val overlayAlpha = pressAlpha.coerceIn(0f, 1f)
    return when {
        overlayAlpha <= 0.001f -> base
        base.alpha <= 0.001f -> pressColor.copy(alpha = overlayAlpha)
        else -> pressColor.copy(alpha = overlayAlpha).compositeOver(base)
    }
}
