package io.github.mangi.eta.ui.state

import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.SystemNoticeCode
import io.github.mangi.eta.ui.model.SystemNoticeMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import io.github.mangi.eta.ui.model.UserMessageUi
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentLastTurnContinuationTest {
    @Test
    fun completedTurnStartsANewRoundFromTheLastUserMessage() {
        assertEquals(
            "原任务",
            AgentLastTurnContinuation.prompt(
                listOf(
                    UserMessageUi("user-1", "原任务"),
                    AgentMessageUi("assistant-1", "已完成"),
                ),
            ),
        )
    }

    @Test
    fun failedTurnContinuesFromSavedContextInsteadOfResendingTheOriginalPrompt() {
        val prompt = AgentLastTurnContinuation.prompt(
            listOf(
                UserMessageUi("user-1", "继续微信备份"),
                ToolActivityMessageUi(
                    id = "run-1-tool-1-read",
                    toolName = "read_file",
                    status = ToolActivityStatusUi.Success,
                    argumentsSummary = "已读取",
                ),
                SystemNoticeMessageUi(
                    id = "run-1-failed",
                    code = SystemNoticeCode.RuntimeFailed,
                    detail = "上游断流",
                ),
            ),
        )

        assertEquals(
            "请根据当前会话里已经记录的工具结果和最近一次失败，从中断位置继续；先只读检查阻塞原因，不要重做已完成步骤或重复有副作用的操作。",
            prompt,
        )
    }

    @Test
    fun handledToolFailureWithAFinalAssistantAnswerStartsANewRound() {
        assertEquals(
            "原任务",
            AgentLastTurnContinuation.prompt(
                listOf(
                    UserMessageUi("user-1", "原任务"),
                    ToolActivityMessageUi(
                        id = "run-1-tool-1-read",
                        toolName = "read_file",
                        status = ToolActivityStatusUi.Failed,
                        argumentsSummary = "读取某个可选文件",
                    ),
                    AgentMessageUi("assistant-1", "已说明文件不存在并完成剩余工作"),
                ),
            ),
        )
    }

    @Test
    fun blankOrMissingUserMessagesCannotBeContinued() {
        assertEquals(null, AgentLastTurnContinuation.prompt(emptyList()))
        assertEquals(null, AgentLastTurnContinuation.prompt(listOf(UserMessageUi("u", "  "))))
    }
}
