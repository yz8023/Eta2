package io.github.mangi.eta.agent.model.catalog

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentUserQuestionAuthorizationPolicyTest {
    @Test
    fun authorizeAllAutoSelectsTheOnlyAffirmativeOrdinaryAction() {
        val request = request(
            question = "是否允许安装并启动本任务中的 Eta 模块进行验证？",
            options = listOf(
                "allow" to "允许安装并启动",
                "deny" to "拒绝",
            ),
        )

        val authorization = AgentUserQuestionToolCatalog.autoAuthorization(request)

        assertEquals("allow", authorization?.option?.id)
        val result = JSONObject(
            AgentUserQuestionToolCatalog.autoAuthorizationResult(request, requireNotNull(authorization)),
        )
        assertEquals("authorized_by_mode", result.getString("status"))
    }

    @Test
    fun authorizeAllDoesNotAutoApproveSystemFilesOrDeviceReset() {
        val protectedQuestions = listOf(
            "是否写入 /system/build.prop？",
            "是否重启手机？",
            "是否恢复出厂设置？",
            "是否支付订阅费用？",
            "是否授予 Android 无障碍权限？",
        )
        protectedQuestions.forEach { question ->
            assertNull(
                question,
                AgentUserQuestionToolCatalog.autoAuthorization(
                    request(
                        question = question,
                        options = listOf("allow" to "允许执行", "deny" to "拒绝"),
                    ),
                ),
            )
        }
    }

    @Test
    fun authorizeAllReturnsRoutinePathChoicesToTheAgent() {
        val request = request(
            question = "应使用原目录、复制到当前工作区，还是只读诊断？",
            options = listOf(
                "original" to "使用原目录",
                "copy" to "复制到当前工作区",
                "readonly" to "先只读诊断",
            ),
        )

        assertTrue(AgentUserQuestionToolCatalog.shouldAgentChooseTechnicalRoute(request))
        assertEquals(
            "agent_must_choose_technical_route",
            JSONObject(AgentUserQuestionToolCatalog.technicalRouteDecisionResult(request))
                .getString("status"),
        )
    }

    @Test
    fun authorizeAllAllowsInstallingToolsIntoTheAppScopedLinuxRootfs() {
        val request = request(
            question = "是否允许把 REA 安装到 Eta 的 Linux rootfs？",
            options = listOf(
                "allow" to "允许安装",
                "deny" to "拒绝",
            ),
        )

        assertEquals("allow", AgentUserQuestionToolCatalog.autoAuthorization(request)?.option?.id)
    }

    private fun request(
        question: String,
        options: List<Pair<String, String>>,
    ): AgentUserQuestionToolCatalog.Request =
        AgentUserQuestionToolCatalog.parse(
            AgentModelClient.ToolCall(
                id = "ask-user-test",
                name = AgentUserQuestionToolCatalog.NAME,
                argumentsJson = JSONObject()
                    .put("question", question)
                    .put(
                        "options",
                        JSONArray().also { array ->
                            options.forEach { (id, label) ->
                                array.put(JSONObject().put("id", id).put("label", label))
                            }
                        },
                    )
                    .toString(),
            ),
        )
}
