package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.config.AgentCollaborationMode
import io.github.mangi.eta.config.AgentGoalStatus
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.TopLayer
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Bookmark
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AgentCollaborationModeChip(
    mode: AgentCollaborationMode,
    goalObjective: String,
    goalStatus: AgentGoalStatus,
    enabled: Boolean,
    glassBackdrop: top.yukonga.miuix.kmp.blur.Backdrop?,
    inputContainerTopPx: Float,
    onModeChange: (AgentCollaborationMode) -> Unit,
    onEditGoal: () -> Unit,
    onCompleteGoal: () -> Unit,
    onAddOptimizationPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    var chipTopPx by remember { mutableFloatStateOf(0f) }
    var chipBottomPx by remember { mutableFloatStateOf(0f) }
    var measuredPopupHeightPx by remember { mutableFloatStateOf(0f) }
    val popupAnchor = rememberGlassPopupAnchor()
    val popupLayout = rememberInputBarPopupLayout(
        inputContainerTopPx = inputContainerTopPx,
        anchorTopPx = chipTopPx,
        anchorBottomPx = chipBottomPx,
        measuredHeightPx = measuredPopupHeightPx,
    )
    val colors = MiuixTheme.colorScheme
    val selected = mode != AgentCollaborationMode.DEFAULT
    val isDark = colors.surface.luminance() < 0.5f
    val activeColor = if (isDark) Color(0xFF9BBBA2) else Color(0xFF557D61)
    val contentColor = if (selected) activeColor else {
        colors.onSurface.copy(alpha = if (isDark) 0.66f else 0.62f)
    }
    val label = stringResource(mode.labelResource())
    val accessibilityLabel = stringResource(R.string.chat_collaboration_mode_accessibility, label)
    val modeIcon = when (mode) {
        AgentCollaborationMode.DEFAULT -> MiuixIcons.Symbol.Play
        AgentCollaborationMode.TEAM -> MiuixIcons.Symbol.Folder
        AgentCollaborationMode.TASK_BOARD -> MiuixIcons.Symbol.ListView
        AgentCollaborationMode.PLAN -> MiuixIcons.Symbol.Notes
        AgentCollaborationMode.GOAL -> MiuixIcons.Symbol.Bookmark
    }
    val chipContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    if (selected) activeColor.copy(alpha = if (isDark) 0.20f else 0.11f)
                    else Color.Transparent,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = rememberSymbolPainter(modeIcon),
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = contentColor,
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 2.dp, bottom = 2.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(activeColor),
                )
            }
        }
    }
    IconButton(
        onClick = { showPopup = true },
        enabled = enabled,
        minWidth = ChatInputActionSize,
        minHeight = ChatInputActionSize,
        modifier = modifier
            .glassPopupAnchor(anchor = popupAnchor, cornerRadius = 17.dp)
            .onGloballyPositioned {
                val bounds = it.boundsInWindow()
                chipTopPx = bounds.top
                chipBottomPx = bounds.bottom
            }
            .semantics { contentDescription = accessibilityLabel }
    ) {
        chipContent()
    }
    TopLayer {
        GlassTransformPopup(
            show = showPopup && enabled,
            onDismissRequest = { showPopup = false },
            anchor = popupAnchor,
            backdrop = currentGlassOverlayBackdrop() ?: glassBackdrop,
            gap = popupLayout.gap,
            sizing = GlassPopupSizing(maxHeight = popupLayout.maxHeight),
            onMeasured = { measuredPopupHeightPx = it.height },
            anchorContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .clip(CircleShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    chipContent()
                }
            },
        ) {
            Text(
                text = stringResource(R.string.chat_collaboration_mode_help),
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier
                    .widthIn(max = 280.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
            CollaborationModeMenuItem(
                text = stringResource(R.string.chat_collaboration_mode_default),
                selected = mode == AgentCollaborationMode.DEFAULT,
                onClick = {
                    showPopup = false
                    onModeChange(AgentCollaborationMode.DEFAULT)
                },
            )
            CollaborationModeMenuItem(
                text = stringResource(R.string.chat_collaboration_mode_team),
                summary = stringResource(R.string.chat_collaboration_mode_team_summary),
                selected = mode == AgentCollaborationMode.TEAM,
                onClick = {
                    showPopup = false
                    onModeChange(AgentCollaborationMode.TEAM)
                },
            )
            CollaborationModeMenuItem(
                text = stringResource(R.string.chat_collaboration_mode_task_board),
                summary = stringResource(R.string.chat_collaboration_mode_task_board_summary),
                selected = mode == AgentCollaborationMode.TASK_BOARD,
                onClick = {
                    showPopup = false
                    onModeChange(AgentCollaborationMode.TASK_BOARD)
                },
            )
            CollaborationModeMenuItem(
                text = stringResource(R.string.chat_collaboration_mode_plan),
                summary = stringResource(R.string.chat_collaboration_mode_plan_summary),
                selected = mode == AgentCollaborationMode.PLAN,
                onClick = {
                    showPopup = false
                    onModeChange(AgentCollaborationMode.PLAN)
                },
            )
            CollaborationModeMenuItem(
                text = stringResource(R.string.chat_collaboration_mode_goal),
                summary = stringResource(R.string.chat_collaboration_mode_goal_summary),
                selected = mode == AgentCollaborationMode.GOAL,
                onClick = {
                    showPopup = false
                    onModeChange(AgentCollaborationMode.GOAL)
                },
            )
            Text(
                text = stringResource(R.string.chat_optimization_presets_title),
                style = MiuixTheme.textStyles.footnote2,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 2.dp),
            )
            OptimizationPresetMenuItem(
                titleResource = R.string.chat_optimization_speed_title,
                summaryResource = R.string.chat_optimization_speed_summary,
                promptResource = R.string.chat_optimization_speed_prompt,
                onSelect = { prompt ->
                    showPopup = false
                    onAddOptimizationPrompt(prompt)
                },
            )
            OptimizationPresetMenuItem(
                titleResource = R.string.chat_optimization_code_size_title,
                summaryResource = R.string.chat_optimization_code_size_summary,
                promptResource = R.string.chat_optimization_code_size_prompt,
                onSelect = { prompt ->
                    showPopup = false
                    onAddOptimizationPrompt(prompt)
                },
            )
            OptimizationPresetMenuItem(
                titleResource = R.string.chat_optimization_property_tests_title,
                summaryResource = R.string.chat_optimization_property_tests_summary,
                promptResource = R.string.chat_optimization_property_tests_prompt,
                onSelect = { prompt ->
                    showPopup = false
                    onAddOptimizationPrompt(prompt)
                },
            )
            OptimizationPresetMenuItem(
                titleResource = R.string.chat_optimization_invariants_title,
                summaryResource = R.string.chat_optimization_invariants_summary,
                promptResource = R.string.chat_optimization_invariants_prompt,
                onSelect = { prompt ->
                    showPopup = false
                    onAddOptimizationPrompt(prompt)
                },
            )
            if (
                mode == AgentCollaborationMode.GOAL ||
                (goalObjective.isNotBlank() && goalStatus != AgentGoalStatus.COMPLETED)
            ) {
                GlassPopupItem(
                    text = stringResource(R.string.chat_goal_edit),
                    selected = false,
                    onClick = {
                        showPopup = false
                        onEditGoal()
                    },
                )
            }
            if (goalObjective.isNotBlank() && goalStatus != AgentGoalStatus.COMPLETED) {
                GlassPopupItem(
                    text = stringResource(R.string.chat_goal_complete),
                    selected = false,
                    onClick = {
                        showPopup = false
                        onCompleteGoal()
                    },
                )
            }
        }
    }
}

