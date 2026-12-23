package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentTerminalToolCatalogTest {
    @Test
    fun terminalExecExposesAnExplicitInitMountNamespaceOption() {
        val tools = JSONArray().also(AgentTerminalToolCatalog::appendTo)
        val terminal = (0 until tools.length())
            .map { tools.getJSONObject(it).getJSONObject("function") }
            .single { it.getString("name") == "terminal" }
        val parameters = terminal.getJSONObject("parameters")
        val namespace = parameters.getJSONObject("properties").getJSONObject("mount_namespace")

        assertEquals(
            listOf("app", "init"),
            namespace.getJSONArray("enum").let { values ->
                (0 until values.length()).map { values.getString(it) }
            },
        )
        val job = (0 until tools.length())
            .map { tools.getJSONObject(it).getJSONObject("function") }
            .single { it.getString("name") == "terminal_job" }
        assertEquals(
            false,
            job.getJSONObject("parameters").getJSONObject("properties").has("mount_namespace"),
        )
    }
}
