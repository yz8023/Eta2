package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderClientPreset
import okhttp3.Headers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderRequestHeadersTest {
    @Test
    fun codexUsesEtaOriginatorAndTheRuntimeSession() {
        val builder = Headers.Builder()
        ProviderRequestHeaders.mergeInto(builder, "https://chatgpt.com/backend-api/codex", emptyList(),
            sessionId = "conversation-fixture", authMode = ProviderAuthModes.OPENAI_CHATGPT)
        val headers = builder.build()
        assertEquals("eta", headers["originator"])
        assertEquals("conversation-fixture", headers["session_id"])
        assertEquals("responses=experimental", headers["OpenAI-Beta"])
    }

    @Test
    fun grokSubscriptionDeclaresProtocolVersionAndManagedModelRouting() {
        val builder = Headers.Builder()
        ProviderRequestHeaders.mergeInto(
            builder, "https://cli-chat-proxy.grok.com/v1", emptyList(),
            authMode = ProviderAuthModes.XAI_GROK, model = "grok-fixture",
        )
        val headers = builder.build()
        assertEquals("xai-grok-cli", headers["X-XAI-Token-Auth"])
        assertEquals("grok-fixture", headers["x-grok-model-override"])
        assertEquals("Eta", headers["User-Agent"])
        assertEquals("1.0.77", headers["x-grok-client-version"])
    }

    @Test
    fun grokCatalogUsesVersionHeaderWithoutAModelOverride() {
        val builder = Headers.Builder()
        ProviderRequestHeaders.mergeInto(
            builder, "https://cli-chat-proxy.grok.com/v1", emptyList(),
            authMode = ProviderAuthModes.XAI_GROK,
        )
        assertEquals("1.0.77", builder.build()["x-grok-client-version"])
        assertNull(builder.build()["x-grok-model-override"])
    }

    @Test
    fun grokRoutingHeadersAreNotAddedToApiKeyOrCodexConnections() {
        for (mode in listOf(ProviderAuthModes.API_KEY, ProviderAuthModes.OPENAI_CHATGPT)) {
            val builder = Headers.Builder()
            ProviderRequestHeaders.mergeInto(
                builder, "https://api.x.ai/v1", emptyList(), authMode = mode, model = "fixture",
            )
            val headers = builder.build()
            assertNull(headers["x-grok-client-version"])
            assertNull(headers["x-grok-model-override"])
            assertNull(headers["X-XAI-Token-Auth"])
        }
    }

    @Test
    fun grokCliProfileUsesVersionFromClientReference() {
        val configured = ProviderClientPreset.replaceHeaders(
            emptyList(),
            ProviderClientPreset.GROK_CLI,
        )
        val builder = Headers.Builder()
        ProviderRequestHeaders.mergeInto(
            builder,
            "https://api.x.ai/v1",
            configured,
            sessionId = "grok-session",
            model = "grok-fixture",
        )
        val headers = builder.build()
        assertEquals("grok-cli/1.1.7", headers["User-Agent"])
        assertEquals("1.1.7", headers["x-grok-client-version"])
        assertEquals("xai-grok-cli", headers["X-XAI-Token-Auth"])
        assertEquals("grok-fixture", headers["x-grok-model-override"])
    }

    @Test
    fun subscriptionRejectsCustomAuthenticationAndRoutingHeaders() {
        listOf("Authorization", "Cookie", "X-Grok-Client-Version", "X-Grok-Model-Override", "OpenAI-Project", "ChatGPT-Account-ID", "Originator", "Session-Id", "Session_Id").forEach { name ->
            val failure = runCatching {
                ProviderRequestHeaders.mergeInto(
                    Headers.Builder(), "https://api.openai.com/v1", listOf(CustomHeader(name, "secret-fixture")),
                    authMode = ProviderAuthModes.OPENAI_CHATGPT,
                )
            }.exceptionOrNull()
            assertTrue(name, failure is IllegalArgumentException)
            assertTrue(failure?.message?.contains("secret-fixture") == false)
        }
    }

    @Test
    fun openCodeSessionIsStableAndIsolatedFromOtherConversations() {
        val first = headers("https://opencode.ai/zen/go/v1", "conversation-1")
        val retry = headers("https://opencode.ai/zen/go/v1", "conversation-1")
        val next = headers("https://opencode.ai/zen/go/v1", "conversation-2")
        assertEquals(first["x-opencode-session"], retry["x-opencode-session"])
        assertNotEquals(first["x-opencode-session"], next["x-opencode-session"])
        assertEquals("Eta", first["User-Agent"])
    }

    @Test
    fun sessionHeaderDoesNotLeakToUnrelatedHosts() {
        listOf("https://example.com/v1", "https://opencode.ai.example.com/v1").forEach {
            val built = headers(it, "conversation-1")
            assertNull(built["x-opencode-session"])
            assertNull(built["x-session-id"])
        }
    }

    @Test
    fun openRouterSessionAffinityHeaderIsStableAndRespectsExplicitCustomOverride() {
        val first = headers("https://openrouter.ai/api/v1", "conversation-1")
        val retry = headers("https://openrouter.ai/api/v1", "conversation-1")
        val next = headers("https://openrouter.ai/api/v1", "conversation-2")
        assertNotEquals(null, first["x-session-id"])
        assertEquals(first["x-session-id"], retry["x-session-id"])
        assertNotEquals(first["x-session-id"], next["x-session-id"])

        val custom = Headers.Builder().also {
            ProviderRequestHeaders.mergeInto(
                it,
                "https://openrouter.ai/api/v1",
                listOf(CustomHeader("X-Session-Id", "custom-affinity")),
                "conversation-1",
            )
        }.build()
        assertEquals(listOf("custom-affinity"), custom.values("x-session-id"))
    }

    @Test
    fun clientPresetAppliesIdentityAndStableSessionHeaders() {
        val preset = ProviderClientPreset.OPENCODE
        val headers = ProviderClientPreset.replaceHeaders(emptyList(), preset)
        assertEquals(preset, ProviderClientPreset.fromHeaders(headers))

        val builder = Headers.Builder()
        ProviderRequestHeaders.mergeInto(
            builder, "https://relay.example.com/v1", headers, sessionId = "conversation-1",
        )
        val result = builder.build()
        assertEquals(preset.userAgent, result["User-Agent"])
        assertEquals("cli", result["x-opencode-client"])
        assertEquals(
            java.util.UUID.nameUUIDFromBytes("conversation-1".toByteArray(Charsets.UTF_8)).toString(),
            result["x-opencode-session"],
        )
    }

    @Test
    fun codexPresetAddsSessionHeaderWithoutSubscriptionAuth() {
        val headers = ProviderClientPreset.replaceHeaders(emptyList(), ProviderClientPreset.CODEX_CLI)
        val builder = Headers.Builder()
        ProviderRequestHeaders.mergeInto(
            builder, "https://relay.example.com/v1", headers, sessionId = "conversation-2",
        )
        val result = builder.build()
        assertTrue(result["User-Agent"].orEmpty().startsWith("codex_cli_rs/"))
        assertTrue(result["User-Agent"].orEmpty().endsWith(" (Ubuntu 24.04; x86_64) codex-cli"))
        assertEquals("codex_cli_rs", result["originator"])
        assertNull(result["OpenAI-Beta"])
        val sessionId = result["session_id"].orEmpty()
        assertTrue(runCatching { java.util.UUID.fromString(sessionId) }.isSuccess)
        assertEquals(sessionId, result["session-id"])
        assertTrue(result["thread-id"].orEmpty().isNotBlank())
        assertTrue(result["x-codex-installation-id"].orEmpty().isNotBlank())
        assertTrue(result["x-codex-window-id"].orEmpty().isNotBlank())
        val turnMetadata = JSONObject(result["x-codex-turn-metadata"].orEmpty())
        assertEquals(sessionId, turnMetadata.getString("session_id"))
        assertEquals(result["thread-id"], turnMetadata.getString("thread_id"))
        assertTrue(turnMetadata.getString("turn_id").isNotBlank())
        assertTrue(result["x-client-request-id"].orEmpty().isNotBlank())
    }

    @Test
    fun claudeCodeProfileAddsMessagesVersionHeadersAndSessionId() {
        val headers = ProviderClientPreset.replaceHeaders(
            emptyList(),
            ProviderClientPreset.CLAUDE_CODE_MESSAGES,
        )
        assertEquals(
            ProviderClientPreset.CLAUDE_CODE_MESSAGES,
            ProviderClientPreset.fromHeaders(headers, io.github.mangi.eta.data.model.ApiProtocol.ANTHROPIC_MESSAGES),
        )
        val builder = Headers.Builder()
        ProviderRequestHeaders.mergeInto(
            builder,
            "https://api.anthropic.com/v1",
            headers,
            sessionId = "conversation-claude",
        )
        val result = builder.build()
        assertEquals("claude-cli/2.1.355 (external, cli)", result["User-Agent"])
        assertEquals("cli", result["x-app"])
        assertEquals("cc_version=2.1.355", result["x-anthropic-billing-header"])
        assertEquals("1.24.0", result["x-stainless-package-version"])
        assertEquals("conversation-claude", result["x-claude-code-session-id"])
    }

    @Test
    fun codexCompatPresetRestoresLegacySingleHeaderBehavior() {
        val headers = ProviderClientPreset.replaceHeaders(emptyList(), ProviderClientPreset.CODEX_COMPAT)
        assertEquals(ProviderClientPreset.CODEX_COMPAT, ProviderClientPreset.fromHeaders(headers))
        assertEquals(listOf("originator"), headers.map { it.name.lowercase() })

        val builder = Headers.Builder()
        ProviderRequestHeaders.mergeInto(
            builder, "https://relay.example.com/v1", headers, sessionId = "conversation-3",
        )
        val result = builder.build()
        assertEquals("Eta", result["User-Agent"])
        assertEquals("codex_cli_rs", result["originator"])
        assertNull(result["OpenAI-Beta"])
        assertEquals("conversation-3", result["session_id"])
    }

    @Test
    fun codexCompatIsDetectedFromLegacyHeadersAndStripsCliExtras() {
        val legacy = listOf(
            CustomHeader("User-Agent", "codex_cli_rs/0.150.0 (Android 16; arm64-v8a) xterm-256color"),
            CustomHeader("Originator", "codex_cli_rs"),
            CustomHeader("OpenAI-Beta", "responses=experimental"),
        )
        assertEquals(ProviderClientPreset.CODEX_CLI, ProviderClientPreset.fromHeaders(legacy))

        val switched = ProviderClientPreset.replaceHeaders(legacy, ProviderClientPreset.CODEX_COMPAT)
        assertEquals(ProviderClientPreset.CODEX_COMPAT, ProviderClientPreset.fromHeaders(switched))
        assertTrue(switched.none { it.name.equals("User-Agent", ignoreCase = true) })
        assertTrue(switched.none { it.name.equals("OpenAI-Beta", ignoreCase = true) })
    }

    @Test
    fun codexPresetDropsStaleBetaAndHyphenSessionHeaders() {
        val headers = listOf(
            CustomHeader("originator", "codex_cli_rs"),
            CustomHeader("OpenAI-Beta", "responses=experimental"),
            CustomHeader("Session-Id", "stale"),
        )
        val builder = Headers.Builder()
        ProviderRequestHeaders.mergeInto(
            builder, "https://relay.example.com/v1", headers, sessionId = "conversation-4",
        )
        val result = builder.build()
        assertNull(result["OpenAI-Beta"])
        assertNull(result["session-id"])
        assertEquals("conversation-4", result["session_id"])
        assertEquals("Eta", result["User-Agent"])
    }

    @Test
    fun clientPresetSwitchRemovesOldIdentityButKeepsUserHeaders() {
        val initial = ProviderClientPreset.replaceHeaders(
            listOf(CustomHeader("X-Custom", "keep-me")),
            ProviderClientPreset.CLINE,
        )
        val switched = ProviderClientPreset.replaceHeaders(initial, ProviderClientPreset.CURSOR)
        assertEquals(ProviderClientPreset.CURSOR, ProviderClientPreset.fromHeaders(switched))
        assertTrue(switched.none { it.name.equals("X-Client-Type", ignoreCase = true) })
        assertEquals("keep-me", switched.first { it.name == "X-Custom" }.value)
    }

    @Test
    fun customUserAgentOverridesDefaultButSessionAndAuthStayManaged() {
        val builder = Headers.Builder().add("Authorization", "Bearer test-key")
        ProviderRequestHeaders.mergeInto(
            builder, "https://opencode.ai/zen/go/v1",
            listOf(
                CustomHeader("user-agent", "test-client"),
                CustomHeader("Authorization", "bad"),
                CustomHeader("X-OpenCode-Session", "fixed"),
            ),
            "conversation-1",
        )
        val result = builder.build()
        assertEquals("test-client", result["User-Agent"])
        assertEquals(1, result.values("User-Agent").size)
        assertEquals("Bearer test-key", result["Authorization"])
        assertNotEquals("fixed", result["x-opencode-session"])
    }

    @Test
    fun editorRejectsInvalidAndDuplicateHeadersWithoutEchoingValues() {
        assertNull(CustomHeaderFilter.validationError(listOf(CustomHeader("User-Agent", "test-client"))))
        listOf(
            listOf(CustomHeader("X-Test", "secret\r\nInjected: value")),
            listOf(CustomHeader("bad:name", "secret")),
            listOf(CustomHeader("Authorization", "secret")),
            listOf(CustomHeader("X-Test", "1"), CustomHeader(" x-test ", "2")),
        ).forEach { headers ->
            val error = CustomHeaderFilter.validationError(headers)
            assertTrue(error != null && !error.contains("secret"))
        }
    }

    private fun headers(url: String, session: String): Headers = Headers.Builder().also {
        ProviderRequestHeaders.mergeInto(it, url, emptyList(), session)
    }.build()
}
