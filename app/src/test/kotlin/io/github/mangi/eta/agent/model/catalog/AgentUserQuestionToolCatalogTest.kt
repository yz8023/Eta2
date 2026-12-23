package io.github.mangi.eta.agent.model.catalog

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentUserQuestionToolCatalogTest {
    @Test
    fun schemaRequiresTwoToFourBoundedOptions() {
        val schema = AgentUserQuestionToolCatalog.schema()
            .getJSONObject("function")
            .getJSONObject("parameters")
        val options = schema.getJSONObject("properties").getJSONObject("options")

        assertEquals(2, options.getInt("minItems"))
        assertEquals(4, options.getInt("maxItems"))
        assertTrue(schema.getJSONArray("required").toList().contains("question"))
        assertTrue(schema.getJSONArray("required").toList().contains("options"))
    }

    @Test
    fun previewAndAnswerResultKeepTheScopedChoice() {
        val request = AgentUserQuestionToolCatalog.parse(
            AgentModelClient.ToolCall(
                id = "call-confirm-1",
                name = AgentUserQuestionToolCatalog.NAME,
                argumentsJson = """
                    {
                      "question":"是否备份认证材料？",
                      "options":[
                        {"id":"allow","label":"允许备份"},
                        {"id":"deny","label":"拒绝"}
                      ]
                    }
                """.trimIndent(),
            ),
        )

        val preview = JSONObject(AgentUserQuestionToolCatalog.preview(request))
        assertEquals("call-confirm-1", preview.getString("request_id"))
        assertEquals("是否备份认证材料？", preview.getString("question"))
        assertEquals(2, preview.getJSONArray("options").length())

        val result = JSONObject(AgentUserQuestionToolCatalog.answerResult(request, request.options.first()))
        assertTrue(result.getBoolean("ok"))
        assertEquals("allow", result.getString("choice_id"))
        assertEquals("允许备份", result.getString("choice"))
        val timeout = JSONObject(AgentUserQuestionToolCatalog.timeoutResult())
        assertFalse(timeout.getBoolean("ok"))
        assertEquals("USER_INPUT_TIMEOUT", timeout.getString("code"))
    }

    @Test
    fun invalidOptionCountAndDuplicateIdsAreRejected() {
        val noOptions = """{"question":"选择？","options":[]}"""
        val duplicateIds = JSONObject()
            .put("question", "选择？")
            .put(
                "options",
                JSONArray()
                    .put(JSONObject().put("id", "same").put("label", "允许"))
                    .put(JSONObject().put("id", "same").put("label", "拒绝")),
            )
            .toString()
        assertRejected(noOptions)
        assertRejected(duplicateIds)
    }

    private fun assertRejected(arguments: String) {
        val failure = runCatching {
            AgentUserQuestionToolCatalog.parse(
                AgentModelClient.ToolCall(
                    id = "ask-user-test",
                    name = AgentUserQuestionToolCatalog.NAME,
                    argumentsJson = arguments,
                ),
            )
        }.exceptionOrNull()
        assertTrue("Expected invalid ask_user request to be rejected", failure is IllegalArgumentException)
    }

    private fun JSONArray.toList(): List<String> = (0 until length()).map { getString(it) }
}
