package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.agent.auth.CodexOAuth
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderClientPreset
import io.github.mangi.eta.data.provider.ProviderConnectionProfile
import java.util.UUID
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

internal object ProviderRequestHeaders {
    // xAI 订阅代理校验的是它自己的协议兼容版本，不能用 Eta 的应用版本替代。
    private const val GROK_PROTOCOL_VERSION = "1.0.77"

    fun mergeInto(
        builder: Headers.Builder,
        baseUrl: String,
        customHeaders: List<CustomHeader>,
        sessionId: String = UUID.randomUUID().toString(),
        authMode: String = ProviderAuthModes.API_KEY,
        model: String? = null,
    ) {
        val profile = ProviderConnectionProfile.forAuthMode(authMode)
        if (profile != null) {
            require(customHeaders.none { isSubscriptionManagedHeader(it.name) }) {
                "订阅连接的认证、Cookie 与路由请求头由 Eta 管理，不能自定义覆盖"
            }
        }
        val preset = ProviderClientPreset.fromHeaders(customHeaders)
        builder.set("User-Agent", "Eta")
        CustomHeaderFilter.mergeInto(builder, customHeaders)
        applyClientSessionHeaders(builder, preset, sessionId)
        if (preset == ProviderClientPreset.CODEX_COMPAT || preset.isFullCodexProfile) {
            builder.removeAll("OpenAI-Beta")
        }
        if (preset == ProviderClientPreset.CODEX_COMPAT) {
            builder.removeAll("session-id")
        }
        if (profile == ProviderConnectionProfile.XAI_GROK) {
            builder.set("X-XAI-Token-Auth", "xai-grok-cli")
            builder.set("x-grok-client-version", GROK_PROTOCOL_VERSION)
            model?.let { builder.set("x-grok-model-override", it) }
        }
        if (preset == ProviderClientPreset.GROK_CLI) {
            model?.let { builder.set("x-grok-model-override", it) }
        }
        if (profile == ProviderConnectionProfile.OPENAI_CODEX) {
            builder.set("originator", CodexOAuth.ORIGINATOR)
            builder.set("OpenAI-Beta", "responses=experimental")
            builder.set("session_id", sessionId)
        }
        if (baseUrl.toHttpUrlOrNull()?.host == "opencode.ai") {
            // 会话头由 Runtime 持有，避免固定自定义值把所有对话合并到同一路由。
            builder.set(
                "x-opencode-session",
                UUID.nameUUIDFromBytes(sessionId.toByteArray(Charsets.UTF_8)).toString(),
            )
        }
        if (baseUrl.toHttpUrlOrNull()?.host.equals("openrouter.ai", ignoreCase = true) &&
            builder["x-session-id"] == null
        ) {
            // OpenRouter 通过 x-session-id 将同一会话路由至相同上游副本以提高缓存命中率。
            builder.set(
                "x-session-id",
                UUID.nameUUIDFromBytes(sessionId.toByteArray(Charsets.UTF_8)).toString(),
            )
        }
    }

    /** 预设中无法静态保存的会话级请求头按会话生成，保证同一对话复用同一标识。 */
    private fun applyClientSessionHeaders(
        builder: Headers.Builder,
        preset: ProviderClientPreset,
        sessionId: String,
    ) {
        when (preset) {
            ProviderClientPreset.CODEX_COMPAT -> if (builder["session_id"] == null) {
                builder.set("session_id", sessionId)
            }
            ProviderClientPreset.CODEX_DESKTOP,
            ProviderClientPreset.CODEX_TUI,
            ProviderClientPreset.CODEX_VSCODE,
            ProviderClientPreset.CODEX_CLI -> {
                val installationId = Prefs.clientInstallationId()
                val codexSessionId = stableUuid("$installationId:$sessionId:session")
                val threadId = stableUuid("$installationId:$sessionId:thread")
                val windowId = stableUuid("$installationId:$sessionId:window")
                val requestId = UUID.randomUUID().toString()
                builder.set("session_id", codexSessionId)
                builder.set("session-id", codexSessionId)
                builder.set("thread-id", threadId)
                builder.set("x-client-request-id", requestId)
                builder.set("x-codex-installation-id", installationId)
                builder.set("x-codex-window-id", windowId)
                builder.set(
                    "x-codex-turn-metadata",
                    JSONObject()
                        .put("installation_id", installationId)
                        .put("session_id", codexSessionId)
                        .put("thread_id", threadId)
                        .put("window_id", windowId)
                        .put("turn_id", requestId)
                        .put("sandbox", JSONObject().put("type", "workspace-write"))
                        .toString(),
                )
            }
            ProviderClientPreset.CLAUDE_CODE_MESSAGES -> {
                builder.set("x-claude-code-session-id", sessionId)
            }
            ProviderClientPreset.OPENCODE -> {
                // 官方 CLI 还会携带项目标识，补齐后更容易被中转站识别为真实客户端。
                if (builder["x-opencode-project"] == null) {
                    builder.set("x-opencode-project", "global")
                }
                if (builder["x-opencode-session"] == null) {
                    builder.set(
                        "x-opencode-session",
                        UUID.nameUUIDFromBytes(sessionId.toByteArray(Charsets.UTF_8)).toString(),
                    )
                }
                if (builder["x-opencode-request"] == null) {
                    builder.set("x-opencode-request", UUID.randomUUID().toString())
                }
            }
            ProviderClientPreset.GITHUB_COPILOT -> if (builder["X-Request-Id"] == null) {
                builder.set("X-Request-Id", UUID.randomUUID().toString())
            }
            ProviderClientPreset.ZCODE -> {
                if (builder["x-session-id"] == null) {
                    builder.set("x-session-id", sessionId)
                }
                if (builder["x-request-id"] == null) {
                    builder.set("x-request-id", UUID.randomUUID().toString())
                }
                if (builder["x-zcode-trace-id"] == null) {
                    builder.set("x-zcode-trace-id", UUID.randomUUID().toString().replace("-", ""))
                }
            }
            else -> Unit
        }
    }

    private fun stableUuid(value: String): String =
        runCatching { UUID.fromString(value).toString() }.getOrElse {
            UUID.nameUUIDFromBytes(value.toByteArray(Charsets.UTF_8)).toString()
        }

    private fun isSubscriptionManagedHeader(name: String): Boolean {
        val normalized = name.trim().lowercase()
        return CustomHeaderFilter.isForbidden(normalized) ||
            normalized in setOf(
                "cookie", "proxy-authorization", "api-key", "user-agent", "origin", "referer", "originator", "session-id",
                "session_id",
            ) || normalized.startsWith("x-grok-") || normalized.startsWith("x-xai-") ||
            normalized.startsWith("openai-") || normalized.startsWith("x-openai-") ||
            normalized.startsWith("chatgpt-") || normalized == "x-authenticateresponse"
    }
}
