package io.github.mangi.eta.ui.screens.providers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.provider.CodexClientVersion
import io.github.mangi.eta.agent.model.provider.ProviderUrls
import io.github.mangi.eta.data.model.ApiProtocol
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderClientPreset
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.provider.allowedProtocols
import io.github.mangi.eta.ui.components.DecimalDigits
import io.github.mangi.eta.ui.components.GlassSpinnerPreference
import io.github.mangi.eta.ui.components.SecureTextField
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ProviderConnectionFields(
    provider: ProviderSetting,
    isNew: Boolean,
    draft: ProviderConfigDraft,
    onDraftChange: (ProviderConfigDraft) -> Unit,
    loginState: ProviderLoginState,
    enabled: Boolean,
    browserError: String?,
    onOpenBrowser: () -> Unit,
    onManageUsage: () -> Unit,
    onLogin: () -> Unit,
    onDisconnect: () -> Unit,
    onCancel: () -> Unit,
) {
    val nameState = rememberDraftTextFieldState(draft.name) { onDraftChange(draft.copy(name = it)) }
    val baseUrlState = rememberDraftTextFieldState(draft.baseUrl) { onDraftChange(draft.copy(baseUrl = it)) }
    val apiKeyState = rememberDraftTextFieldState(draft.apiKey) { onDraftChange(draft.copy(apiKey = it)) }
    val vertexProjectState = rememberDraftTextFieldState(draft.vertexProject) { onDraftChange(draft.copy(vertexProject = it)) }
    val vertexLocationState = rememberDraftTextFieldState(draft.vertexLocation) { onDraftChange(draft.copy(vertexLocation = it)) }
    var apiKeyVisible by remember(provider.id) { mutableStateOf(false) }
    val oauth = ProviderAuthModes.isOAuth(draft.authMode)
    val accountMode = providerAccountAuthMode(provider)
    val protocolOptions = remember(provider.id, provider.isBuiltIn, isNew) {
        provider.allowedProtocols(isNew)
    }
    val selectedProtocolIndex = protocolOptions.indexOf(draft.protocol).coerceAtLeast(0)
    val endpointPreview = remember(draft.protocol, draft.baseUrl, draft.vertexProject, draft.vertexLocation) {
        ProviderUrls.previewInferenceUrl(
            protocol = draft.protocol,
            baseUrl = draft.baseUrl,
            vertexProject = draft.vertexProject,
            vertexLocation = draft.vertexLocation,
        )
    }
    val authMethodTitle = stringResource(R.string.provider_i18n_auth_method)
    val accountLoginLabel = stringResource(R.string.provider_i18n_auth_account_login)
    val apiKeyToggleDescription = stringResource(
        if (apiKeyVisible) R.string.page_hide_bb0e7e else R.string.page_show_71b677,
    )

    Column(modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp)) {
        TextField(
            state = nameState,
            lineLimits = TextFieldLineLimits.SingleLine,
            label = stringResource(R.string.ui_name_1be7ae),
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (!oauth) {
        GlassSpinnerPreference(
            title = stringResource(R.string.provider_i18n_api_protocol),
            items = remember(protocolOptions) {
                protocolOptions.map { DropdownItem(text = it.displayName) }
            },
            selectedIndex = selectedProtocolIndex,
            enabled = enabled,
            summary = protocolSummaryText(draft.protocol),
            onSelectedIndexChange = { index ->
                protocolOptions.getOrNull(index)?.let { selected ->
                    onDraftChange(draft.withProtocol(selected, provider.id.takeIf { provider.isBuiltIn }))
                }
            },
        )
    }
    if (accountMode != null) {
        GlassSpinnerPreference(
            title = authMethodTitle,
            items = listOf(DropdownItem(text = "API Key"), DropdownItem(text = accountLoginLabel)),
            selectedIndex = if (oauth) 1 else 0,
            enabled = enabled,
            onSelectedIndexChange = { index ->
                onDraftChange(draft.withAuthMode(if (index == 0) ProviderAuthModes.API_KEY else accountMode, provider))
            },
        )
    }
    if (oauth) {
        ProviderAccountControls(
            state = loginState,
            authMode = draft.authMode,
            enabled = enabled,
            browserError = browserError,
            onOpenBrowser = onOpenBrowser,
            onManageUsage = onManageUsage,
            onLogin = onLogin,
            onDisconnect = onDisconnect,
            onCancel = onCancel,
        )
    } else {
        Column(modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 16.dp)) {
            TextField(
                state = baseUrlState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = "Base URL",
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            )
            when {
                endpointPreview != null -> {
                    Text(
                        text = "POST $endpointPreview",
                        style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        softWrap = true,
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                    )
                }
                draft.baseUrl.isBlank() -> {
                    Text(
                        text = stringResource(R.string.provider_i18n_base_url_example, draft.protocol.placeholderBaseUrl),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            SecureTextField(
                state = apiKeyState,
                label = "API Key",
                enabled = enabled,
                visible = apiKeyVisible,
                trailingIcon = {
                    IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                        Icon(
                            painter = rememberSymbolPainter(
                                if (apiKeyVisible) MiuixIcons.Symbol.Show else MiuixIcons.Symbol.Hide,
                            ),
                            contentDescription = apiKeyToggleDescription,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (draft.protocol.isVertexAi) {
                Spacer(modifier = Modifier.height(12.dp))
                TextField(
                    state = vertexProjectState,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    label = "Project ID / Number",
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(12.dp))
                TextField(
                    state = vertexLocationState,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    label = "Location",
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    if (!oauth && draft.protocol.isOpenAi) {
        val preset = remember(draft.headers) {
            ProviderClientPreset.fromHeaders(draft.headers.map { it.header })
        }
        LaunchedEffect(preset) {
            if (preset == ProviderClientPreset.CODEX_COMPAT || preset == ProviderClientPreset.CODEX_CLI) {
                // 打开已配置 Codex 身份的服务商时预热最新版本，避免首次请求仍使用旧版 UA。
                CodexClientVersion.refreshAsync()
            }
        }
        var showAllPresets by rememberSaveable(provider.id) { mutableStateOf(false) }
        val commonPresets = remember {
            listOf(
                ProviderClientPreset.ETA,
                ProviderClientPreset.CODEX_COMPAT,
                ProviderClientPreset.CODEX_CLI,
                ProviderClientPreset.OPENCODE,
            )
        }
        // 默认只展示常用身份，避免十几个客户端选项把普通中转站配置淹没。
        val presets = remember(preset, showAllPresets) {
            if (showAllPresets || preset !in commonPresets) {
                commonPresets + ProviderClientPreset.entries.filterNot { it in commonPresets }
            } else {
                commonPresets
            }
        }
        val presetSummary = when {
            preset == ProviderClientPreset.ETA ->
                stringResource(R.string.provider_client_identity_generic_summary)
            preset == ProviderClientPreset.CODEX_COMPAT ->
                stringResource(R.string.provider_client_identity_compat_summary)
            else ->
                stringResource(R.string.provider_client_identity_other_summary, preset.displayName)
        }
        GlassSpinnerPreference(
            title = stringResource(R.string.provider_client_identity),
            items = remember(presets) { presets.map { DropdownItem(text = it.displayName) } },
            selectedIndex = presets.indexOf(preset).coerceAtLeast(0),
            enabled = enabled,
            summary = presetSummary,
            onSelectedIndexChange = { index ->
                val selected = presets.getOrNull(index) ?: return@GlassSpinnerPreference
                val headers = ProviderClientPreset.replaceHeaders(draft.headers.map { it.header }, selected)
                    .map { ProviderHeaderDraft(header = it) }
                onDraftChange(
                    draft.copy(
                        headers = headers,
                        protocol = if (selected == ProviderClientPreset.ETA) draft.protocol else selected.protocol,
                    ),
                )
            },
        )
        if (!showAllPresets) {
            Text(
                text = stringResource(
                    R.string.provider_client_identity_show_all,
                    ProviderClientPreset.entries.size,
                ),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(horizontal = 24.dp, vertical = 6.dp)
                    .clickable { showAllPresets = true },
            )
        } else if (preset in commonPresets) {
            Text(
                text = stringResource(R.string.provider_client_identity_hide_all),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(horizontal = 24.dp, vertical = 6.dp)
                    .clickable { showAllPresets = false },
            )
        }
        Text(
            text = stringResource(R.string.provider_client_identity_hint),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
    }
    val compactionLimitState = rememberDraftTextFieldState(
        draft.autoCompactionRoundLimit?.toString().orEmpty(),
    ) { text ->
        onDraftChange(
            draft.copy(
                autoCompactionRoundLimit = text.trim().toIntOrNull()?.coerceIn(0, 10_000),
            ),
        )
    }
    Spacer(modifier = Modifier.height(12.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.provider_auto_compaction_rounds),
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.provider_auto_compaction_rounds_summary),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        TextField(
            state = compactionLimitState,
            lineLimits = TextFieldLineLimits.SingleLine,
            inputTransformation = DecimalDigits,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            enabled = enabled,
            modifier = Modifier.width(128.dp),
        )
    }
    if (draft.protocol.supportsHostedWebSearch) {
        SwitchPreference(
            title = if (draft.protocol.isGemini) "Google Search" else stringResource(R.string.ui_server_side_web_search_ddb8e0),
            summary = if (draft.protocol.isGemini) null
            else stringResource(R.string.ui_allows_the_model_to_call_web_searches_provided_by_th_2f752f),
            checked = draft.hostedWebSearchEnabled,
            enabled = enabled,
            onCheckedChange = { onDraftChange(draft.copy(hostedWebSearchEnabled = it)) },
        )
    }
}

@Composable
private fun protocolSummaryText(protocol: ApiProtocol): String = stringResource(
    when (protocol) {
        ApiProtocol.OPENAI_RESPONSES -> R.string.provider_i18n_protocol_responses_summary
        ApiProtocol.ANTHROPIC_MESSAGES -> R.string.provider_i18n_protocol_messages_summary
        ApiProtocol.OPENAI_CHAT_COMPLETIONS -> R.string.provider_i18n_protocol_chat_summary
        ApiProtocol.GEMINI_INTERACTIONS -> R.string.provider_i18n_protocol_gemini_summary
        ApiProtocol.GEMINI_GENERATE_CONTENT -> R.string.provider_i18n_protocol_gemini_generate_summary
        ApiProtocol.GEMINI_VERTEX_AI -> R.string.provider_i18n_protocol_vertex_summary
    },
)
