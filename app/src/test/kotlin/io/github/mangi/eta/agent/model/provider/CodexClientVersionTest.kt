package io.github.mangi.eta.agent.model.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexClientVersionTest {
    @Test
    fun comparesSemanticVersions() {
        assertTrue(CodexClientVersion.compare("0.170.0", "0.150.0") > 0)
        assertTrue(CodexClientVersion.compare("0.9.0", "0.10.0") < 0)
        assertEquals(0, CodexClientVersion.compare("0.177.4", "0.177.4"))
    }

    @Test
    fun userAgentMatchesTheShapeExpectedByStrictRelays() {
        assertEquals(
            "codex_cli_rs/0.179.0 (Ubuntu 24.04; x86_64) codex-cli",
            CodexClientVersion.userAgent("0.179.0"),
        )
    }
}
