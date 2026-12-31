package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentInputTokenEstimatorTest {
    @Test
    fun cjkTextUsesAConservativeTokenEstimateComparedWithLatinText() {
        val latin = AgentInputTokenEstimator.estimateText("a".repeat(1_000))
        val cjk = AgentInputTokenEstimator.estimateText("界".repeat(1_000))

        assertTrue(latin in 300L..350L)
        assertTrue(cjk >= 1_000L)
        assertTrue(cjk > latin)
    }

    @Test
    fun estimateIncludesToolSchemasAndVisionBudget() {
        val textOnly = AgentInputTokenEstimator.estimate(
            messages = listOf(AgentMessage.userText("检查这个界面")),
            tools = emptyList(),
        )
        val withImageAndTool = AgentInputTokenEstimator.estimate(
            messages = listOf(
                AgentMessage.user(
                    text = "检查这个界面",
                    images = listOf(
                        AgentModelClient.ModelImage(
                            "data:image/jpeg;base64,AA==",
                            "image/jpeg",
                            1,
                        ),
                    ),
                ),
            ),
            tools = listOf(
                AgentToolDefinition.of(
                    name = "open_file",
                    description = "Open a file from the current project.",
                    parameters = org.json.JSONObject().put("type", "object").put(
                        "properties",
                        org.json.JSONObject().put(
                            "path",
                            org.json.JSONObject().put("type", "string"),
                        ),
                    ),
                ),
            ),
        )

        assertTrue(withImageAndTool > textOnly)
    }
}
