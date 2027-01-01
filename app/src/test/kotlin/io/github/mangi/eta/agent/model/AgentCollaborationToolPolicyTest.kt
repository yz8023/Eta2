package io.github.mangi.eta.agent.model

import io.github.mangi.eta.config.AgentCollaborationMode
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentCollaborationToolPolicyTest {
    @Test
    fun planModeUsesOnlyExplicitReadOnlyToolsAndFailsClosedForUnknownTools() {
        val tools = listOf(
            "read_file",
            "write_file",
            "search_apps",
            "launch_app",
            "observe_screen",
            "web_search",
            "browser_use",
            "mcp_search_tools",
            "mcp_call_tool",
            "rea_search_tools",
            "rea_call_tool",
            "future_unknown_tool",
        ).map { AgentToolDefinition.of(it) }

        val planTools = AgentCollaborationToolPolicy.project(
            mode = AgentCollaborationMode.PLAN.wireValue,
            tools = tools,
        )

        assertEquals(
            setOf("read_file", "search_apps", "web_search", "mcp_search_tools", "rea_search_tools"),
            planTools.map { it.name }.toSet(),
        )
    }

    @Test
    fun defaultGoalAndOptimizationModesKeepTheExistingToolDirectory() {
        val tools = listOf(
            AgentToolDefinition.of("read_file"),
            AgentToolDefinition.of("subagent"),
            AgentToolDefinition.of("write_file"),
        )

        assertEquals(tools, AgentCollaborationToolPolicy.project(AgentCollaborationMode.DEFAULT.wireValue, tools))
        assertEquals(tools, AgentCollaborationToolPolicy.project(AgentCollaborationMode.TEAM.wireValue, tools))
        assertEquals(tools, AgentCollaborationToolPolicy.project(AgentCollaborationMode.GOAL.wireValue, tools))
        assertEquals(tools, AgentCollaborationToolPolicy.project(AgentCollaborationMode.OPTIMIZE.wireValue, tools))
    }

    @Test
    fun taskBoardModeRemovesSubagentButKeepsOrdinaryTools() {
        val tools = listOf(
            AgentToolDefinition.of("read_file"),
            AgentToolDefinition.of("subagent"),
            AgentToolDefinition.of("write_file"),
        )

        assertEquals(
            listOf(tools.first(), tools.last()),
            AgentCollaborationToolPolicy.project(AgentCollaborationMode.TASK_BOARD.wireValue, tools),
        )
    }
}
