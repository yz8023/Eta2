package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.MoreConnections
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ConversationKnowledgeGraphChip(
    selectedNodeCount: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val label = if (selectedNodeCount <= 0) {
        androidx.compose.ui.res.stringResource(R.string.chat_memory_graph_chip)
    } else {
        androidx.compose.ui.res.stringResource(R.string.chat_memory_graph_chip_selected, selectedNodeCount)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(
                if (selectedNodeCount <= 0) colors.onSurface.copy(alpha = if (isDark) 0.06f else 0.038f)
                else colors.primary.copy(alpha = if (isDark) 0.18f else 0.10f),
            )
            .border(
                width = 0.5.dp,
                color = if (selectedNodeCount <= 0) {
                    colors.onSurface.copy(alpha = if (isDark) 0.10f else 0.065f)
                } else {
                    colors.primary.copy(alpha = if (isDark) 0.30f else 0.22f)
                },
                shape = CircleShape,
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = label }
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.MoreConnections),
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = if (selectedNodeCount <= 0) colors.onSurface.copy(alpha = 0.72f) else colors.primary,
        )
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
            color = if (selectedNodeCount <= 0) colors.onSurface.copy(alpha = 0.68f) else colors.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun AgentKnowledgeMemorySelectionStrip(
    titles: List<String>,
    enabled: Boolean = true,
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
            enabled = enabled,
            onClick = onClear,
            minHeight = 30.dp,
        )
    }
}
