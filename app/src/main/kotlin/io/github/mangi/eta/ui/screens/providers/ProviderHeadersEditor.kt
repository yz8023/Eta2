package io.github.mangi.eta.ui.screens.providers

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.SecureTextField
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.ExpandList
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.mangi.eta.data.model.ProviderClientPreset

internal fun LazyListScope.providerHeadersEditor(
    headers: List<ProviderHeaderDraft>,
    onHeadersChange: (List<ProviderHeaderDraft>) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    item(key = "custom_headers") {
        ProviderHeadersSection(
            headers = headers,
            onHeadersChange = onHeadersChange,
            expanded = expanded,
            onExpandedChange = onExpandedChange,
        )
    }
}

@Composable
internal fun ProviderHeadersSection(
    headers: List<ProviderHeaderDraft>,
    onHeadersChange: (List<ProviderHeaderDraft>) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    ProviderSection(title = stringResource(R.string.provider_i18n_custom_headers)) {
        // 客户端身份头由上方「客户端身份」下拉框统一管理，这里只展示用户手工添加的请求头，
        // 避免同一套 User-Agent / originator 在两个地方重复出现、互相覆盖。
        val detectedPreset = remember(headers) {
            ProviderClientPreset.fromHeaders(headers.map { it.header })
        }
        // 只隐藏当前身份真正接管的请求头；其它自定义请求头（例如手工添加的 Referer）仍要可见。
        val managedNames = remember(detectedPreset) {
            setOf("user-agent", "openai-beta", "originator") +
                detectedPreset.headers.map { it.name.trim().lowercase() }
        }
        val managedHeaders = headers.filter { it.header.name.trim().lowercase() in managedNames }
        val visibleHeaders = headers.filterNot { it.header.name.trim().lowercase() in managedNames }
        fun updateHeaders(updated: List<ProviderHeaderDraft>) {
            onHeadersChange(updated + managedHeaders)
        }
        val chevronRotation by animateFloatAsState(if (expanded) 180f else 0f)
        val headersCountTitle = if (visibleHeaders.isEmpty()) {
            stringResource(R.string.provider_i18n_headers_unset)
        } else {
            pluralStringResource(R.plurals.provider_i18n_headers_count, visibleHeaders.size, visibleHeaders.size)
        }
        val headersSummary = stringResource(R.string.provider_i18n_headers_summary)
        val toggleDescription = stringResource(if (expanded) R.string.speech_collapse else R.string.speech_expand)
        val addHeaderTitle = stringResource(R.string.provider_i18n_add_header)
        val identityManagedHint = stringResource(R.string.provider_headers_identity_managed_hint)
        BasicComponent(
            title = headersCountTitle,
            summary = headersSummary,
            endActions = {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.ExpandList),
                    contentDescription = toggleDescription,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.rotate(chevronRotation),
                )
            },
            onClick = { onExpandedChange(!expanded) },
        )
        if (expanded) {
            if (managedHeaders.isNotEmpty()) {
                Text(
                    text = identityManagedHint,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp),
                )
            }
            visibleHeaders.forEach { row ->
                key(row.id) {
                    ProviderHeaderRow(
                        row = row,
                        onNameChange = { value ->
                            updateHeaders(visibleHeaders.map {
                                if (it.id == row.id) it.copy(header = it.header.copy(name = value)) else it
                            })
                        },
                        onValueChange = { value ->
                            updateHeaders(visibleHeaders.map {
                                if (it.id == row.id) it.copy(header = it.header.copy(value = value)) else it
                            })
                        },
                        onRemove = { updateHeaders(visibleHeaders.filterNot { it.id == row.id }) },
                    )
                }
            }
            BasicComponent(
                title = addHeaderTitle,
                titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.primary),
                startAction = {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Add),
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                },
                onClick = { updateHeaders(visibleHeaders + ProviderHeaderDraft()) },
            )
        }
    }
}

@Composable
private fun ProviderHeaderRow(
    row: ProviderHeaderDraft,
    onNameChange: (String) -> Unit,
    onValueChange: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val nameState = rememberDraftTextFieldState(row.header.name, onNameChange)
    val valueState = rememberDraftTextFieldState(row.header.value, onValueChange)
    var visible by remember(row.id) { mutableStateOf(false) }
    val nameLabel = stringResource(R.string.provider_i18n_header_name)
    val valueLabel = stringResource(R.string.provider_i18n_header_value)
    Row(
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextField(
                state = nameState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = nameLabel,
                modifier = Modifier.fillMaxWidth(),
            )
            SecureTextField(
                state = valueState,
                label = valueLabel,
                visible = visible,
                trailingIcon = {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            painter = rememberSymbolPainter(
                                if (visible) MiuixIcons.Symbol.Show else MiuixIcons.Symbol.Hide,
                            ),
                            contentDescription = if (visible) {
                                stringResource(R.string.page_hide_bb0e7e)
                            } else {
                                stringResource(R.string.page_show_71b677)
                            },
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        IconButton(onClick = onRemove) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Delete),
                contentDescription = stringResource(R.string.ui_delete_3755f5),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
    }
}
