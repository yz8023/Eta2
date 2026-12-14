package io.github.mangi.eta.agent.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootCommandEnvelopeTest {
    private val marker = "ETA_ROOT_GRANTED_fixture\n"

    @Test
    fun inspectRemovesMarkerFromStderr() {
        val output = RootCommandEnvelope("id -u", token = "fixture")
            .inspect(stdout = "0\n", stderr = "${marker}warning\n")

        assertTrue(output.granted)
        assertEquals("0\n", output.stdout)
        assertEquals("warning\n", output.stderr)
    }

    @Test
    fun inspectRemovesMarkerFromStdoutWhenSuMergesStreams() {
        val output = RootCommandEnvelope("id -u", token = "fixture")
            .inspect(stdout = "${marker}0\n", stderr = "")

        assertTrue(output.granted)
        assertEquals("0\n", output.stdout)
        assertEquals("", output.stderr)
    }

    @Test
    fun missingMarkerMeansRootWasNotConfirmed() {
        val output = RootCommandEnvelope("id -u", token = "fixture")
            .inspect(stdout = "0\n", stderr = "permission denied\n")

        assertFalse(output.granted)
        assertTrue(output.denied(completed = true))
        assertEquals("0\n", output.stdout)
        assertEquals("permission denied\n", output.stderr)
    }
}
