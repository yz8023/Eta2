package io.github.mangi.eta.agent.mcp

import org.json.JSONArray
import org.json.JSONObject

/**
 * MCP 元工具目录。工具数量多时不再把全部 Schema 塞进模型上下文，而是只暴露
 * 「检索」与「按名调用」两个入口，模型先检索再调用，按需取 Schema。
 */
internal object McpToolCatalog {
    const val SEARCH_TOOL = "mcp_search_tools"
    const val CALL_TOOL = "mcp_call_tool"

    /** 单页最多返回的工具数，与 Schema 声明保持一致。 */
    const val MAX_SEARCH_PAGE = 10

    fun searchSchema(): JSONObject = JSONObject()
        .put("type", "function")
        .put(
            "function",
            JSONObject()
                .put("name", SEARCH_TOOL)
                .put(
                    "description",
                    "检索本次运行可用的 MCP 工具目录，返回工具名、说明和完整 inputSchema。" +
                        "MCP 工具较多时不会全部直接暴露：请先用英文关键词检索，再用 mcp_call_tool 按返回的准确名称调用。" +
                        "query 留空时按目录顺序分页。",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put("query", JSONObject().put("type", "string"))
                                .put("offset", JSONObject().put("type", "integer").put("minimum", 0))
                                .put(
                                    "limit",
                                    JSONObject().put("type", "integer").put("minimum", 1).put("maximum", MAX_SEARCH_PAGE),
                                ),
                        )
                        .put("additionalProperties", false),
                ),
        )

    fun callSchema(): JSONObject = JSONObject()
        .put("type", "function")
        .put(
            "function",
            JSONObject()
                .put("name", CALL_TOOL)
                .put(
                    "description",
                    "按 mcp_search_tools 返回的准确工具名调用 MCP 工具，arguments 必须匹配该工具的 inputSchema。" +
                        "工具名必须是目录中的完整名称；名称不明确时会返回候选列表。",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put("name", JSONObject().put("type", "string").put("minLength", 1))
                                .put("arguments", JSONObject().put("type", "object")),
                        )
                        .put("required", JSONArray().put("name").put("arguments"))
                        .put("additionalProperties", false),
                ),
        )

    fun appendTo(tools: JSONArray) {
        tools.put(searchSchema())
        tools.put(callSchema())
    }
}

/** MCP 工具暴露方式：直接暴露、仅搜索、按数量自动。 */
internal object McpToolExposure {
    const val DIRECT = "direct"
    const val SEARCH = "search"
    const val AUTO = "auto"

    /** 自动模式下超过该数量改用搜索，避免 Schema 挤占上下文。 */
    const val AUTO_SEARCH_THRESHOLD = 16

    fun useSearch(preference: String, toolCount: Int): Boolean = when (preference) {
        DIRECT -> false
        SEARCH -> toolCount > 0
        else -> toolCount > AUTO_SEARCH_THRESHOLD
    }
}
