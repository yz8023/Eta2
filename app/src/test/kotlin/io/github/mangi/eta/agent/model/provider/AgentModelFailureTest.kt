package io.github.mangi.eta.agent.model.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentModelFailureTest {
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
}
