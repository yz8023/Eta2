package io.github.mangi.eta.agent.mcp.rea

import android.content.Context
import android.util.Base64
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.mcp.McpStdioException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/** 模型可见的 REA 工具目录：只暴露检索与按名调用两个入口。 */
internal object ReaToolCatalog {
    const val SEARCH_TOOL = "rea_search_tools"
    const val CALL_TOOL = "rea_call_tool"
    const val MAX_SEARCH_PAGE = 10

    /** 需要 Android 工具链（JADX + JDK）的工具，调用前会自动补齐依赖。 */
    val ANDROID_TOOLS = setOf(
        "inspect_android_package",
        "search_android_classes",
        "inspect_android_class",
        "inspect_android_method",
        "trace_android_references",
        "inspect_android_jni_bindings",
        "project_android_application_graph",
    )

    fun isReaTool(name: String): Boolean = name == SEARCH_TOOL || name == CALL_TOOL

    fun requiresAndroidTools(name: String): Boolean = name in ANDROID_TOOLS

    fun searchSchema(): JSONObject = JSONObject()
        .put("type", "function")
        .put(
            "function",
            JSONObject()
                .put("name", SEARCH_TOOL)
                .put(
                    "description",
                    "检索内置 REA（逆向一切）工具目录，返回名称、说明与完整 inputSchema，" +
                        "覆盖二进制、APK、JavaScript、Web 与协议分析。先检索所需工具，再用 rea_call_tool 按返回的参数调用。" +
                        "query 可用英文关键词或准确工具名，留空按目录分页。工具运行在手机 Linux 环境，工作目录 /workspace。",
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
                    "调用 rea_search_tools 返回的准确 REA 工具名称，arguments 必须匹配其 inputSchema。" +
                        "Android 分析工具会自动准备 JADX 与 JDK；仅分析用户指定的目标，静态分析不代表实际运行。",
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

    /** 纯搜索逻辑，便于在不启动 REA 进程的情况下单测排序与分页。 */
    fun search(tools: JSONArray, query: String, offset: Int, limit: Int): JSONObject {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, MAX_SEARCH_PAGE)
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter(String::isNotBlank)
        val ranked = (0 until tools.length()).mapNotNull { index ->
            val tool = tools.optJSONObject(index) ?: return@mapNotNull null
            val name = tool.optString("name")
            if (name.isBlank()) return@mapNotNull null
            val haystack = buildString {
                append(name.lowercase()).append(' ')
                append(tool.optString("title").lowercase()).append(' ')
                append(tool.optString("description").lowercase())
            }
            if (tokens.isNotEmpty() && tokens.any { haystack.contains(it).not() }) return@mapNotNull null
            val score = when {
                tokens.isEmpty() -> 0
                name.lowercase() == tokens.joinToString(" ") -> 4
                tokens.all { name.lowercase().contains(it) } -> 3
                name.lowercase().startsWith(tokens[0]) -> 2
                else -> 1
            }
            Triple(score, index, tool)
        }.sortedWith(compareByDescending<Triple<Int, Int, JSONObject>> { it.first }.thenBy { it.second })

        val page = ranked.drop(safeOffset).take(safeLimit)
        val payload = JSONObject()
            .put("ok", true)
            .put("totalTools", tools.length())
            .put("matchedTools", ranked.size)
            .put("query", query)
            .put("offset", safeOffset)
            .put("limit", safeLimit)
        if (safeOffset + page.size < ranked.size) payload.put("nextOffset", safeOffset + page.size)
        val items = JSONArray()
        page.forEach { (_, _, tool) ->
            items.put(
                JSONObject()
                    .put("name", tool.optString("name"))
                    .put("title", tool.optString("title"))
                    .put("description", tool.optString("description"))
                    .put("inputSchema", tool.optJSONObject("inputSchema") ?: JSONObject()),
            )
        }
        return payload.put("tools", items)
    }
}

/** 把 REA 的 stdio MCP 服务接到模型工具执行链。 */
internal class ReaToolExecutor(
    private val context: Context,
) : AgentModelClient.ToolExecutor, AutoCloseable {

    override fun execute(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        if (!ReaToolCatalog.isReaTool(toolCall.name)) {
            return failure("UNKNOWN_REA_TOOL", "未知的 REA 工具")
        }
        return runBlocking(Dispatchers.IO) {
            runCatching { executeSuspend(toolCall) }
                .getOrElse { throwable -> mapFailure(throwable) }
        }
    }

    private suspend fun executeSuspend(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        val arguments = runCatching { JSONObject(toolCall.argumentsJson.ifBlank { "{}" }) }
            .getOrElse { return failure("INVALID_ARGUMENT", "REA 工具参数不是 JSON object") }
        return when (toolCall.name) {
            ReaToolCatalog.SEARCH_TOOL -> search(arguments)
            ReaToolCatalog.CALL_TOOL -> call(arguments)
            else -> failure("UNKNOWN_REA_TOOL", "未知的 REA 工具")
        }
    }

    private suspend fun search(arguments: JSONObject): AgentModelClient.ToolResult {
        val query = arguments.optString("query")
        val offset = arguments.optInt("offset", 0).coerceAtLeast(0)
        val limit = arguments.optInt("limit", ReaToolCatalog.MAX_SEARCH_PAGE)
            .coerceIn(1, ReaToolCatalog.MAX_SEARCH_PAGE)
        val tools = ReaRuntimeManager.tools(context)
        return AgentModelClient.ToolResult(
            content = ReaToolCatalog.search(tools, query, offset, limit).toString(),
        )
    }

    private suspend fun call(arguments: JSONObject): AgentModelClient.ToolResult {
        val name = arguments.optString("name").trim()
        if (name.isEmpty()) return failure("INVALID_ARGUMENT", "rea_call_tool 缺少 name")
        val toolArguments = arguments.optJSONObject("arguments")
            ?: return failure("INVALID_ARGUMENT", "rea_call_tool 缺少 arguments object")
        val result = ReaRuntimeManager.callTool(
            context = context,
            name = name,
            arguments = toolArguments,
            androidTools = ReaToolCatalog.requiresAndroidTools(name),
        )
        return adaptResult(name, result)
    }

    private fun adaptResult(name: String, result: JSONObject): AgentModelClient.ToolResult {
        val isError = result.optBoolean("isError", false)
        val content = result.optJSONArray("content") ?: JSONArray()
        val textItems = JSONArray()
        val images = mutableListOf<AgentModelClient.ModelImage>()
        var truncated = false
        var omitted = 0
        var textBytes = 0
        for (index in 0 until content.length()) {
            val item = content.optJSONObject(index) ?: continue
            when (item.optString("type")) {
                "text" -> appendText(textItems, item.optString("text")) { textBytes += it }
                    .let { if (!it) truncated = true }
                "resource" -> appendText(
                    textItems,
                    item.optJSONObject("resource")?.optString("text").orEmpty(),
                ) { textBytes += it }.let { if (!it && item.optJSONObject("resource")?.has("blob") == true) omitted++ }
                "resource_link" -> {
                    val uri = item.optString("uri")
                    if (uri.isNotBlank()) {
                        appendText(textItems, uri) { textBytes += it }.let { if (!it) truncated = true }
                    } else {
                        omitted++
                    }
                }
                "image" -> {
                    val mimeType = item.optString("mimeType")
                    val data = item.optString("data")
                    if (mimeType.startsWith("image/") && data.isNotBlank()) {
                        val bytes = runCatching { Base64.decode(data, Base64.DEFAULT).size }.getOrNull()
                        if (bytes != null && bytes in 1..MAX_IMAGE_BYTES) {
                            images += AgentModelClient.ModelImage(
                                reference = "data:$mimeType;base64,$data",
                                mimeType = mimeType,
                                bytes = bytes,
                                source = "rea",
                            )
                        } else {
                            omitted++
                        }
                    } else {
                        omitted++
                    }
                }
                else -> omitted++
            }
        }
        val payload = JSONObject()
            .put("ok", !isError)
            .put("server", "rea")
            .put("tool", name)
            .put("content", textItems)
        result.opt("structuredContent")?.takeUnless { it == JSONObject.NULL }?.let { structured ->
            val encoded = structured.toString()
            if (encoded.toByteArray().size <= MAX_TEXT_BYTES) {
                payload.put("structured_content", structured)
            } else {
                truncated = true
            }
        }
        if (truncated) payload.put("truncated", true)
        if (omitted > 0) payload.put("omitted_items", omitted)
        if (isError) payload.put("code", "REA_TOOL_ERROR")
        return AgentModelClient.ToolResult(content = payload.toString(), images = images)
    }

    private fun appendText(
        destination: JSONArray,
        text: String,
        onBytes: (Int) -> Unit,
    ): Boolean {
        if (text.isEmpty()) return true
        val bytes = text.toByteArray()
        if (bytes.size > MAX_TEXT_BYTES) {
            destination.put(String(bytes, 0, MAX_TEXT_BYTES, Charsets.UTF_8))
            onBytes(MAX_TEXT_BYTES)
            return false
        }
        destination.put(text)
        onBytes(bytes.size)
        return true
    }

    private fun mapFailure(throwable: Throwable): AgentModelClient.ToolResult {
        val (code, message) = when (throwable) {
            is ReaNotReadyException -> throwable.code to throwable.message
            is McpStdioException -> throwable.code to throwable.message
            else -> "REA_CALL_FAILED" to (throwable.message ?: "REA 调用失败")
        }
        return failure(code, message)
    }

    private fun failure(code: String, message: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(
            content = JSONObject()
                .put("ok", false)
                .put("code", code)
                .put("message", message)
                .toString(),
        )

    override fun close() {
        // REA 进程由 ReaRuntimeManager 跨运行复用，空闲 10 分钟后自动回收。
    }

    private companion object {
        const val MAX_TEXT_BYTES = 64 * 1024
        const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    }
}
