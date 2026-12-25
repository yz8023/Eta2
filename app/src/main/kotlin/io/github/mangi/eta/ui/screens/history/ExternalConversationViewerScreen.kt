package io.github.mangi.eta.ui.screens.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.model.ExternalConversationMessageUi
import io.github.mangi.eta.ui.model.ExternalConversationViewerState
import io.github.mangi.eta.ui.model.ProjectSummaryUi
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator

/** 浏览外部应用历史，并可导入为 Eta 的新会话以便继续。 */
@Composable
fun ExternalConversationViewerScreen(
    state: ExternalConversationViewerState,
    projects: List<ProjectSummaryUi>,
    onBack: () -> Unit,
    onContinueInEta: () -> Unit,
    onImportToProject: (String) -> Unit,
    onCreateProject: () -> Unit,
    onCopyConversationId: () -> Unit,
) {
    var showingProjects by remember(state.source.id, state.conversationId) { mutableStateOf(false) }
    ScaffoldPage(
        title = state.title.ifBlank { state.source.label },
        onBack = onBack,
    ) {
        if (!state.loading && state.messages.isNotEmpty()) {
            item(key = "external_history_actions") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TextButton(
                        text = stringResource(R.string.external_history_continue),
                        onClick = onContinueInEta,
                        minWidth = 0.dp,
                        minHeight = 36.dp,
                        cornerRadius = 18.dp,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        text = stringResource(R.string.external_history_add_to_project),
                        onClick = { showingProjects = !showingProjects },
                        minWidth = 0.dp,
                        minHeight = 36.dp,
                        cornerRadius = 18.dp,
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        text = stringResource(R.string.external_history_copy_id),
                        onClick = onCopyConversationId,
                        minWidth = 0.dp,
                        minHeight = 36.dp,
                        cornerRadius = 18.dp,
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (showingProjects) {
                        Text(
                            text = stringResource(R.string.external_history_choose_project),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                        )
                        if (projects.isEmpty()) {
                            Text(
                                text = stringResource(R.string.external_history_no_projects),
                                modifier = Modifier.padding(horizontal = 8.dp),
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                            )
                        } else {
                            projects.forEach { project ->
                                TextButton(
                                    text = project.name,
                                    onClick = { onImportToProject(project.id) },
                                    minWidth = 0.dp,
                                    minHeight = 36.dp,
                                    cornerRadius = 18.dp,
                                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        TextButton(
                            text = stringResource(R.string.external_history_create_project),
                            onClick = onCreateProject,
                            minWidth = 0.dp,
                            minHeight = 36.dp,
                            cornerRadius = 18.dp,
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text(
                        text = stringResource(R.string.external_history_import_note),
                        modifier = Modifier.padding(horizontal = 8.dp),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                    )
                }
            }
        }
        if (state.loading) {
            item(key = "external_history_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (state.messages.isEmpty()) {
            item(key = "external_history_empty") {
                Text(
                    text = stringResource(R.string.conversation_history_empty),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
            }
        } else {
            items(
                items = state.messages,
                key = { it.id.ifBlank { it.role + it.content.hashCode().toString() } },
            ) { message ->
                ExternalMessageBubble(message = message)
            }
        }
    }
}

@Composable
private fun ExternalMessageBubble(message: ExternalConversationMessageUi) {
    val role = message.role.lowercase()
    val isUser = role == "user"
    val isTool = role == "tool" || role == "tool_result" || role == "function"
    val background = when {
        isUser -> MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
        isTool -> MiuixTheme.colorScheme.secondary.copy(alpha = 0.10f)
        else -> MiuixTheme.colorScheme.surfaceContainerHigh
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Text(
            text = when {
                isUser -> stringResource(R.string.conversation_role_user)
                isTool -> message.toolName?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.conversation_role_tool)
                else -> stringResource(R.string.conversation_role_assistant)
            },
            style = MiuixTheme.textStyles.footnote2,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.55f),
        )
        Text(
            text = message.content,
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(background)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
}
