package io.github.mangi.eta.agent.model.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentModelFailureTest {
    @Test
    fun concurrencyLimitStaysRetryableAndExposesReason() {
        val failure = AgentModelFailure.http(
            429,
            """{"error":{"code":"gateway_concurrency_limit","type":"rate_limit_error",
                "message":"Concurrency limit exceeded for user, please retry later"}}""",
        )
        assertTrue(failure.retryable)
        assertTrue(failure.message.orEmpty().contains("code=gateway_concurrency_limit"))
        assertTrue(failure.message.orEmpty().contains("type=rate_limit_error"))
        assertTrue(
            AgentModelFailure.stream(
                org.json.JSONObject(
                    """{"code":"gateway_concurrency_limit","type":"rate_limit_error"}""",
                ),
                "并发受限",
            ).retryable,
        )
    }

    @Test
    fun upstreamHttp2StreamErrorIsRetryable() {
        val failure = AgentModelFailure.stream(
            org.json.JSONObject(
                """{"code":"upstream_http2_stream_error","message":"Upstream HTTP/2 stream failed"}""",
            ),
            "模型接口 SSE 返回错误",
        )
        assertTrue(failure.retryable)
    }

    @Test
    fun inactiveAccountShowsStructuredReasonWithoutEchoingMessage() {
        val failure = AgentModelFailure.http(
            401,
            """{"error":{"code":"USER_INACTIVE","message":"private prompt fixture"}}""",
        )
        assertEquals("ACCOUNT_INACTIVE", failure.code)
        assertFalse(failure.retryable)
        assertTrue(failure.message.orEmpty().contains("未激活"))
        assertTrue(failure.message.orEmpty().contains("code=USER_INACTIVE"))
        assertFalse(failure.message.orEmpty().contains("private prompt"))
    }

    @Test
    fun quotaFailureIncludesProviderCodeAndStaysPermanent() {
        val failure = AgentModelFailure.http(
            429,
            """{"error":{"code":"quota_exceeded","type":"insufficient_quota"}}""",
        )
        assertFalse(failure.retryable)
        assertTrue(failure.message.orEmpty().contains("额度"))
        assertTrue(failure.message.orEmpty().contains("code=quota_exceeded"))
        assertTrue(failure.message.orEmpty().contains("type=insufficient_quota"))
    }

    @Test
    fun uppercaseQuotaCodeIsAlsoPermanent() {
        val failure = AgentModelFailure.http(429, """{"error":{"code":"QUOTA_EXCEEDED"}}""")
        assertFalse(failure.retryable)
        assertTrue(failure.message.orEmpty().contains("code=QUOTA_EXCEEDED"))
    }

    @Test
    fun http400KeepsGenericMessageWithoutStructuredDetail() {
        val failure = AgentModelFailure.http(400, """{"error":{"code":"invalid_request"}}""")
        assertEquals(AgentModelFailure.http(400, "{}").message, failure.message)
    }

    @Test
    fun clientNotAllowedExplainsProviderPolicyWithoutImpersonationAdvice() {
        val failure = AgentModelFailure.http(
            403,
            """{"error":{"code":"client_not_allowed","type":"permission_error",
                "message":"请升级客户端至最新版本后重试"}}""",
        )
        assertEquals("CLIENT_NOT_ALLOWED", failure.code)
        assertFalse(failure.retryable)
        assertTrue(failure.message.orEmpty().contains("服务商访问策略"))
        assertFalse(failure.message.orEmpty().contains("Codex CLI"))
        assertTrue(failure.message.orEmpty().contains("code=client_not_allowed"))
        assertFalse(failure.message.orEmpty().contains("请升级客户端"))
    }

    @Test
    fun latestClaudeCodeAllowlistErrorIsDiagnosedWithoutAddingAnImpersonationPreset() {
        val failure = AgentModelFailure.http(
            403,
            """{"error":{"code":"client_not_allowed","type":"permission_error",
                "message":"本站 Claude 模型仅支持最新 Claude Code 客户端使用"}}""",
        )

        assertEquals("CLIENT_NOT_ALLOWED", failure.code)
        assertFalse(failure.retryable)
        assertTrue(failure.message.orEmpty().contains("只允许最新版 Claude Code"))
        assertTrue(failure.message.orEmpty().contains("不会冒充 Claude Code"))
        assertFalse(failure.message.orEmpty().contains("User-Agent"))
    }

    @Test
    fun claudeCodeOnlyPolicyExplainsThatEtaCannotImpersonateTheOfficialClient() {
        val failure = AgentModelFailure.http(
            403,
            """{"error":{"code":"client_not_allowed","type":"permission_error",
                "message":"本站 Claude 模型仅支持最新 Claude Code 客户端使用"}}""",
        )

        assertEquals("CLIENT_NOT_ALLOWED", failure.code)
        assertFalse(failure.retryable)
        assertTrue(failure.message.orEmpty().contains("只允许最新版 Claude Code"))
        assertTrue(failure.message.orEmpty().contains("不会冒充 Claude Code"))
    }

    @Test
    fun chatCompletionsDisabledExplainsResponsesSwitch() {
        val failure = AgentModelFailure.http(
            400,
            """{"error":{"code":"chat_completions_disabled","type":"invalid_request_error",
                "message":"Use /v1/responses instead."}}""",
        )
        assertEquals("CHAT_COMPLETIONS_DISABLED", failure.code)
        assertFalse(failure.retryable)
        assertTrue(failure.message.orEmpty().contains("Chat Completions"))
        assertTrue(failure.message.orEmpty().contains("请求头"))
    }

    @Test
    fun thirdPartyPolicyNoticeIsClassifiedAndNotRetried() {
        val failure = AgentModelFailure.http(
            403,
            """检测到近期正在使用第三方客户端或代理调用 API，低质量负收益的第三方客户端流量将触发自动封号。""",
        )

        assertEquals("UPSTREAM_CLIENT_POLICY", failure.code)
        assertFalse(failure.retryable)
        assertTrue(failure.message.orEmpty().contains("不会自动重试"))
        assertFalse(failure.message.orEmpty().contains("低质量负收益"))
    }

    @Test
    fun thirdPartyPolicyStreamErrorIsNotRetried() {
        val failure = AgentModelFailure.stream(
            org.json.JSONObject(
                """{"message":"This third-party client/proxy policy notice requires an authorized client."}""",
            ),
            "stream error",
        )

        assertEquals("UPSTREAM_CLIENT_POLICY", failure.code)
        assertFalse(failure.retryable)
    }

    @Test
    fun topLevelClientGateCodeIsRecognized() {
        val failure = AgentModelFailure.http(
            403,
            """{"code":"client_not_allowed","message":"client not allowed"}""",
        )
        assertEquals("CLIENT_NOT_ALLOWED", failure.code)
        assertTrue(failure.message.orEmpty().contains("code=client_not_allowed"))
        assertFalse(failure.message.orEmpty().contains("client not allowed"))
    }
}
