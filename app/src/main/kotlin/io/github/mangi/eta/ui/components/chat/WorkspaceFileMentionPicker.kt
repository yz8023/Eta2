package io.github.mangi.eta.ui.components.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.ui.state.WorkspaceAreaRepository
import io.github.mangi.eta.ui.state.WorkspaceEntry
import io.github.mangi.eta.ui.state.WorkspaceFileStore
import io.github.mangi.eta.ui.state.ConversationIdMention
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class WorkspaceMentionSpan(
    val start: Int,
    val end: Int,
    val query: String,
)

private data class WorkspaceMentionIndex(
    val rootPath: String,
    val areaTitle: String,
    val files: List<WorkspaceEntry>,
)

@Composable
internal fun WorkspaceFileMentionPicker(
    textFieldState: TextFieldState,
    conversationId: String?,
    activeProjectId: String?,
    onAttachFilePath: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val text = textFieldState.text.toString()
    val fieldSelection = textFieldState.selection
    val mention = remember(text, fieldSelection.start, fieldSelection.end) {
        if (fieldSelection.collapsed) findWorkspaceMention(text, fieldSelection.start) else null
    }
    var index by remember(conversationId, activeProjectId) {
        mutableStateOf<WorkspaceMentionIndex?>(null)
    }
    var indexedAt by remember(conversationId, activeProjectId) { mutableLongStateOf(0L) }
    var isLoading by remember(conversationId, activeProjectId) { mutableStateOf(false) }
    var indexUnavailable by remember(conversationId, activeProjectId) { mutableStateOf(false) }

    // Index filenames only, and only after the user types @. The cached listing is refreshed when
    // the picker is reopened after its short TTL; typing additional characters never rescans.
    LaunchedEffect(mention != null, conversationId, activeProjectId) {
        if (mention == null) return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (indexedAt > 0L && now - indexedAt < INDEX_TTL_MS) return@LaunchedEffect
        isLoading = true
        val loaded = runCatching {
            withContext(Dispatchers.IO) {
                val area = WorkspaceAreaRepository.list(context, conversationId, activeProjectId)
                    .firstOrNull()
                    ?: return@withContext null
                if (area.requiresRoot && !RootAccess.isGranted) return@withContext null
                val store = WorkspaceFileStore(
                    context,
                    rootPath = area.path,
                    createRootIfMissing = area.id == "eta-workspace",
                )
                WorkspaceMentionIndex(
                    rootPath = store.rootPath,
                    areaTitle = area.title,
                    files = store.listFilesRecursively(),
                )
            }
        }.getOrNull()
        index = loaded
        indexUnavailable = loaded == null
        indexedAt = System.currentTimeMillis()
        isLoading = false
    }

    val query = mention?.query.orEmpty().trim()
    val matches = remember(index, query) {
        val files = index?.files.orEmpty()
        val ranked = if (query.isBlank()) {
            files
        } else {
            files.filter { it.path.contains(query, ignoreCase = true) }
                .sortedWith(
                    compareBy<WorkspaceEntry> {
                        when {
                            it.name.startsWith(query, ignoreCase = true) -> 0
                            it.path.startsWith(query, ignoreCase = true) -> 1
                            else -> 2
                        }
                    }.thenBy { it.path.lowercase() },
                )
        }
        ranked.take(MAX_SUGGESTIONS)
    }
    val visible = mention != null && (
        isLoading || index != null || indexUnavailable
    )

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 196.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val areaTitle = index?.areaTitle
            Text(
                text = if (areaTitle.isNullOrBlank()) {
                    stringResource(R.string.chat_workspace_mention_title)
                } else {
                    stringResource(R.string.chat_workspace_mention_title) + " · " + areaTitle
                },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
            when {
                isLoading -> MentionStatusRow(stringResource(R.string.chat_workspace_mention_loading))
                indexUnavailable ->
                    MentionStatusRow(stringResource(R.string.chat_workspace_mention_unavailable))
                matches.isEmpty() ->
                    MentionStatusRow(stringResource(R.string.chat_workspace_mention_empty))
                else -> matches.forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                val span = mention ?: return@clickable
                                textFieldState.edit {
                                    replace(span.start, span.end, "")
                                    selection = TextRange(span.start)
                                }
                                val rootPath = index?.rootPath ?: return@clickable
                                onAttachFilePath(File(rootPath, entry.path).absolutePath)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Text(
                            text = entry.path,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MentionStatusRow(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
    )
}

private fun findWorkspaceMention(text: String, cursor: Int): WorkspaceMentionSpan? {
    if (cursor !in 1..text.length) return null
    val lineStart = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).let {
        if (it < 0) 0 else it + 1
    }
    val start = text.lastIndexOf('@', (cursor - 1).coerceAtLeast(0))
    if (start < lineStart) return null
    if (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] == '_')) return null
    val rawToken = text.substring(start, cursor)
    if (ConversationIdMention.parse(rawToken) != null) return null
    return WorkspaceMentionSpan(
        start = start,
        end = cursor,
        query = text.substring(start + 1, cursor),
    )
}

private const val INDEX_TTL_MS = 30_000L
private const val MAX_SUGGESTIONS = 7
