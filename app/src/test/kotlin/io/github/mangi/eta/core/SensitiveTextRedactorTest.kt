package io.github.mangi.eta.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveTextRedactorTest {
    @Test
    fun masksGatewayAndProviderSecretsInDiagnosticText() {
        val source = """
            url=https://127.0.0.1:3430/?k=0123456789abcdef0123456789abcdef
            {"x-api-key":"synthetic-api-key-value","access_token":"synthetic-access-token"}
            Authorization: Bearer synthetic-bearer-value
            magpie_web_3430=0123456789abcdef0123456789abcdef
            sk-12345678901234567890 ghp_123456789012345678901234567890123456
        """.trimIndent()

        val redacted = SensitiveTextRedactor.redact(source)

        listOf(
            "0123456789abcdef0123456789abcdef",
            "synthetic-api-key-value",
            "synthetic-access-token",
            "synthetic-bearer-value",
            "sk-12345678901234567890",
            "ghp_123456789012345678901234567890123456",
        ).forEach { secret -> assertFalse(redacted.contains(secret)) }
        assertTrue(redacted.contains("https://127.0.0.1:3430/?k=***"))
        assertTrue(redacted.contains("Authorization: Bearer ***"))
    }

    @Test
    fun masksCommonPersonalIdentifiersWithoutDroppingDiagnosticContext() {
        val source = "Found alice@example.test, 13800138000, 110101199001011234; exit_code=7"

        val redacted = SensitiveTextRedactor.redact(source)

        assertEquals("Found ***, ***, ***; exit_code=7", redacted)
    }

    @Test
    fun leavesOrdinaryDiagnosticTextUnchanged() {
        val source = "Installed 3 packages; build completed with exit_code=0"

        assertEquals(source, SensitiveTextRedactor.redact(source))
    }
}
