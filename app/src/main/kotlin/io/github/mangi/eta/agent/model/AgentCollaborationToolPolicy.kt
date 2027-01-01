package io.github.mangi.eta.agent.model

import io.github.mangi.eta.config.AgentCollaborationMode
import io.github.mangi.eta.agent.subagent.AgentSubagentToolCatalog

/**
 * Plan mode is a runtime read-only boundary. Unknown, remote, GUI, terminal and
 * mutating tools are absent even if another catalog or MCP server offers them.
 */
internal object AgentCollaborationToolPolicy {
    private val PLAN_READ_ONLY_TOOLS = setOf(
        "get_current_context",
        "search_apps",
        "device_info",
        "personal_search",
        "personal_activity",
        "read_personal_item",
        "summarize_bills",
        "web_search",
        "fetch_url",
        "read_file",
        "stat_file",
        "list_directory",
        "glob_files",
        "grep_files",
        "read_image",
        "skills_list",
        "skills_read",
        "skills_read_resource",
        "skills_list_curated",
        "skills_inspect_github",
        "memory_get",
        "character_memory_get",
        "conversation_history",
        "mcp_search_tools",
        "rea_search_tools",
    )

    fun project(
        mode: String,
        tools: List<AgentToolDefinition>,
    ): List<AgentToolDefinition> = when (AgentCollaborationMode.fromWireValue(mode)) {
        AgentCollaborationMode.PLAN -> tools.filter { it.name in PLAN_READ_ONLY_TOOLS }
        // Task Board is a single-Agent, lower-overhead workflow. Enforce that at
        // the tool directory so an available Subagent cannot silently turn it
        // into a second collaboration strategy.
        AgentCollaborationMode.TASK_BOARD -> tools.filterNot {
            it.name in AgentSubagentToolCatalog.names
        }
        AgentCollaborationMode.DEFAULT,
        AgentCollaborationMode.TEAM,
        AgentCollaborationMode.GOAL,
        AgentCollaborationMode.OPTIMIZE -> tools
    }

    internal fun planReadOnlyToolNames(): Set<String> = PLAN_READ_ONLY_TOOLS
}
