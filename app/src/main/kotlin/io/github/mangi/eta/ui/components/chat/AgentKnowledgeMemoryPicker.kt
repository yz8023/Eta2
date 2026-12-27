package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraph
import io.github.mangi.eta.agent.memory.AgentKnowledgeGraphNode
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AgentKnowledgeMemoryChip(
    graph: AgentKnowledgeGraph,
    selectedNodeIds: List<String>,
    enabled: Boolean,
    onApply: (List<String>) -> Unit,
    onOpenMemory: () -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    var draftIds by remember { mutableStateOf(emptySet<String>()) }
    val selected = selectedNodeIds.toSet()
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val label = if (selected.isEmpty()) {
        androidx.compose.ui.res.stringResource(R.string.chat_memory_graph_chip)
    } else {
        androidx.compose.ui.res.stringResource(R.string.chat_memory_graph_chip_selected, selected.size)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 30.dp)
            .clip(CircleShape)
            .background(
                if (selected.isEmpty()) colors.onSurface.copy(alpha = if (isDark) 0.06f else 0.038f)
                else colors.primary.copy(alpha = if (isDark) 0.18f else 0.10f),
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    draftIds = selected
                    showPicker = true
                },
            )
            .semantics { contentDescription = label }
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
            color = if (selected.isEmpty()) colors.onSurface.copy(alpha = 0.68f) else colors.primary,
            maxLines = 1,
        )
    }

    GlassDialog(
        show = showPicker,
        backdrop = currentGlassOverlayBackdrop(),
        title = androidx.compose.ui.res.stringResource(R.string.chat_memory_graph_picker_title),
        summary = androidx.compose.ui.res.stringResource(R.string.chat_memory_graph_picker_summary),
        onDismissRequest = { showPicker = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (graph.nodes.isEmpty()) {
                Text(
                    text = androidx.compose.ui.res.stringResource(R.string.chat_memory_graph_empty),
                    style = MiuixTheme.textStyles.body2,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                TextButton(
                    text = androidx.compose.ui.res.stringResource(R.string.chat_memory_graph_open_memory),
                    onClick = {
                        showPicker = false
                        onOpenMemory()
                    },
                    minHeight = 36.dp,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(graph.nodes, key = AgentKnowledgeGraphNode::id) { node ->
                        val isSelected = node.id in draftIds
                        val excerpt = node.body.lineSequence()
                            .firstOrNull { it.isNotBlank() }
                            .orEmpty()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) colors.primary.copy(alpha = if (isDark) 0.16f else 0.08f)
                                    else colors.surfaceContainer,
                                )
                                .clickable(
                                    role = Role.Button,
                                    onClick = {
                                        draftIds = if (isSelected) draftIds - node.id else draftIds + node.id
                                    },
                                )
                                .padding(
                                    start = (12 + node.level.coerceAtMost(4) * 8).dp,
                                    end = 12.dp,
                                    top = 9.dp,
                                    bottom = 9.dp,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (isSelected) "✓" else "○",
                                style = MiuixTheme.textStyles.body2,
                                color = if (isSelected) colors.primary else colors.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = node.title,
                                    style = MiuixTheme.textStyles.body2,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = excerpt.ifBlank {
                                        androidx.compose.ui.res.stringResource(R.string.chat_memory_graph_no_excerpt)
                                    },
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = colors.onSurfaceVariantSummary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            DialogActions(
                confirmText = androidx.compose.ui.res.stringResource(
                    if (draftIds.isEmpty()) R.string.chat_memory_graph_apply_none
                    else R.string.chat_memory_graph_apply,
                ),
                onCancel = { showPicker = false },
                onConfirm = {
                    showPicker = false
                    onApply(graph.nodes.map { it.id }.filter { it in draftIds })
                },
            )
        }
    }
}

@Composable
internal fun AgentKnowledgeMemorySelectionStrip(
    titles: List<String>,
    onClear: () -> Unit,
) {
    if (titles.isEmpty()) return
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.primary.copy(alpha = 0.08f))
            .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = androidx.compose.ui.res.stringResource(
                R.string.chat_memory_graph_pending,
                titles.joinToString("、"),
            ),
            style = MiuixTheme.textStyles.footnote2,
            color = colors.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            text = androidx.compose.ui.res.stringResource(R.string.chat_memory_graph_clear),
            onClick = onClear,
            minHeight = 30.dp,
        )
    }
}
