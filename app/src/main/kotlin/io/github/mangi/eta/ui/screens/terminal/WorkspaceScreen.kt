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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.PreferenceGroupItem
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.state.WorkspaceEntry
import io.github.mangi.eta.ui.state.WorkspaceFilePreview
import io.github.mangi.eta.ui.state.WorkspaceFileStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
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
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun WorkspaceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val store = remember(context.applicationContext) { WorkspaceFileStore(context) }
    val scope = rememberCoroutineScope()
    var path by rememberSaveable { mutableStateOf("") }
    var pendingExport by rememberSaveable { mutableStateOf<String?>(null) }
    var entries by remember { mutableStateOf<List<WorkspaceEntry>?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var selectedFile by remember { mutableStateOf<WorkspaceEntry?>(null) }
    var filePreview by remember { mutableStateOf<WorkspaceFilePreview?>(null) }
    var isPreviewLoading by remember { mutableStateOf(false) }
    var previewFailed by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<WorkspaceMessage?>(null) }
    var publicAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }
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
                if (succeeded > 0) path = "imports"
                revision++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = WorkspaceMessage(resources.getString(R.string.capability_workspace_failed), isError = true)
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
            } catch (_: Exception) {
                message = WorkspaceMessage(resources.getString(R.string.capability_workspace_failed), isError = true)
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(selectedFile?.path, revision) {
        val target = selectedFile ?: return@LaunchedEffect
        filePreview = null
        previewFailed = false
        isPreviewLoading = true
        try {
            filePreview = store.previewFile(target.path)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            previewFailed = true
        } finally {
            isPreviewLoading = false
        }
    }
    LaunchedEffect(path) { entries = null }
    LaunchedEffect(path, revision) {
        try {
            entries = store.list(path)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            entries = emptyList()
            message = WorkspaceMessage(resources.getString(R.string.capability_workspace_failed), isError = true)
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
            } catch (_: Exception) {
                message = WorkspaceMessage(resources.getString(R.string.capability_workspace_failed), isError = true)
                selectedFile = null
            } finally {
                busy = false
            }
        }
    }

    ScaffoldPage(
        title = stringResource(R.string.capability_workspace),
        onBack = onBack,
    ) {
        item(key = "workspace-info") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(top = 8.dp, bottom = 12.dp),
            ) {
                BasicComponent(
                    title = stringResource(R.string.capability_workspace_private),
                    summary = stringResource(R.string.capability_workspace_private_summary),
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
                    enabled = !busy,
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
            currentEntries.isEmpty() -> item(key = "empty") {
                ListEmptyState(
                    title = stringResource(R.string.capability_workspace_empty),
                    summary = stringResource(R.string.capability_workspace_empty_summary),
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
    selectedFile?.let { entry ->
        WorkspaceFilePreviewDialog(
            entry = entry,
            preview = filePreview,
            loading = isPreviewLoading,
            failed = previewFailed,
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
                failed || preview?.text == null -> Text(
                    text = stringResource(R.string.capability_workspace_preview_unavailable),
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
