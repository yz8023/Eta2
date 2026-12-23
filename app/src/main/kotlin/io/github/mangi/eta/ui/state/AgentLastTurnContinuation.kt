package io.github.mangi.eta.ui.state

import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.SystemNoticeCode
import io.github.mangi.eta.ui.model.SystemNoticeMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import io.github.mangi.eta.ui.model.UserMessageUi

/** Chooses a continuation prompt without replaying a failed task from its original first step. */
internal object AgentLastTurnContinuation {
    private const val RESUME_INTERRUPTED_PROMPT =
        "请根据当前会话里已经记录的工具结果和最近一次失败，从中断位置继续；先只读检查阻塞原因，不要重做已完成步骤或重复有副作用的操作。"

    fun prompt(messages: List<AgentChatMessageUi>): String? {
        val lastUserIndex = messages.indexOfLast { it is UserMessageUi }
        val lastUser = messages.getOrNull(lastUserIndex) as? UserMessageUi ?: return null
        val tail = messages.drop(lastUserIndex + 1)
        val lastIssueIndex = tail.indexOfLast { message ->
            (message is SystemNoticeMessageUi &&
                message.code in setOf(
                    SystemNoticeCode.RuntimeFailed,
                    SystemNoticeCode.Interrupted,
                    SystemNoticeCode.Stopped,
                )) ||
                (message is ToolActivityMessageUi && message.status in setOf(
                    ToolActivityStatusUi.Failed,
                    ToolActivityStatusUi.Unknown,
                ))
        }
        val lastCompletedAssistantIndex = tail.indexOfLast { message ->
            message is AgentMessageUi && !message.isStreaming && message.content.isNotBlank()
        }
        val interrupted = lastIssueIndex >= 0 && lastIssueIndex > lastCompletedAssistantIndex
        return (if (interrupted) RESUME_INTERRUPTED_PROMPT else lastUser.content.trim())
            .takeIf(String::isNotBlank)
    }
}
