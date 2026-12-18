package io.github.mangi.eta.ui.screens.mcp

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.mcp.McpHttpStatusException
import io.github.mangi.eta.agent.mcp.McpOAuthClient
import io.github.mangi.eta.agent.mcp.McpOAuthClientOverrides
import io.github.mangi.eta.agent.mcp.McpOAuthManager
import io.github.mangi.eta.agent.mcp.McpRunSnapshot
import io.github.mangi.eta.agent.mcp.McpServerManager
import io.github.mangi.eta.agent.mcp.McpToolExposure
import io.github.mangi.eta.agent.mcp.rea.ReaRuntimeManager
import io.github.mangi.eta.agent.mcp.server.EtaMcpServerHost
import io.github.mangi.eta.agent.mcp.validateMcpEndpoint
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.McpProtocolMode
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.repository.McpServerRepository
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SecretVisibilityToggleButton
import io.github.mangi.eta.ui.components.SecureTextField
import io.github.mangi.eta.ui.components.TopBarActionButton
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.glassOverlayTextFieldColors
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.screens.tools.GroupBatchTogglePill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.MoreConnections
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun McpServersScreen(
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val servers by McpServerRepository.serversFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    var showAdd by remember { mutableStateOf(false) }
    val nameState = remember { TextFieldState() }
    val urlState = remember { TextFieldState() }
    val tokenState = remember { TextFieldState() }
    val oauthClientIdState = remember { TextFieldState() }
    val oauthClientSecretState = remember { TextFieldState() }
    val oauthScopeState = remember { TextFieldState() }
    var addAuthMode by remember { mutableStateOf(McpAuthorizationType.NONE) }
    var showAddOAuthAdvanced by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var pendingAuthUrl by remember { mutableStateOf<String?>(null) }
    var authController by remember { mutableStateOf<AgentRunController?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { authController?.cancel() }
    }

    var oauthAuthorizedByServerId by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    LaunchedEffect(servers) {
        val oauthServers = servers.filter { it.authorizationType == McpAuthorizationType.OAUTH }
        oauthAuthorizedByServerId = if (oauthServers.isEmpty()) {
            emptyMap()
        } else {
            withContext(Dispatchers.IO) {
                oauthServers.associate { server ->
                    server.id to (McpServerRepository.oauthCredential(server.id)?.isAuthorized == true)
                }
            }
        }
    }

    val totalTools = servers.sumOf { it.tools.size }
    val totalEnabledTools = servers.sumOf { server ->
        server.tools.count { it.name in server.enabledToolNames }
    }
    val activeRunTools = servers.filter { it.enabled }.sumOf { it.activeTools.size }
    val allServersToolsEnabled = totalTools > 0 && totalEnabledTools == totalTools
    val onToggleAllServersTools: () -> Unit = {
        val target = !allServersToolsEnabled
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    McpServerRepository.setAllServersToolsEnabled(target)
                }
            }.onFailure { failure ->
                Toast.makeText(
                    context,
                    failure.message ?: resources.getString(R.string.settings_write_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val cancelAddAuth: () -> Unit = {
        authController?.cancel()
        authController = null
        pendingAuthUrl = null
        working = false
    }

    val resetAddForm: () -> Unit = {
        nameState.clearText()
        urlState.clearText()
        tokenState.clearText()
        oauthClientIdState.clearText()
        oauthClientSecretState.clearText()
        oauthScopeState.clearText()
        addAuthMode = McpAuthorizationType.NONE
        showAddOAuthAdvanced = false
        pendingAuthUrl = null
        error = null
    }

    val onConfirmAdd: () -> Unit = {
        val normalizedName = nameState.text.toString().trim()
        val normalizedUrl = urlState.text.toString().trim()
        val token = tokenState.text.toString()
        val selectedAuthMode = addAuthMode
        val oauthOverrides = McpOAuthClientOverrides(
            clientId = oauthClientIdState.text.toString(),
            clientSecret = oauthClientSecretState.text.toString(),
            scope = oauthScopeState.text.toString(),
        )
        error = when {
            normalizedName.isBlank() -> resources.getString(R.string.mcp_name_required)
            else -> runCatching { validateMcpEndpoint(normalizedUrl) }
                .exceptionOrNull()?.message
        }
        if (error == null) {
            scope.launch {
                working = true
                pendingAuthUrl = null
                val controller = AgentRunController()
                authController = controller
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        if (selectedAuthMode == McpAuthorizationType.OAUTH) {
                            val credential = McpOAuthManager.authorize(
                                serverUrl = normalizedUrl,
                                overrides = oauthOverrides,
                                controller = controller,
                            ) { authUrl ->
                                scope.launch {
                                    if (!controller.isCancelled) {
                                        pendingAuthUrl = authUrl
                                        openMcpOAuthBrowser(context, authUrl)?.let { browserErr ->
                                            error = browserErr
                                        }
                                    }
                                }
                            }
                            controller.throwIfCancelled()
                            val draft = McpServerSetting(
                                id = "",
                                name = normalizedName,
                                url = normalizedUrl,
                                protocolMode = McpProtocolMode.AUTO,
                                authorizationType = McpAuthorizationType.OAUTH,
                            )
                            val discovered = McpServerManager.discover(draft, credential.accessToken)
                            McpServerRepository.add(discovered, oauthCredential = credential)
                        } else {
                            val effectiveMode = if (selectedAuthMode == McpAuthorizationType.BEARER && token.isNotBlank()) {
                                McpAuthorizationType.BEARER
                            } else {
                                McpAuthorizationType.NONE
                            }
                            val draft = McpServerSetting(
                                id = "",
                                name = normalizedName,
                                url = normalizedUrl,
                                protocolMode = McpProtocolMode.AUTO,
                                authorizationType = effectiveMode,
                            )
                            val discovered = McpServerManager.discover(
                                draft,
                                if (effectiveMode == McpAuthorizationType.BEARER) token else null,
                            )
                            McpServerRepository.add(
                                discovered,
                                bearerToken = if (effectiveMode == McpAuthorizationType.BEARER) token else "",
                            )
                        }
                    }
                }
                if (authController === controller) authController = null
                working = false
                pendingAuthUrl = null
                result.onSuccess {
                    showAdd = false
                    resetAddForm()
                    val messageRes = if (it.toolsTruncationReason != null) {
                        R.string.mcp_server_added_truncated
                    } else {
                        R.string.mcp_server_added
                    }
                    Toast.makeText(
                        context,
                        resources.getString(messageRes, it.tools.size),
                        Toast.LENGTH_SHORT,
                    ).show()
                }.onFailure { failure ->
                    if (failure is AgentRunCancelledException) return@onFailure
                    val requiresOAuth = selectedAuthMode == McpAuthorizationType.NONE &&
                        failure is McpHttpStatusException &&
                        failure.code == 401 &&
                        failure.wwwAuthenticate?.let { McpOAuthClient.parseBearerChallenge(it.lines()) } != null
                    if (requiresOAuth) {
                        addAuthMode = McpAuthorizationType.OAUTH
                        error = resources.getString(R.string.mcp_oauth_detected_hint)
                    } else {
                        error = failure.message ?: resources.getString(R.string.mcp_connection_failed)
                    }
                }
            }
        }
    }

    ScaffoldPage(
        title = stringResource(R.string.route_mcp_servers),
        onBack = onBack,
        actions = {
            TopBarActionButton(
                icon = MiuixIcons.Symbol.Add,
                contentDescription = stringResource(R.string.mcp_add_server),
                onClick = { showAdd = true },
            )
        },
        overlay = {
            GlassDialog(
                show = showAdd,
                backdrop = currentGlassOverlayBackdrop(),
                title = stringResource(R.string.mcp_add_server),
                onDismissRequest = { if (!working) showAdd = false },
            ) {
                Column(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        GlassTextField(
                            state = nameState,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            label = stringResource(R.string.mcp_server_name),
                            enabled = !working,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        GlassTextField(
                            state = urlState,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            label = stringResource(R.string.mcp_server_url),
                            enabled = !working,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        McpAuthModeSelector(
                            selectedMode = addAuthMode,
                            enabled = !working,
                            onSelect = { mode ->
                                addAuthMode = mode
                                error = null
                            },
                        )
                        when (addAuthMode) {
                            McpAuthorizationType.BEARER -> {
                                var bearerVisible by remember { mutableStateOf(false) }
                                SecureTextField(
                                    state = tokenState,
                                    label = stringResource(R.string.mcp_bearer_optional),
                                    colors = glassOverlayTextFieldColors(),
                                    enabled = !working,
                                    visible = bearerVisible,
                                    trailingIcon = {
                                        SecretVisibilityToggleButton(
                                            visible = bearerVisible,
                                            enabled = !working,
                                            onToggle = { bearerVisible = !bearerVisible },
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            McpAuthorizationType.OAUTH -> {
                                Text(
                                    text = stringResource(
                                        when {
                                            working && pendingAuthUrl != null -> R.string.mcp_oauth_waiting_browser
                                            working -> R.string.mcp_oauth_discovering
                                            else -> R.string.mcp_oauth_add_hint
                                        },
                                    ),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                McpOAuthAdvancedFields(
                                    expanded = showAddOAuthAdvanced,
                                    onToggleExpanded = { showAddOAuthAdvanced = !showAddOAuthAdvanced },
                                    clientIdState = oauthClientIdState,
                                    clientSecretState = oauthClientSecretState,
                                    scopeState = oauthScopeState,
                                    enabled = !working,
                                )
                            }
                        }
                        error?.let {
                            Text(
                                text = it,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }
                    val activeAuthUrl = pendingAuthUrl
                    DialogActions(
                        modifier = Modifier.padding(top = 16.dp),
                        confirmText = when {
                            working && activeAuthUrl != null -> stringResource(R.string.mcp_oauth_open_browser)
                            working -> stringResource(R.string.mcp_connecting)
                            addAuthMode == McpAuthorizationType.OAUTH -> stringResource(R.string.mcp_oauth_authorize_and_add)
                            else -> stringResource(R.string.mcp_add_server)
                        },
                        confirmEnabled = !working || activeAuthUrl != null,
                        onCancel = {
                            if (working) {
                                cancelAddAuth()
                            } else {
                                showAdd = false
                            }
                        },
                        onConfirm = {
                            if (working && activeAuthUrl != null) {
                                error = openMcpOAuthBrowser(context, activeAuthUrl)
                            } else {
                                onConfirmAdd()
                            }
                        },
                    )
                }
            }
        },
    ) {
        item(key = "host") {
            val hostStatus by EtaMcpServerHost.status.collectAsStateWithLifecycle()
            SmallTitle(stringResource(R.string.mcp_group_local_service))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = stringResource(R.string.mcp_host_title),
                    summary = stringResource(R.string.mcp_host_entry_summary),
                    endActions = {
                        Text(
                            text = if (hostStatus.running) {
                                stringResource(R.string.mcp_host_status_running)
                            } else {
                                stringResource(R.string.status_disabled)
                            },
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = if (hostStatus.running) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantActions
                            },
                        )
                    },
                    onClick = { onNavigate(AppRoute.McpServerHost) },
                )
            }
        }
        item(key = "exposure") {
            var exposureMode by remember { mutableStateOf(Prefs.mcpToolExposureMode()) }
            SmallTitle(stringResource(R.string.mcp_group_tool_exposure))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExposureOption(
                            title = stringResource(R.string.mcp_exposure_direct),
                            summary = stringResource(R.string.mcp_exposure_direct_summary),
                            selected = exposureMode == McpToolExposure.DIRECT,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                exposureMode = McpToolExposure.DIRECT
                                Prefs.setMcpToolExposureMode(McpToolExposure.DIRECT)
                            },
                        )
                        ExposureOption(
                            title = stringResource(R.string.mcp_exposure_search),
                            summary = stringResource(R.string.mcp_exposure_search_summary),
                            selected = exposureMode == McpToolExposure.SEARCH,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                exposureMode = McpToolExposure.SEARCH
                                Prefs.setMcpToolExposureMode(McpToolExposure.SEARCH)
                            },
                        )
                        ExposureOption(
                            title = stringResource(R.string.mcp_exposure_auto),
                            summary = stringResource(
                                R.string.mcp_exposure_auto_summary,
                                McpToolExposure.AUTO_SEARCH_THRESHOLD,
                            ),
                            selected = exposureMode == McpToolExposure.AUTO,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                exposureMode = McpToolExposure.AUTO
                                Prefs.setMcpToolExposureMode(McpToolExposure.AUTO)
                            },
                        )
                    }
                }
            }
        }
        item(key = "rea") {
            var reaStatus by remember { mutableStateOf(ReaRuntimeManager.status(context)) }
            var reaEnabled by remember { mutableStateOf(Prefs.isEnabled(Prefs.Keys.AGENT_REA_ENABLED)) }
            var preparing by remember { mutableStateOf(false) }
            SmallTitle(stringResource(R.string.mcp_group_rea))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.mcp_rea_title),
                                style = MiuixTheme.textStyles.body1,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(R.string.mcp_rea_switch_summary),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            )
                            Text(
                                text = reaStatusText(reaStatus),
                                style = MiuixTheme.textStyles.body2,
                                color = if (reaStatus.linuxReady && reaStatus.runtimeVersion != null && reaStatus.nodeReady) {
                                    MiuixTheme.colorScheme.primary
                                } else {
                                    MiuixTheme.colorScheme.onSurfaceVariantActions
                                },
                            )
                        }
                        Switch(
                            checked = reaEnabled,
                            onCheckedChange = { enabled ->
                                reaEnabled = enabled
                                Prefs.localAgentPreferences()
                                    ?.edit()
                                    ?.putBoolean(Prefs.Keys.AGENT_REA_ENABLED, enabled)
                                    ?.apply()
                            },
                        )
                    }
                    TextButton(
                        text = if (preparing) {
                            stringResource(R.string.mcp_rea_preparing)
                        } else {
                            stringResource(R.string.mcp_rea_action_prepare)
                        },
                        onClick = {
                            if (preparing) return@TextButton
                            scope.launch {
                                preparing = true
                                runCatching {
                                    withContext(Dispatchers.IO) { ReaRuntimeManager.prepare(context) }
                                }.onSuccess { status ->
                                    reaStatus = status
                                }.onFailure { failure ->
                                    Toast.makeText(
                                        context,
                                        resources.getString(
                                            R.string.mcp_rea_prepare_failed,
                                            failure.message ?: failure.javaClass.simpleName,
                                        ),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                                preparing = false
                            }
                        },
                    )
                }
            }
        }
        item(key = "servers") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SmallTitle(
                        if (servers.isEmpty()) {
                            stringResource(R.string.mcp_group_external_servers)
                        } else {
                            stringResource(R.string.mcp_configured_servers, servers.size)
                        },
                    )
                }
                if (totalTools > 0) {
                    GroupBatchTogglePill(
                        allEnabled = allServersToolsEnabled,
                        onToggleAll = onToggleAllServersTools,
                    )
                }
            }
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (servers.isEmpty()) {
                    ListEmptyState(
                        title = stringResource(R.string.mcp_empty_title),
                        summary = stringResource(R.string.mcp_empty_summary),
                        icon = MiuixIcons.Symbol.MoreConnections,
                        action = {
                            TextButton(
                                text = stringResource(R.string.mcp_add_server),
                                onClick = { showAdd = true },
                            )
                        },
                    )
                } else {
                    servers.forEach { server ->
                        val summaryText = if (
                            server.authorizationType == McpAuthorizationType.OAUTH &&
                            oauthAuthorizedByServerId[server.id] == false
                        ) {
                            stringResource(R.string.mcp_server_row_summary_reauth)
                        } else {
                            val summaryRes = if (server.toolsTruncationReason != null) {
                                R.string.mcp_server_row_summary_truncated
                            } else {
                                R.string.mcp_server_row_summary
                            }
                            stringResource(
                                summaryRes,
                                server.activeTools.size,
                                server.tools.size,
                            )
                        }
                        ArrowPreference(
                            title = server.name,
                            summary = summaryText,
                            onClick = { onNavigate(AppRoute.McpServerDetail(server.id)) },
                        )
                    }
                }
            }
            if (activeRunTools > McpRunSnapshot.DIRECT_TOOL_LIMIT) {
                FooterHint(
                    text = stringResource(
                        R.string.mcp_catalog_mode_hint,
                        activeRunTools,
                        McpRunSnapshot.DIRECT_TOOL_LIMIT,
                    ),
                )
            }
        }
    }
}
/**
 * 将可能带大量换行、标题井号与列表前缀的 MCP 工具原始说明收敛为紧凑的折叠态预览文本。
 */
