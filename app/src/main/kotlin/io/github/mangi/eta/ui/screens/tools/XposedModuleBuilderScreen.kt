package io.github.mangi.eta.ui.screens.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind
import io.github.mangi.eta.ui.components.PageBottomSpacer
import io.github.mangi.eta.ui.components.PageScaffold
import io.github.mangi.eta.ui.components.chat.AgentAppPickerDialog
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun XposedModuleBuilderScreen(
    onBack: () -> Unit,
    onGenerate: (AgentFileReference) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedAppLabel by rememberSaveable { mutableStateOf("") }
    var selectedAppPackage by rememberSaveable { mutableStateOf("") }
    var selectedAppPath by rememberSaveable { mutableStateOf("") }
    val selectedApp = remember(selectedAppLabel, selectedAppPackage, selectedAppPath) {
        if (selectedAppPackage.isBlank() || selectedAppPath.isBlank()) {
            null
        } else {
            AgentFileReference(
                displayName = selectedAppLabel.ifBlank { selectedAppPackage },
                absolutePath = selectedAppPath,
                kind = AgentFileReferenceKind.App,
                packageName = selectedAppPackage,
            )
        }
    }
    var showAppPicker by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val isContentScrolled by remember {
        derivedStateOf { listState.canScrollBackward }
    }

    PageScaffold(
        title = stringResource(R.string.xposed_module_builder_title),
        onBack = onBack,
        modifier = modifier,
        isContentScrolled = isContentScrolled,
    ) { padding, scrollBehavior, sidePadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .horizontalCutoutPadding()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = sidePadding,
                top = padding.calculateTopPadding(),
                end = sidePadding,
                bottom = padding.calculateBottomPadding(),
            ),
        ) {
            item(key = "target-app") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(top = 8.dp, bottom = 12.dp),
                ) {
                    ArrowPreference(
                        title = selectedApp?.displayName
                            ?: stringResource(R.string.xposed_module_builder_select_app),
                        summary = selectedApp?.packageName
                            ?: stringResource(R.string.xposed_module_builder_select_app_summary),
                        onClick = { showAppPicker = true },
                    )
                }
            }
            item(key = "default-scope") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.xposed_module_builder_default_scope),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.xposed_module_builder_test_scope),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
            item(key = "generate") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        TextButton(
                            text = stringResource(R.string.xposed_module_builder_generate),
                            enabled = selectedApp?.packageName?.isNotBlank() == true,
                            onClick = { selectedApp?.let(onGenerate) },
                            minHeight = 48.dp,
                            insideMargin = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                        )
                    }
                }
            }
            item(key = "bottom-spacer") {
                PageBottomSpacer()
            }
        }
    }

    AgentAppPickerDialog(
        show = showAppPicker,
        onDismiss = { showAppPicker = false },
        onSelect = {
            selectedAppLabel = it.displayName
            selectedAppPackage = it.packageName.orEmpty()
            selectedAppPath = it.absolutePath
        },
    )
}
