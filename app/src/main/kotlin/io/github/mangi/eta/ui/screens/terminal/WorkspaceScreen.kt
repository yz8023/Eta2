package io.github.mangi.eta.ui.screens.terminal

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import java.io.FileNotFoundException
import java.nio.file.NoSuchFileException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.terminal.files.FileToolException
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.PreferenceGroupItem
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.TopBarActionButton
import io.github.mangi.eta.ui.state.WorkspaceDirectoryRegistry
import io.github.mangi.eta.ui.state.WorkspaceAreaOption
import io.github.mangi.eta.ui.state.WorkspaceAreaRepository
import io.github.mangi.eta.ui.state.WorkspaceEntry
import io.github.mangi.eta.ui.state.WorkspaceFilePreview
import io.github.mangi.eta.ui.state.WorkspaceFileStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun WorkspaceScreen(
    onBack: () -> Unit,
    conversationId: String? = null,
    activeProjectId: String? = null,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var areas by remember { mutableStateOf<List<WorkspaceAreaOption>>(emptyList()) }
    var selectedAreaId by rememberSaveable(conversationId, activeProjectId) { mutableStateOf("") }
    LaunchedEffect(context.applicationContext, conversationId, activeProjectId) {
        val initialAreas = WorkspaceAreaRepository.list(
            context = context,
            conversationId = conversationId,
            activeProjectId = activeProjectId,
            awaitRoot = false,
        )
        areas = initialAreas
        selectedAreaId = initialAreas.firstOrNull()?.id.orEmpty()
        if (!RootAccess.isGranted) {
            val initialSelection = selectedAreaId
            withContext(Dispatchers.IO) {
                RootAccess.awaitOrRetryIfPreviouslyGranted(context.applicationContext)
            }
            val refreshedAreas = WorkspaceAreaRepository.list(
                context = context,
                conversationId = conversationId,
                activeProjectId = activeProjectId,
                awaitRoot = false,
            )
            val selectedStillExists = refreshedAreas.any { it.id == selectedAreaId }
            areas = refreshedAreas
            if (selectedAreaId == initialSelection || !selectedStillExists) {
                selectedAreaId = refreshedAreas.firstOrNull()?.id.orEmpty()
            }
        }
    }
    val activeArea = areas.firstOrNull { it.id == selectedAreaId } ?: areas.firstOrNull()
    val store = remember(context.applicationContext, activeArea?.path) {
        WorkspaceFileStore(
            context,
            rootPath = activeArea?.path,
            createRootIfMissing = activeArea?.id == "eta-workspace",
        )
    }
    val directoryCache = remember(activeArea?.id) {
        linkedMapOf<String, List<WorkspaceEntry>>()
    }
    var path by rememberSaveable(activeArea?.id) { mutableStateOf("") }
    var pendingExport by rememberSaveable { mutableStateOf<String?>(null) }
    var entries by remember { mutableStateOf<List<WorkspaceEntry>?>(null) }
    var listError by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var selectedFile by remember { mutableStateOf<WorkspaceEntry?>(null) }
    var filePreview by remember { mutableStateOf<WorkspaceFilePreview?>(null) }
    var isPreviewLoading by remember { mutableStateOf(false) }
    var previewFailureText by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<WorkspaceMessage?>(null) }
    var publicAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    var showAddLocationDialog by rememberSaveable { mutableStateOf(false) }
    var showRemoveLocationDialog by rememberSaveable { mutableStateOf(false) }
    val locationNameState = remember { TextFieldState() }
    val locationPathState = remember { TextFieldState() }
    val locationGroupState = remember { TextFieldState() }
    val accessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        publicAccess = Environment.isExternalStorageManager()
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = true
            try {
                var succeeded = 0
                uris.forEach { if (store.importFile(it)) succeeded++ }
                message = if (succeeded == uris.size) {
                    WorkspaceMessage(resources.getString(R.string.capability_workspace_imported), isError = false)
                } else {
                    WorkspaceMessage(
                        resources.getQuantityString(R.plurals.capability_workspace_partial_import, succeeded, succeeded),
                        isError = true,
                    )
                }
                if (succeeded > 0) {
                    selectedAreaId = areas.firstOrNull { it.id == "eta-workspace" }?.id.orEmpty()
                    path = "imports"
                }
                revision++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                message = WorkspaceMessage(workspaceFailureText(resources, activeArea, failure), isError = true)
            } finally {
                busy = false
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val source = pendingExport
        pendingExport = null
        if (uri != null && source != null) scope.launch {
            busy = true
            try {
                store.exportFile(source, uri)
                message = WorkspaceMessage(resources.getString(R.string.capability_workspace_exported), isError = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                message = WorkspaceMessage(workspaceFailureText(resources, activeArea, failure), isError = true)
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(selectedFile?.path, revision, activeArea?.id) {
        val target = selectedFile ?: return@LaunchedEffect
        filePreview = null
        previewFailureText = null
        isPreviewLoading = true
        try {
            filePreview = store.previewFile(target.path)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            previewFailureText = workspaceFailureText(resources, activeArea, failure)
        } finally {
            isPreviewLoading = false
        }
    }
    LaunchedEffect(path, revision, activeArea?.id) {
        if (activeArea == null) return@LaunchedEffect
        entries = directoryCache[path]
        listError = null
        try {
            val loaded = store.list(path)
            entries = loaded
            directoryCache[path] = loaded
            while (directoryCache.size > MAX_CACHED_WORKSPACE_DIRECTORIES) {
                val eldest = directoryCache.keys.firstOrNull { it != path } ?: break
                directoryCache.remove(eldest)
            }
            listError = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (entries == null) entries = emptyList()
            listError = workspaceFailureText(resources, activeArea, failure)
        }
    }
    val onOpenPublicAccess: () -> Unit = {
        try {
            accessLauncher.launch(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                ),
            )
        } catch (_: android.content.ActivityNotFoundException) {
            message = WorkspaceMessage(resources.getString(R.string.capability_workspace_failed), isError = true)
        }
    }
    val onOpenWithOtherApp: (WorkspaceEntry) -> Unit = { entry ->
        scope.launch {
            busy = true
            try {
                val file = store.fileForExternalOpen(entry.path)
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
                val mimeType = workspaceMimeType(file.extension)
                val openIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = ClipData.newUri(context.contentResolver, entry.name, uri)
                }
                context.startActivity(
                    Intent.createChooser(
                        openIntent,
                        resources.getString(R.string.capability_workspace_open_chooser),
                    ),
                )
                selectedFile = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ActivityNotFoundException) {
                message = WorkspaceMessage(
                    resources.getString(R.string.capability_workspace_open_no_handler),
                    isError = true,
                )
                selectedFile = null
            } catch (failure: Exception) {
                message = WorkspaceMessage(workspaceFailureText(resources, activeArea, failure), isError = true)
                selectedFile = null
            } finally {
                busy = false
            }
        }
    }

    ScaffoldPage(
        title = stringResource(R.string.capability_workspace),
        onBack = onBack,
        actions = {
            TopBarActionButton(
                icon = MiuixIcons.Symbol.Add,
                contentDescription = stringResource(R.string.capability_workspace_add_location),
                enabled = !busy,
                onClick = {
                    locationNameState.clearText()
                    locationPathState.clearText()
                    locationGroupState.clearText()
                    showAddLocationDialog = true
                },
            )
        },
    ) {
        if (areas.size > 1) {
            item(key = "workspace-areas") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp)
                        .padding(top = 8.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    areas.forEach { area ->
                        WorkspaceAreaChip(
                            area = area,
                            selected = area.id == activeArea?.id,
                            onClick = {
                                if (area.id != activeArea?.id) {
                                    selectedAreaId = area.id
                                    area.customLocationId?.let {
                                        WorkspaceDirectoryRegistry.markOpened(context, it)
                                    }
                                    path = ""
                                    selectedFile = null
                                    filePreview = null
                                    message = null
                                }
                            },
                        )
                    }
                }
            }
        }
        item(key = "workspace-info") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(top = 8.dp, bottom = 12.dp),
            ) {
                BasicComponent(
                    title = activeArea?.title ?: stringResource(R.string.capability_workspace_private),
                    summary = activeArea?.summary
                        ?: stringResource(R.string.capability_workspace_private_summary),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.capability_workspace_path_label, store.rootPath),
                        modifier = Modifier.weight(1f),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontFamily = FontFamily.Monospace,
                    )
                    IconButton(
                        onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Eta Workspace", store.rootPath))
                            message = WorkspaceMessage(
                                resources.getString(R.string.capability_workspace_path_copied),
                                isError = false,
                            )
                        },
                    ) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Copy),
                            contentDescription = stringResource(R.string.capability_workspace_copy_path),
                            modifier = Modifier.size(20.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                }
            }
        }
        item(key = "actions") {
            val publicSummary = if (publicAccess) {
                stringResource(R.string.capability_workspace_public_granted)
            } else {
                stringResource(R.string.capability_workspace_public_summary)
            }
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = stringResource(R.string.capability_workspace_import),
                    summary = if (activeArea?.id == "eta-workspace") {
                        stringResource(R.string.capability_workspace_import_summary)
                    } else {
                        stringResource(R.string.capability_workspace_import_global_only)
                    },
                    enabled = !busy && activeArea?.id == "eta-workspace",
                    endActions = {
                        if (busy) {
                            InfiniteProgressIndicator(size = 20.dp)
                        }
                    },
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                )
                ArrowPreference(
                    title = stringResource(R.string.capability_workspace_public),
                    summary = publicSummary,
                    onClick = onOpenPublicAccess,
                )
                if (activeArea?.customLocationId != null) {
                    ArrowPreference(
                        title = stringResource(R.string.capability_workspace_remove_location),
                        summary = stringResource(R.string.capability_workspace_remove_location_summary),
                        enabled = !busy,
                        onClick = { showRemoveLocationDialog = true },
                    )
                }
            }
        }
        message?.let { current ->
            item(key = "message") {
                Card(
                    modifier = Modifier
                        .animateItem()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    BasicComponent(
                        title = current.text,
                        titleColor = BasicComponentDefaults.titleColor(
                            color = if (current.isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onBackground,
                        ),
                        endActions = {
                            IconButton(onClick = { message = null }) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                                    contentDescription = stringResource(R.string.action_close),
                                    modifier = Modifier.size(18.dp),
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            }
                        },
                    )
                }
            }
        }
        item(key = "path") {
            val sectionText = if (path.isBlank()) stringResource(R.string.capability_workspace_files) else path
            SmallTitle(sectionText)
        }
        val currentEntries = entries
        val hasParent = path.isNotBlank()
        if (hasParent) {
            item(key = "parent") {
                PreferenceGroupItem(
                    isFirst = true,
                    isLast = currentEntries.isNullOrEmpty(),
                ) {
                    ArrowPreference(
                        title = stringResource(R.string.capability_workspace_parent),
                        startAction = {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Folder),
                                contentDescription = null,
                                modifier = Modifier.padding(end = 8.dp).size(24.dp),
                                tint = MiuixTheme.colorScheme.primary,
                            )
                        },
                        onClick = { path = path.substringBeforeLast('/', "") },
                    )
                }
            }
        }
        when {
            currentEntries == null -> item(key = "loading") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    InfiniteProgressIndicator(size = 24.dp)
                }
            }
            currentEntries.isEmpty() && listError != null -> item(key = "empty-error") {
                ListEmptyState(
                    title = stringResource(R.string.capability_workspace_read_failed),
                    summary = listError.orEmpty(),
                    icon = MiuixIcons.Symbol.Folder,
                )
            }
            currentEntries.isEmpty() -> item(key = "empty") {
                ListEmptyState(
                    title = stringResource(R.string.capability_workspace_empty),
                    summary = if (activeArea?.id?.startsWith("conversation:") == true) {
                        stringResource(R.string.capability_workspace_conversation_empty_summary)
                    } else {
                        stringResource(R.string.capability_workspace_empty_summary)
                    },
                    icon = MiuixIcons.Symbol.Folder,
                )
            }
            else -> itemsIndexed(currentEntries, key = { _, entry -> entry.path }) { index, entry ->
                val summary = if (entry.directory) stringResource(R.string.capability_workspace_directory)
                else Formatter.formatShortFileSize(context, entry.size)
                val icon = if (entry.directory) MiuixIcons.Symbol.Folder else MiuixIcons.Symbol.File
                val onEntryClick: () -> Unit = {
                    if (entry.directory) {
                        path = entry.path
                    } else {
                        selectedFile = entry
                    }
                }
                PreferenceGroupItem(
                    isFirst = index == 0 && !hasParent,
                    isLast = index == currentEntries.lastIndex,
                ) {
                    ArrowPreference(
                        title = entry.name,
                        summary = if (entry.directory) summary else {
                            stringResource(R.string.capability_workspace_file_summary, summary)
                        },
                        startAction = {
                            Icon(
                                painter = rememberSymbolPainter(icon),
                                contentDescription = null,
                                modifier = Modifier.padding(end = 8.dp).size(24.dp),
                                tint = if (entry.directory) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantActions,
                            )
                        },
                        enabled = !busy,
                        onClick = onEntryClick,
                    )
                }
            }
        }
    }
    GlassDialog(
        show = showAddLocationDialog,
        backdrop = io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop(),
        title = stringResource(R.string.capability_workspace_add_location),
        summary = stringResource(R.string.capability_workspace_add_location_summary),
        onDismissRequest = { showAddLocationDialog = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassTextField(
                state = locationNameState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = stringResource(R.string.capability_workspace_location_name),
                modifier = Modifier.fillMaxWidth(),
            )
            GlassTextField(
                state = locationPathState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = stringResource(R.string.capability_workspace_location_path),
                modifier = Modifier.fillMaxWidth(),
            )
            GlassTextField(
                state = locationGroupState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = stringResource(R.string.capability_workspace_location_group),
                modifier = Modifier.fillMaxWidth(),
            )
            DialogActions(
                confirmText = stringResource(R.string.action_save),
                confirmEnabled = locationNameState.text.isNotBlank() &&
                    locationPathState.text.toString().trim().startsWith('/'),
                onCancel = { showAddLocationDialog = false },
                onConfirm = {
                    val name = locationNameState.text.toString()
                    val savedPath = locationPathState.text.toString()
                    val group = locationGroupState.text.toString()
                    showAddLocationDialog = false
                    scope.launch {
                        busy = true
                        try {
                            val saved = withContext(Dispatchers.IO) {
                                WorkspaceDirectoryRegistry.add(
                                    context = context,
                                    name = name,
                                    path = savedPath,
                                    group = group,
                                )
                            }
                            areas = withContext(Dispatchers.IO) {
                                WorkspaceAreaRepository.list(
                                    context = context,
                                    conversationId = conversationId,
                                    activeProjectId = activeProjectId,
                                    awaitRoot = false,
                                )
                            }
                            selectedAreaId = "saved:${saved.id}"
                            path = ""
                            selectedFile = null
                            filePreview = null
                            message = WorkspaceMessage(
                                resources.getString(R.string.capability_workspace_location_saved),
                                isError = false,
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            message = WorkspaceMessage(
                                resources.getString(R.string.capability_workspace_location_save_failed),
                                isError = true,
                            )
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }
    }
    GlassDialog(
        show = showRemoveLocationDialog && activeArea?.customLocationId != null,
        backdrop = io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop(),
        title = stringResource(R.string.capability_workspace_remove_location),
        summary = stringResource(R.string.capability_workspace_remove_location_summary),
        onDismissRequest = { showRemoveLocationDialog = false },
    ) {
        DialogActions(
            confirmText = stringResource(R.string.action_remove),
            onCancel = { showRemoveLocationDialog = false },
            onConfirm = {
                activeArea?.customLocationId?.let { WorkspaceDirectoryRegistry.remove(context, it) }
                areas = areas.filterNot { it.id == activeArea?.id }
                selectedAreaId = areas.firstOrNull { it.id == "eta-workspace" }?.id.orEmpty()
                path = ""
                entries = null
                selectedFile = null
                filePreview = null
                showRemoveLocationDialog = false
            },
        )
    }
    selectedFile?.let { entry ->
        WorkspaceFilePreviewDialog(
            entry = entry,
            preview = filePreview,
            loading = isPreviewLoading,
            failed = previewFailureText != null,
            failureText = previewFailureText,
            busy = busy,
            onDismiss = { selectedFile = null },
            onOpenWithOtherApp = { onOpenWithOtherApp(entry) },
            onExport = {
                selectedFile = null
                pendingExport = entry.path
                exportLauncher.launch(entry.name)
            },
        )
    }
}

private data class WorkspaceMessage(val text: String, val isError: Boolean)

private const val MAX_CACHED_WORKSPACE_DIRECTORIES = 8

@Composable
private fun WorkspaceAreaChip(
    area: WorkspaceAreaOption,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val title = if (area.group.isBlank()) area.title else "${area.group} · ${area.title}"
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(
                if (selected) colors.primary.copy(alpha = if (dark) 0.18f else 0.10f)
                else colors.onSurface.copy(alpha = if (dark) 0.06f else 0.035f),
                CircleShape,
            )
            .border(
                0.75.dp,
                if (selected) colors.primary.copy(alpha = 0.58f) else colors.outline.copy(alpha = 0.28f),
                CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.footnote1,
            color = if (selected) colors.primary else colors.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun workspaceFailureText(
    resources: android.content.res.Resources,
    area: WorkspaceAreaOption?,
    failure: Exception,
): String {
    if (area?.requiresRoot == true && !RootAccess.isGranted) {
        return resources.getString(R.string.capability_workspace_root_required)
    }
    val fileError = failure as? FileToolException
    return when (fileError?.code) {
        "ROOT_REQUIRED", "FILE_ACCESS_DENIED" ->
            resources.getString(R.string.capability_workspace_root_required)
        "FILE_NOT_FOUND", "WORKSPACE_DIRECTORY_UNAVAILABLE" ->
            resources.getString(R.string.capability_workspace_area_missing)
        "WORKSPACE_PATH_OUTSIDE_ROOT", "WORKSPACE_ROOT_INVALID" ->
            resources.getString(R.string.capability_workspace_invalid_area)
        "WORKSPACE_FILE_CHANGED" ->
            resources.getString(R.string.capability_workspace_file_changed)
        "WORKSPACE_OPEN_CACHE_UNAVAILABLE", "WORKSPACE_OPEN_CACHE_FULL" ->
            resources.getString(R.string.capability_workspace_open_cache_failed)
        "EXPORT_UNAVAILABLE", "WORKSPACE_INVALID_SIZE" ->
            resources.getString(R.string.capability_workspace_failed)
        else -> if (failure is NoSuchFileException || failure is FileNotFoundException) {
            resources.getString(R.string.capability_workspace_area_missing)
        } else {
            fileError?.message?.takeIf(String::isNotBlank)
            ?: failure.localizedMessage?.takeIf(String::isNotBlank)
            ?: resources.getString(R.string.capability_workspace_failed)
        }
    }
}

private fun workspaceMimeType(extension: String): String {
    val normalized = extension.lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(normalized)
        ?: when (normalized) {
            "md", "markdown" -> "text/markdown"
            "txt", "log", "csv", "yaml", "yml", "toml", "kt", "java", "py",
            "sh", "xml", "html", "css", "js", "ts", "properties", "gradle" -> "text/plain"
            "json" -> "application/json"
            else -> "application/octet-stream"
        }
}

@Composable
private fun WorkspaceFilePreviewDialog(
    entry: WorkspaceEntry,
    preview: WorkspaceFilePreview?,
    loading: Boolean,
    failed: Boolean,
    failureText: String?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onOpenWithOtherApp: () -> Unit,
    onExport: () -> Unit,
) {
    GlassDialog(
        show = true,
        title = entry.name,
        backdrop = io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop(),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 500.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = entry.path,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontFamily = FontFamily.Monospace,
            )
            when {
                loading || (preview == null && !failed) -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    InfiniteProgressIndicator(size = 24.dp)
                }
                preview?.image != null -> {
                    Image(
                        bitmap = preview.image,
                        contentDescription = entry.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                }
                preview?.pdfPage != null -> {
                    Text(
                        text = stringResource(
                            R.string.capability_workspace_pdf_page_preview,
                            preview.pdfPageCount ?: 1,
                        ),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Image(
                        bitmap = preview.pdfPage,
                        contentDescription = entry.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                }
                preview?.text != null -> {
                    if (preview.truncated) {
                        Text(
                            text = stringResource(R.string.capability_workspace_preview_truncated),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    SelectionContainer {
                        Text(
                            text = preview.text,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 280.dp)
                                .verticalScroll(rememberScrollState()),
                            style = MiuixTheme.textStyles.body2,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
                else -> Text(
                    text = failureText
                        ?: stringResource(R.string.capability_workspace_preview_unavailable),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            GlassDialogButton(
                onClick = onOpenWithOtherApp,
                enabled = !busy,
                role = GlassDialogButtonRole.Primary,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.capability_workspace_open_with_other_app),
                    style = MiuixTheme.textStyles.button,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            GlassDialogButton(
                onClick = onExport,
                enabled = !busy,
                role = GlassDialogButtonRole.Normal,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.action_export),
                    style = MiuixTheme.textStyles.button,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            GlassDialogButton(
                onClick = onDismiss,
                role = GlassDialogButtonRole.Normal,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.action_close),
                    style = MiuixTheme.textStyles.button,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
