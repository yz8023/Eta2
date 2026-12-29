package io.github.mangi.eta.ui.screens.skills

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.AgentSkillsAction
import io.github.mangi.eta.ui.model.AgentSkillsUiState
import io.github.mangi.eta.ui.model.ExternalSkillAppUi
import io.github.mangi.eta.ui.model.SkillItemUi
import io.github.mangi.eta.ui.model.canDeleteUserSkill
import io.github.mangi.eta.ui.model.displayTitle
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Compress
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AgentSkillsScreen(
    state: AgentSkillsUiState,
    onAction: (AgentSkillsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    state.editor?.let { editor ->
        SkillMarkdownEditorScreen(
            state = editor,
            onBack = { onAction(AgentSkillsAction.CancelSkillEditor) },
            onDraftChanged = { onAction(AgentSkillsAction.EditSkillDraft(it)) },
            onSave = { onAction(AgentSkillsAction.SaveSkillDraft) },
            modifier = modifier,
        )
        return
    }
    var deleteTarget by remember { mutableStateOf<SkillItemUi?>(null) }
    var retainedDeleteTarget by remember { mutableStateOf<SkillItemUi?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var exportSkillId by remember { mutableStateOf<String?>(null) }
    if (deleteTarget != null) retainedDeleteTarget = deleteTarget
    var retainedReplacement by remember { mutableStateOf(state.replacement) }
    if (state.replacement != null) retainedReplacement = state.replacement
    var retainedNotice by remember { mutableStateOf(state.notice) }
    if (state.notice != null) retainedNotice = state.notice
    val operationPending = state.isImporting || state.busySkillId != null
    val zipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onAction(AgentSkillsAction.ImportZip(uri.toString()))
    }
    val openZipPicker = {
        zipPicker.launch(
            arrayOf(
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream",
            ),
        )
    }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val skillId = exportSkillId
        exportSkillId = null
        if (uri != null && skillId != null) {
            onAction(AgentSkillsAction.ExportSkillZip(skillId, uri.toString()))
        }
    }

    val packageState = remember { TextFieldState() }
    val installed = state.skills.filter { it.installed }
    val builtinInstalled = installed.filter { it.source == "builtin" }
    val userInstalled = installed.filter { it.canDeleteUserSkill }
    val removed = state.skills.filter { !it.installed }

    ScaffoldPage(
        title = stringResource(R.string.route_skills),
        onBack = { onAction(AgentSkillsAction.NavigateBack) },
        modifier = modifier,
        overlay = {
            val overlayBackdrop = currentGlassOverlayBackdrop()
            val activeReplacement = state.replacement ?: retainedReplacement
            GlassDialog(
                show = state.replacement != null,
                backdrop = overlayBackdrop,
                title = stringResource(R.string.ui_replace_user_skills_250e98),
                summary = activeReplacement?.let { replacement ->
                    stringResource(R.string.skills_replace_summary, replacement.name, replacement.id)
                },
                onDismissRequest = { onAction(AgentSkillsAction.CancelZipReplacement) },
                onDismissFinished = { if (state.replacement == null) retainedReplacement = null },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.skills_replace),
                    confirmEnabled = !operationPending && activeReplacement != null,
                    onCancel = { onAction(AgentSkillsAction.CancelZipReplacement) },
                    onConfirm = { onAction(AgentSkillsAction.ConfirmZipReplacement) },
                )
            }

            val activeDeleteSkill = deleteTarget ?: retainedDeleteTarget
            GlassDialog(
                show = deleteTarget != null,
                backdrop = overlayBackdrop,
                title = stringResource(R.string.ui_delete_user_skills_f319a9),
                summary = activeDeleteSkill?.let { skill ->
                    stringResource(R.string.skills_delete_summary, skill.displayTitle)
                },
                onDismissRequest = { deleteTarget = null },
                onDismissFinished = { if (deleteTarget == null) retainedDeleteTarget = null },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.ui_delete_3755f5),
                    destructive = true,
                    confirmEnabled = !operationPending && activeDeleteSkill != null,
                    onCancel = { deleteTarget = null },
                    onConfirm = {
                        val target = activeDeleteSkill
                        deleteTarget = null
                        if (target != null) onAction(AgentSkillsAction.DeleteSkill(target.id))
                    },
                )
            }

            GlassDialog(
                show = confirmDeleteAll,
                backdrop = overlayBackdrop,
                title = stringResource(R.string.skills_delete_all_title),
                summary = stringResource(R.string.skills_delete_all_summary),
                onDismissRequest = { confirmDeleteAll = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.ui_delete_3755f5),
                    destructive = true,
                    confirmEnabled = !operationPending,
                    onCancel = { confirmDeleteAll = false },
                    onConfirm = {
                        confirmDeleteAll = false
                        onAction(AgentSkillsAction.DeleteAllUserSkills)
                    },
                )
            }

            val activeNotice = state.notice ?: retainedNotice
            GlassDialog(
                show = state.notice != null,
                backdrop = overlayBackdrop,
                title = activeNotice?.title,
                summary = activeNotice?.message,
                onDismissRequest = { onAction(AgentSkillsAction.DismissNotice) },
                onDismissFinished = { if (state.notice == null) retainedNotice = null },
            ) {
                GlassDialogButton(
                    onClick = { onAction(AgentSkillsAction.DismissNotice) },
                    role = if (activeNotice?.isError == true) {
                        GlassDialogButtonRole.Normal
                    } else {
                        GlassDialogButtonRole.Primary
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.ui_knew_cb63c6),
                        style = MiuixTheme.textStyles.button,
                    )
                }
            }
        },
    ) {
        item(key = "zip-import") {
            SmallTitle(stringResource(R.string.ui_install_087db6))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = if (state.isImporting) stringResource(R.string.skills_checking_package) else stringResource(R.string.skills_import_zip),
                    summary = if (state.isImporting) {
                        stringResource(R.string.skills_installing_package)
                    } else {
                        stringResource(R.string.skills_choose_package)
                    },
                    endActions = {
                        if (state.isImporting) {
                            InfiniteProgressIndicator(size = 20.dp)
                        }
                    },
                    enabled = !operationPending,
                    onClick = openZipPicker,
                )
            }
        }

        item(key = "skill-quick-actions") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        text = stringResource(R.string.skills_enable_all),
                        enabled = !operationPending,
                        onClick = { onAction(AgentSkillsAction.SetAllSkillsEnabled(true)) },
                    )
                    Spacer(Modifier.width(4.dp))
                    TextButton(
                        text = stringResource(R.string.skills_disable_all),
                        enabled = !operationPending,
                        onClick = { onAction(AgentSkillsAction.SetAllSkillsEnabled(false)) },
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        text = stringResource(R.string.skills_delete_all),
                        enabled = !operationPending && state.skills.any { it.canDeleteUserSkill },
                        onClick = { confirmDeleteAll = true },
                    )
                }
            }
        }

        item(key = "external-import") {
            SmallTitle(stringResource(R.string.skills_import_from_other_apps))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.skills_import_from_other_apps_summary),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassTextField(
                            state = packageState,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            label = stringResource(R.string.skills_external_package_hint),
                            enabled = !operationPending && !state.isScanningExternal,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            text = stringResource(R.string.skills_scan),
                            enabled = !operationPending && !state.isScanningExternal,
                            onClick = {
                                val packageName = packageState.text.toString().trim()
                                onAction(
                                    AgentSkillsAction.ScanExternalSkills(
                                        packageName.takeIf(String::isNotBlank),
                                    ),
                                )
                            },
                        )
                    }
                    if (state.isScanningExternal) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            InfiniteProgressIndicator(size = 20.dp)
                            Text(
                                text = stringResource(R.string.skills_external_scanning),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                    if (state.isRequestingRoot) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            InfiniteProgressIndicator(size = 20.dp)
                            Text(
                                text = stringResource(R.string.skills_requesting_root),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                    if (state.externalRootRequired) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.skills_external_root_required),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                text = stringResource(R.string.skills_request_root),
                                enabled = !operationPending && !state.isScanningExternal && !state.isRequestingRoot,
                                onClick = { onAction(AgentSkillsAction.RequestRootAndScanExternalSkills) },
                            )
                        }
                    }
                    if (!state.isScanningExternal && !state.isRequestingRoot &&
                        !state.externalRootRequired && state.externalApps.isEmpty()
                    ) {
                        Text(
                            text = stringResource(R.string.skills_external_not_found),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    state.externalApps.forEach { app ->
                        ExternalSkillAppRow(
                            app = app,
                            enabled = !operationPending && !state.isScanningExternal,
                            onImport = {
                                onAction(AgentSkillsAction.ImportExternalSkills(app.packageName))
                            },
                        )
                    }
                }
            }
        }

        if (builtinInstalled.isNotEmpty()) {
            item(key = "builtin") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmallTitle(
                        text = stringResource(R.string.ui_built_in_skills_1ceedf),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = stringResource(R.string.skills_restore_defaults),
                        enabled = !operationPending,
                        onClick = { onAction(AgentSkillsAction.ReinstallAllBuiltins) },
                    )
                }
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    builtinInstalled.forEach { skill ->
                        key(skill.id) {
                            SkillSwitchRow(
                                skill = skill,
                                enabled = !operationPending,
                                onToggle = { enabled ->
                                    onAction(AgentSkillsAction.ToggleSkill(skill.id, enabled))
                                },
                                onDelete = { deleteTarget = skill },
                                onExport = {
                                    exportSkillId = skill.id
                                    exportLauncher.launch("${skill.id}.zip")
                                },
                                onEdit = { onAction(AgentSkillsAction.OpenEditor(skill.id)) },
                            )
                        }
                    }
                }
            }
        }

        if (userInstalled.isNotEmpty()) {
            item(key = "user") {
                SmallTitle(stringResource(R.string.ui_user_skills_748e7f))
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    userInstalled.forEach { skill ->
                        key(skill.id) {
                            SkillSwitchRow(
                                skill = skill,
                                enabled = !operationPending,
                                onToggle = { enabled ->
                                    onAction(AgentSkillsAction.ToggleSkill(skill.id, enabled))
                                },
                                onDelete = { deleteTarget = skill },
                                onExport = {
                                    exportSkillId = skill.id
                                    exportLauncher.launch("${skill.id}.zip")
                                },
                                onEdit = { onAction(AgentSkillsAction.OpenEditor(skill.id)) },
                            )
                        }
                    }
                }
            }
        }

        if (removed.isNotEmpty()) {
            item(key = "removed") {
                SmallTitle(stringResource(R.string.ui_removed_4e5c49))
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    removed.forEach { skill ->
                        key(skill.id) {
                            BasicComponent(
                                title = skill.displayTitle,
                                summary = stringResource(R.string.ui_click_to_reinstall_dc60de),
                                enabled = !operationPending,
                                onClick = {
                                    onAction(AgentSkillsAction.ReinstallBuiltin(skill.id))
                                },
                            )
                        }
                    }
                }
            }
        }

        if (state.skills.isEmpty() && state.isLoading) {
            item(key = "loading") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    InfiniteProgressIndicator(size = 24.dp)
                }
            }
        }
        if (state.skills.isEmpty() && !state.isLoading) {
            item(key = "empty") {
                ListEmptyState(
                    title = stringResource(R.string.ui_no_skills_installed_yet_4e960f),
                    summary = stringResource(R.string.skills_choose_package),
                    icon = MiuixIcons.Symbol.Compress,
                    action = {
                        TextButton(
                            text = stringResource(R.string.skills_import_zip),
                            enabled = !operationPending,
                            onClick = openZipPicker,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun ExternalSkillAppRow(
    app: ExternalSkillAppUi,
    enabled: Boolean,
    onImport: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExternalSkillAppIcon(packageName = app.packageName)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.appLabel,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = app.packageName,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = stringResource(R.string.skills_external_count, app.skillCount),
                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        TextButton(
            text = stringResource(R.string.skills_import),
            enabled = enabled,
            onClick = onImport,
        )
    }
}

@Composable
private fun ExternalSkillAppIcon(packageName: String) {
    val context = LocalContext.current
    val icon = remember(packageName) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val size = 96
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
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
                .size(40.dp)
                .clip(CircleShape),
        )
    }
}
