package io.github.mangi.eta.agent.mcp.rea

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaNodeRequirementTest {
    @Test
    fun acceptsVersionsInsideReaEngineRanges() {
        listOf("22.23.4", "22.24.0", "24.22.1", "24.23.0", "26.12.1", "27.0.0").forEach {
            assertTrue(it, ReaNodeRequirement.supports(it))
        }
    }

    @Test
    fun rejectsVersionsOutsideReaEngineRanges() {
        listOf("18.20.0", "22.23.3", "23.0.0", "24.22.0", "25.0.0", "26.12.0", "", "abc").forEach {
            assertFalse(it, ReaNodeRequirement.supports(it))
        }
    }
}