internal fun collapseDescriptionPreview(raw: String): String =
    raw.lineSequence()
        .map { line ->
            line.trim()
                .removePrefix("### ")
                .removePrefix("## ")
                .removePrefix("# ")
                .removePrefix("- ")
                .removePrefix("* ")
                .trim()
        }
        .filter { it.isNotEmpty() }
        .joinToString(" · ")

private fun McpDiscoveryTruncation.summaryRes(): Int = when (this) {
    McpDiscoveryTruncation.TOOL_LIMIT -> R.string.mcp_tools_truncated_tool_limit
    McpDiscoveryTruncation.PAGE_LIMIT -> R.string.mcp_tools_truncated_page_limit
    McpDiscoveryTruncation.SIZE_LIMIT -> R.string.mcp_tools_truncated_size_limit
    McpDiscoveryTruncation.CURSOR_LOOP -> R.string.mcp_tools_truncated_cursor_loop
}

@Composable
private fun ExposureOption(
    title: String,
    summary: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.defaultColors(
            color = if (selected) {
                MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
            } else {
                MiuixTheme.colorScheme.surfaceVariant
            },
        ),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.body2,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                color = if (selected) {
                    MiuixTheme.colorScheme.primary
                } else {
                    MiuixTheme.colorScheme.onSurface
                },
            )
            Text(
                text = summary,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
    }
}

@Composable
private fun reaStatusText(status: ReaRuntimeManager.Status): String {
    val base = when {
        !status.linuxReady -> stringResource(R.string.mcp_rea_status_missing_env)
        status.runtimeVersion == null -> stringResource(R.string.mcp_rea_status_missing_runtime)
        !status.nodeReady -> stringResource(R.string.mcp_rea_status_missing_node)
        else -> stringResource(R.string.mcp_rea_status_ready, status.runtimeVersion)
    }
    return if (status.running) {
        "$base · ${stringResource(R.string.mcp_rea_status_running)}"
    } else {
        base
    }
}
