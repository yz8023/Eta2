package io.github.mangi.eta.agent.mcp.rea

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaToolCatalogTest {
    @Test
    fun exactNameRanksFirstAndKeepsInputSchema() {
        val tools = JSONArray()
            .put(tool("inspect_android_package", "Inspect APK", "Analyze Android packages"))
            .put(tool("search_android_classes", "Search classes", "Find classes in an APK"))
            .put(tool("inspect_elf", "Inspect ELF", "Analyze native binaries"))

        val payload = ReaToolCatalog.search(tools, "inspect_android_package", 0, 10)
        val results = payload.getJSONArray("tools")

        assertEquals(3, payload.getInt("totalTools"))
        assertEquals(1, payload.getInt("matchedTools"))
        assertEquals("inspect_android_package", results.getJSONObject(0).getString("name"))
        assertEquals("object", results.getJSONObject(0).getJSONObject("inputSchema").getString("type"))
    }

    @Test
    fun emptyQueryPaginatesInCatalogOrder() {
        val tools = JSONArray()
        repeat(12) { index -> tools.put(tool("tool_$index", "Tool $index", "Description $index")) }

        val first = ReaToolCatalog.search(tools, "", 0, 5)
        assertEquals(5, first.getJSONArray("tools").length())
        assertEquals(5, first.getInt("nextOffset"))

        val second = ReaToolCatalog.search(tools, "", 5, 5)
        assertEquals("tool_5", second.getJSONArray("tools").getJSONObject(0).getString("name"))
        assertEquals(10, second.getInt("nextOffset"))

        val last = ReaToolCatalog.search(tools, "", 10, 5)
        assertEquals(2, last.getJSONArray("tools").length())
        assertFalse(last.has("nextOffset"))
    }

    @Test
    fun descriptionTokensMustAllMatch() {
        val tools = JSONArray()
            .put(tool("inspect_apk", "Inspect APK", "Analyze Android packages and manifest"))
            .put(tool("inspect_elf", "Inspect ELF", "Analyze native binaries"))

        val payload = ReaToolCatalog.search(tools, "android manifest", 0, 10)
        assertEquals(1, payload.getInt("matchedTools"))
        assertEquals("inspect_apk", payload.getJSONArray("tools").getJSONObject(0).getString("name"))
        assertTrue(ReaToolCatalog.isReaTool(ReaToolCatalog.CALL_TOOL))
    }

    private fun tool(name: String, title: String, description: String): JSONObject =
        JSONObject()
            .put("name", name)
            .put("title", title)
            .put("description", description)
            .put("inputSchema", JSONObject().put("type", "object"))
}
