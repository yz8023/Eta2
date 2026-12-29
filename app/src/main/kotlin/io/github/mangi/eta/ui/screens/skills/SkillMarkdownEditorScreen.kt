package io.github.mangi.eta.ui.screens.skills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.model.SkillEditorUiState
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun SkillMarkdownEditorScreen(
    state: SkillEditorUiState,
    onBack: () -> Unit,
    onDraftChanged: (String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textState = rememberDraftTextFieldState(state.content, onDraftChanged)
    var showDiscardDialog by remember { mutableStateOf(false) }
    val handleBack = {
        if (state.hasUnsavedChanges && !state.isSaving) showDiscardDialog = true else onBack()
    }
    ScaffoldPage(
        title = stringResource(R.string.skills_editor_title, state.displayTitle),
        onBack = handleBack,
        modifier = modifier,
        overlay = {
            GlassDialog(
                show = showDiscardDialog,
                backdrop = currentGlassOverlayBackdrop(),
                title = stringResource(R.string.skills_editor_discard_title),
                summary = stringResource(R.string.skills_editor_discard_summary),
                onDismissRequest = { showDiscardDialog = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.skills_editor_discard),
                    destructive = true,
                    onCancel = { showDiscardDialog = false },
                    onConfirm = {
                        showDiscardDialog = false
                        onBack()
                    },
                )
            }
        },
    ) {
        item(key = "skill-editor-info") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.skills_editor_summary),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                state.notice?.let { notice ->
                    Text(
                        text = notice,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.error,
                    )
                }
                if (state.source == "builtin") {
                    Text(
                        text = stringResource(R.string.skills_editor_builtin_override_note),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }
        item(key = "skill-editor-body") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            ) {
                if (state.isLoading) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    ) {
                        InfiniteProgressIndicator(size = 24.dp)
                    }
                } else {
                    GlassTextField(
                        state = textState,
                        lineLimits = TextFieldLineLimits.MultiLine(
                            minHeightInLines = 14,
                            maxHeightInLines = 30,
                        ),
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 320.dp, max = 620.dp)
                            .padding(12.dp),
                    )
                }
            }
        }
        item(key = "skill-editor-actions") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(
                    text = stringResource(if (state.isSaving) R.string.skills_editor_saving else R.string.skills_editor_save),
                    enabled = !state.isLoading && !state.isSaving && state.hasUnsavedChanges,
                    onClick = onSave,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.hasUnsavedChanges) {
                    TextButton(
                        text = stringResource(R.string.skills_editor_cancel),
                        enabled = !state.isSaving,
                        onClick = { showDiscardDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
