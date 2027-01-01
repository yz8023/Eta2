package io.github.mangi.eta.ui.components.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Layers
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import io.github.mangi.eta.ui.components.TopLayer
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import io.github.mangi.eta.ui.components.rememberSymbolVector
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 从本机已安装应用中选择一个，作为对话中的应用引用附件。 */
@Composable
internal fun AgentAppPickerDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onSelect: (AgentFileReference) -> Unit,
    onGenerateModule: ((AgentFileReference) -> Unit)? = null,
) {
    val context = LocalContext.current
    var modulePopupTarget by remember(show) { mutableStateOf<InstalledAppInfo?>(null) }
    val modulePopupAnchor = rememberGlassPopupAnchor()
    val modulePopupAnchorModifier = Modifier.glassPopupAnchor(
        anchor = modulePopupAnchor,
        cornerRadius = 12.dp,
    )
    LaunchedEffect(show) {
        if (show) {
            modulePopupTarget = null
            InstalledAppCatalog.ensureLoaded(context)
        } else {
            modulePopupTarget = null
        }
    }
    GlassDialog(
        show = show,
        backdrop = currentGlassOverlayBackdrop(),
        title = stringResource(R.string.app_picker_title),
        summary = if (onGenerateModule != null) {
            stringResource(R.string.app_picker_long_press_module_hint)
        } else {
            null
        },
        onDismissRequest = onDismiss,
    ) {
        key(show) {
            AppPickerBody(
                onDismiss = onDismiss,
                onSelect = onSelect,
                onGenerateModule = onGenerateModule,
                modulePopupTarget = modulePopupTarget,
                modulePopupAnchorModifier = modulePopupAnchorModifier,
                onLongPressGenerate = { modulePopupTarget = it },
            )
            if (onGenerateModule != null && modulePopupTarget != null) {
                TopLayer {
                    GlassTransformPopup(
                        show = true,
                        onDismissRequest = { modulePopupTarget = null },
                        anchor = modulePopupAnchor,
                        backdrop = currentGlassOverlayBackdrop(),
                        sizing = GlassPopupSizing(maxHeight = 76.dp),
                        anchorContent = { AppIcon(app = modulePopupTarget!!) },
                    ) {
                        GlassPopupItem(
                            text = stringResource(R.string.app_picker_generate_module),
                            icon = rememberSymbolVector(MiuixIcons.Symbol.Layers),
                            onClick = {
                                val app = modulePopupTarget
                                modulePopupTarget = null
                                if (app != null) {
                                    onGenerateModule(
                                        AgentFileReference(
                                            displayName = app.label,
                                            absolutePath = app.apkPath,
                                            kind = AgentFileReferenceKind.App,
                                            packageName = app.packageName,
                                        ),
                                    )
                                    onDismiss()
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppPickerBody(
    onDismiss: () -> Unit,
    onSelect: (AgentFileReference) -> Unit,
    onGenerateModule: ((AgentFileReference) -> Unit)?,
    modulePopupTarget: InstalledAppInfo?,
    modulePopupAnchorModifier: Modifier,
    onLongPressGenerate: (InstalledAppInfo) -> Unit,
) {
    val context = LocalContext.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val apps by InstalledAppCatalog.apps.collectAsStateWithLifecycle()
    val isRefreshing by InstalledAppCatalog.isLoading.collectAsStateWithLifecycle()
    val hasLoaded by InstalledAppCatalog.isLoaded.collectAsStateWithLifecycle()
    val loadFailed by InstalledAppCatalog.loadFailed.collectAsStateWithLifecycle()
    val searchState = remember { TextFieldState() }
    var hideSystem by rememberSaveable { mutableStateOf(false) }
    var filtered by remember { mutableStateOf(apps) }
    val query = searchState.text.toString()
    val colors = MiuixTheme.colorScheme
    val refreshDescription = stringResource(R.string.app_picker_refresh)
    val fullPackageVisibility =
        context.checkSelfPermission(Manifest.permission.QUERY_ALL_PACKAGES) == PackageManager.PERMISSION_GRANTED

    LaunchedEffect(apps, query, hideSystem) {
        if (query.isNotBlank()) delay(120)
        filtered = withContext(Dispatchers.Default) {
            filterApps(apps, query, hideSystem)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        GlassTextField(
            state = searchState,
            lineLimits = TextFieldLineLimits.SingleLine,
            label = stringResource(R.string.app_picker_search),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChoiceChip(
                text = stringResource(
                    if (hideSystem) R.string.app_picker_show_system else R.string.app_picker_hide_system,
                ),
                selected = hideSystem,
                onClick = { hideSystem = !hideSystem },
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.app_picker_count, filtered.size),
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.weight(1f))
            if (isRefreshing) {
                InfiniteProgressIndicator(size = 18.dp)
            }
            IconButton(
                onClick = { InstalledAppCatalog.ensureLoaded(context, forceRefresh = true) },
                minWidth = 44.dp,
                minHeight = 44.dp,
                modifier = Modifier.semantics {
                    contentDescription = refreshDescription
                },
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Refresh),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = colors.onSurfaceVariantSummary,
                )
            }
        }
        if (!fullPackageVisibility) {
            Text(
                text = stringResource(R.string.app_picker_visibility_limited),
                style = MiuixTheme.textStyles.footnote1,
                color = colors.error,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (loadFailed && apps.isNotEmpty()) {
            Text(
                text = stringResource(R.string.app_picker_refresh_failed),
                style = MiuixTheme.textStyles.footnote1,
                color = colors.error,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (apps.isEmpty() && isRefreshing) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    InfiniteProgressIndicator(size = 22.dp)
                    Text(
                        text = stringResource(R.string.app_picker_loading),
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        } else if (apps.isEmpty() && loadFailed) {
            ListEmptyState(
                title = stringResource(R.string.app_picker_load_failed),
                icon = MiuixIcons.Symbol.Refresh,
            )
        } else if (apps.isEmpty() && !hasLoaded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                InfiniteProgressIndicator(size = 22.dp)
            }
        } else if (apps.isEmpty()) {
            ListEmptyState(
                title = stringResource(R.string.app_picker_empty),
                icon = MiuixIcons.Symbol.Search,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = appPickerMaxListHeightDp(screenHeightDp).dp)
                    .padding(top = 4.dp),
            ) {
                if (filtered.isEmpty()) {
                    item(key = "empty") {
                        ListEmptyState(
                            title = stringResource(R.string.app_picker_empty),
                            icon = MiuixIcons.Symbol.Search,
                        )
                    }
                }
                items(filtered, key = { it.packageName + "|" + it.apkPath }) { app ->
                    val reference = AgentFileReference(
                        displayName = app.label,
                        absolutePath = app.apkPath,
                        kind = AgentFileReferenceKind.App,
                        packageName = app.packageName,
                    )
                    AppPickerRow(
                        app = app,
                        onClick = { onSelect(reference); onDismiss() },
                        onLongPressGenerate = onGenerateModule?.let { { onLongPressGenerate(app) } },
                        modulePopupAnchorModifier = if (modulePopupTarget?.packageName == app.packageName) {
                            modulePopupAnchorModifier
                        } else {
                            Modifier
                        },
                    )
                }
            }
        }
    }
}

internal fun filterApps(
    apps: List<InstalledAppInfo>,
    query: String,
    hideSystem: Boolean,
): List<InstalledAppInfo> {
    val normalized = query.trim().lowercase(Locale.ROOT)
    return apps.filter { app ->
        (!hideSystem || !app.isSystem) &&
            (normalized.isEmpty() || app.searchText.contains(normalized))
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun AppPickerRow(
    app: InstalledAppInfo,
    onClick: () -> Unit,
    onLongPressGenerate: (() -> Unit)?,
    modulePopupAnchorModifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(modulePopupAnchorModifier)
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (onLongPressGenerate == null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongPressGenerate,
                    )
                },
            )
            .heightIn(min = 52.dp)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(app = app)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = app.packageName,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AppIcon(app: InstalledAppInfo) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(initialValue = null, key1 = app.packageName) {
        value = InstalledAppCatalog.icon(context, app.packageName)
    }
    if (icon != null) {
        Image(
            bitmap = icon!!,
            contentDescription = null,
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(11.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(MiuixTheme.colorScheme.surfaceContainerHigh),
        )
    }
}