@Composable
private fun OptimizationPresetMenuItem(
    titleResource: Int,
    summaryResource: Int,
    promptResource: Int,
    onSelect: (String) -> Unit,
) {
    val title = stringResource(titleResource)
    val summary = stringResource(summaryResource)
    val prompt = stringResource(promptResource)
    CollaborationModeMenuItem(
        text = title,
        summary = summary,
        selected = false,
        onClick = { onSelect(prompt) },
    )
}

@Composable
private fun CollaborationModeMenuItem(
    text: String,
    selected: Boolean,
    summary: String? = null,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        GlassPopupItem(text = text, selected = selected, onClick = onClick)
        summary?.let {
            Text(
                text = it,
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
            )
        }
    }
}

@Composable
internal fun CollaborationGoalBanner(
    mode: AgentCollaborationMode,
    status: AgentGoalStatus,
    objective: String,
    checkpoint: String,
    enabled: Boolean,
    onEdit: () -> Unit,
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(
                    when {
                        status == AgentGoalStatus.PAUSED -> R.string.chat_goal_status_paused
                        mode == AgentCollaborationMode.PLAN -> R.string.chat_goal_status_plan
                        else -> R.string.chat_goal_status_active
                    },
                ),
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp),
                color = colors.primary,
                maxLines = 1,
            )
            Text(
                text = objective,
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            checkpoint.takeIf(String::isNotBlank)?.let {
                Text(
                    text = stringResource(R.string.chat_goal_checkpoint_preview, it),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp),
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.chat_goal_edit),
            style = MiuixTheme.textStyles.footnote1,
            color = if (enabled) colors.primary else colors.onSurfaceVariantSummary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, role = Role.Button, onClick = onEdit)
                .padding(horizontal = 6.dp, vertical = 8.dp),
        )
        Text(
            text = stringResource(R.string.chat_goal_complete),
            style = MiuixTheme.textStyles.footnote1,
            color = if (enabled) colors.error else colors.onSurfaceVariantSummary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, role = Role.Button, onClick = onComplete)
                .padding(horizontal = 6.dp, vertical = 8.dp),
        )
    }
}

@Composable
internal fun AgentGoalEditorDialog(
    show: Boolean,
    objective: String,
    checkpoint: String,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    val objectiveState = remember(show) { TextFieldState(objective) }
    val checkpointState = remember(show) { TextFieldState(checkpoint) }
    GlassDialog(
        show = show,
        backdrop = currentGlassOverlayBackdrop(),
        title = stringResource(R.string.chat_goal_editor_title),
        summary = stringResource(R.string.chat_goal_editor_summary),
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassTextField(
                state = objectiveState,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 6),
                label = stringResource(R.string.chat_goal_objective_label),
                modifier = Modifier.fillMaxWidth(),
            )
            GlassTextField(
                state = checkpointState,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 4),
                label = stringResource(R.string.chat_goal_checkpoint_label),
                modifier = Modifier.fillMaxWidth(),
            )
            DialogActions(
                confirmText = stringResource(R.string.chat_goal_save),
                onCancel = onDismiss,
                onConfirm = {
                    onSave(objectiveState.text.toString(), checkpointState.text.toString())
                },
            )
        }
    }
}

private fun AgentCollaborationMode.labelResource(): Int = when (this) {
    AgentCollaborationMode.DEFAULT -> R.string.chat_collaboration_mode_default
    AgentCollaborationMode.TEAM -> R.string.chat_collaboration_mode_team
    AgentCollaborationMode.TASK_BOARD -> R.string.chat_collaboration_mode_task_board
    AgentCollaborationMode.PLAN -> R.string.chat_collaboration_mode_plan
    AgentCollaborationMode.GOAL -> R.string.chat_collaboration_mode_goal
}
