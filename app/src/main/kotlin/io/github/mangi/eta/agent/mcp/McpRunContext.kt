package io.github.mangi.eta.agent.mcp

import android.util.Base64
import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.McpProtocolMode
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.model.McpToolDefinition
import io.github.mangi.eta.data.repository.McpServerRepository
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

internal class McpRunTool(
    val modelName: String,
    val server: McpServerSetting,
    val definition: McpToolDefinition,
    val bearerToken: String?,
)

/**
 * 一次 run 使用冻结的 MCP 工具目录，设置变更从下一次 run 生效。
 *
 * 启用工具数在 [DIRECT_TOOL_LIMIT] 以内时直接展开到模型工具数组；
 * 超出时自动切入 [McpCatalogTools] 目录模式，兼顾 Provider 工具上限与全量可达性。
 */
internal class McpRunSnapshot(
    val tools: List<McpRunTool>,
    val truncated: Boolean = false,
) {
    private val byModelName = tools.associateBy(McpRunTool::modelName)

    val usesCatalogMode: Boolean get() = tools.size > DIRECT_TOOL_LIMIT

    fun resolve(modelName: String): McpRunTool? = byModelName[modelName]

    val hasTools: Boolean
        get() = tools.isNotEmpty()

    /** 按模型可见名或服务器原始工具名解析；同名工具存在于多个服务器时返回 null。 */
    fun resolveAny(name: String): McpRunTool? {
        byModelName[name]?.let { return it }
        val matches = tools.filter { it.definition.name == name }
        return if (matches.size == 1) matches[0] else null
    }

    /** 按原始工具名查找全部候选，用于提示用户改用完整名称。 */
    fun candidates(rawToolName: String): List<McpRunTool> =
        tools.filter { it.definition.name == rawToolName }

    fun serverSummaries(): List<Pair<String, Int>> {
        val counts = LinkedHashMap<String, Int>()
        tools.forEach { tool ->
            counts[tool.server.name] = (counts[tool.server.name] ?: 0) + 1
        }
        return counts.entries.map { it.key to it.value }
    }

    fun appendModelTools(destination: JSONArray) {
        if (usesCatalogMode) {
            McpCatalogTools.appendSchemas(this, destination)
            return
        }
        tools.forEach { tool ->
            val description = buildString {
                append("MCP 服务器「").append(tool.server.name).append("」提供的工具")
                tool.definition.description.trim().takeIf { it.isNotBlank() }?.let {
                    append("。 ").append(it)
                }
            }
            destination.put(
                AgentToolSchema.function(
                    name = tool.modelName,
                    description = description,
                    parameters = parseSchemaObject(tool.definition.inputSchemaJson),
                ),
            )
        }
    }

    /** 搜索模式下只暴露「检索 + 按名调用」两个元工具。 */
    fun appendMetaTools(destination: JSONArray) {
        if (tools.isEmpty()) return
        McpCatalogTools.appendSchemas(this, destination)
    }

    /** 按关键词检索工具目录；空 query 按目录顺序分页。 */
    fun search(query: String, offset: Int, limit: Int): JSONObject {
        val normalizedOffset = offset.coerceAtLeast(0)
        val normalizedLimit = limit.coerceIn(1, McpToolCatalog.MAX_SEARCH_PAGE)
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter(String::isNotBlank)
        val ranked = tools.mapIndexedNotNull { index, tool ->
            val score = matchScore(tool, tokens) ?: return@mapIndexedNotNull null
            Triple(score, index, tool)
        }.sortedWith(
            compareByDescending<Triple<Int, Int, McpRunTool>> { it.first }.thenBy { it.second },
        )
        val page = ranked.drop(normalizedOffset).take(normalizedLimit)
        val payload = JSONObject()
            .put("ok", true)
            .put("totalTools", tools.size)
            .put("matchedTools", ranked.size)
            .put("query", query)
            .put("offset", normalizedOffset)
            .put("limit", normalizedLimit)
        if (normalizedOffset + page.size < ranked.size) {
            payload.put("nextOffset", normalizedOffset + page.size)
        }
        val items = JSONArray()
        page.forEach { (_, _, tool) ->
            items.put(
                JSONObject()
                    .put("name", tool.modelName)
                    .put("server", tool.server.name)
                    .put("serverToolName", tool.definition.name)
                    .put("title", tool.definition.title)
                    .put("description", tool.definition.description)
                    .put("inputSchema", JSONObject(tool.definition.inputSchemaJson)),
            )
        }
        return payload.put("tools", items)
    }

    /** 全部 token 都命中才算匹配；返回值越大越靠前，null 表示不匹配。 */
    private fun matchScore(tool: McpRunTool, tokens: List<String>): Int? {
        val rawName = tool.definition.name.lowercase()
        val haystack = buildString {
            append(tool.modelName.lowercase()).append(' ')
            append(rawName).append(' ')
            append(tool.definition.title.lowercase()).append(' ')
            append(tool.definition.description.lowercase()).append(' ')
            append(tool.server.name.lowercase())
        }
        if (tokens.isNotEmpty() && tokens.any { haystack.contains(it).not() }) return null
        if (tokens.isEmpty()) return 0
        val joined = tokens.joinToString(" ")
        return when {
            rawName == joined -> 4
            rawName.startsWith(joined) -> 3
            tokens.all { rawName.contains(it) } -> 2
            else -> 1
        }
    }

    companion object {
        val EMPTY = McpRunSnapshot(emptyList())

        const val DIRECT_TOOL_LIMIT = 64
        const val MAX_SNAPSHOT_TOOLS = 4_096

        suspend fun load(): McpRunSnapshot {
            val loaded = mutableListOf<Pair<McpServerSetting, String?>>()
            val now = System.currentTimeMillis()
            McpServerRepository.enabledServers().forEach { configured ->
                val bearerToken = runCatching {
                    McpOAuthManager.resolveAccessToken(configured)
                }.getOrElse { failure ->
                    if (failure is McpOAuthException) {
                        AndroidAgentLogger.warn(
                            "MCP OAuth token unavailable for run: serverId=${configured.id} code=${failure.code}",
                        )
                    }
                    null
                }
                val needsRefresh = configured.lastProtocolVersion == null ||
                    configured.lastProtocolVersion == McpProtocolMode.LATEST &&
                    (configured.toolsExpireAt == null || configured.toolsExpireAt <= now)
                val canAttemptRefresh = configured.authorizationType != McpAuthorizationType.OAUTH ||
                    !bearerToken.isNullOrBlank()
                val server = if (needsRefresh && canAttemptRefresh) {
                    runCatching {
                        McpServerManager.discover(
                            server = configured,
                            bearerToken = bearerToken,
                            onUnauthorizedRefresh = { rejected ->
                                McpOAuthManager.refreshOnUnauthorized(configured, rejected)
                            },
                        ).also {
                            McpServerRepository.update(it)
                        }
                    }.getOrNull()
                        ?: if (configured.tools.isNotEmpty()) configured else return@forEach
                } else {
                    configured
                }
                loaded += server to bearerToken
            }
            val snapshot = fromServers(loaded)
            if (snapshot.usesCatalogMode) {
                AndroidAgentLogger.info(
                    "MCP run tools catalog mode: enabled=${snapshot.tools.size} " +
                        "servers=${snapshot.serverSummaries().size} direct_limit=$DIRECT_TOOL_LIMIT",
                )
            }
            if (snapshot.truncated) {
                AndroidAgentLogger.warn(
                    "MCP run tools snapshot truncated at safety limit=$MAX_SNAPSHOT_TOOLS",
                )
            }
            return snapshot
        }

        internal fun fromServers(entries: List<Pair<McpServerSetting, String?>>): McpRunSnapshot {
            val projected = mutableListOf<McpRunTool>()
            var truncated = false
            entries.forEach { (server, bearerToken) ->
                server.activeTools.forEach { tool ->
                    if (projected.size >= MAX_SNAPSHOT_TOOLS) {
                        truncated = true
                        return@forEach
                    }
                    projected += McpRunTool(
                        modelName = modelToolName(server.id, tool.name),
                        server = server,
                        definition = tool,
                        bearerToken = bearerToken,
                    )
                }
            }
            return McpRunSnapshot(projected, truncated = truncated)
        }

        internal fun parseSchemaObject(rawSchema: String): JSONObject =
            runCatching { JSONObject(rawSchema) }.getOrElse { JSONObject().put("type", "object") }

        private fun modelToolName(serverId: String, toolName: String): String {
            val serverPart = serverId.filter(Char::isLetterOrDigit).take(8).ifBlank { "server" }
            val normalized = toolName
                .replace(Regex("[^A-Za-z0-9_-]"), "_")
                .trim('_')
                .take(30)
                .ifBlank { "tool" }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$serverId\u0000$toolName".toByteArray())
                .take(4)
                .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
            return "mcp_${serverPart}_${normalized}_$digest"
        }
    }
}

internal class McpToolExecutor(
    private val snapshot: McpRunSnapshot,
    private val exposeCatalogMetaTools: Boolean = false,
) : AgentModelClient.ToolExecutor, AutoCloseable {
    private val lifecycleLock = Any()
    private val clients = mutableMapOf<String, McpHttpClient>()
    private var closed = false

    override fun execute(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        if (snapshot.usesCatalogMode || exposeCatalogMetaTools) {
            when (toolCall.name) {
                McpCatalogTools.SEARCH_TOOL -> return executeCatalogSearch(toolCall.argumentsJson)
                McpCatalogTools.CALL_TOOL -> return executeCatalogCall(toolCall.argumentsJson)
            }
        }
        val tool = snapshot.resolve(toolCall.name) ?: return failure(
            code = "UNKNOWN_MCP_TOOL",
            message = "MCP 工具未在本次运行中启用",
        )
        val arguments = runCatching { JSONObject(toolCall.argumentsJson.ifBlank { "{}" }) }
            .getOrElse { return failure("INVALID_ARGUMENT", "MCP 工具参数不是 JSON object") }
        return invokeTool(tool, arguments)
    }

    fun contains(toolName: String): Boolean =
        snapshot.resolve(toolName) != null ||
            ((snapshot.usesCatalogMode || exposeCatalogMetaTools) && McpCatalogTools.isMetaTool(toolName))

    override fun close() {
        val closing = synchronized(lifecycleLock) {
            if (closed) return
            closed = true
            clients.values.toList().also { clients.clear() }
        }
        closing.forEach { runCatching { it.close() } }
    }

    private fun executeCatalogSearch(argumentsJson: String): AgentModelClient.ToolResult {
        if (synchronized(lifecycleLock) { closed }) {
            return failure("MCP_EXECUTOR_CLOSED", "MCP 工具执行器已关闭")
        }
        val args = runCatching { JSONObject(argumentsJson.ifBlank { "{}" }) }
            .getOrElse { return failure("INVALID_ARGUMENT", "搜索参数不是 JSON object") }
        return AgentModelClient.ToolResult(content = McpCatalogTools.search(snapshot, args).toString())
    }

    private fun executeCatalogCall(argumentsJson: String): AgentModelClient.ToolResult {
        val args = runCatching { JSONObject(argumentsJson.ifBlank { "{}" }) }
            .getOrElse { return failure("INVALID_ARGUMENT", "调用参数不是 JSON object") }
        val targetName = args.optString("tool").trim()
        if (targetName.isEmpty()) {
            return failure("INVALID_ARGUMENT", "缺少必填参数 tool，请先通过 ${McpCatalogTools.SEARCH_TOOL} 查询")
        }
        val serverFilter = args.optString("server").trim().takeIf(String::isNotEmpty)
        val toolArguments = when (val raw = args.opt("arguments")) {
            null, JSONObject.NULL -> JSONObject()
            is JSONObject -> raw
            else -> return failure("INVALID_ARGUMENT", "参数 arguments 必须是 JSON object")
        }
        return when (val resolution = McpCatalogTools.resolveTarget(snapshot, targetName, serverFilter)) {
            is McpCatalogTools.Resolution.Matched -> invokeTool(resolution.tool, toolArguments)
            is McpCatalogTools.Resolution.Ambiguous -> AgentModelClient.ToolResult(
                content = McpCatalogTools.ambiguousPayload(resolution.candidates).toString(),
            )
            McpCatalogTools.Resolution.NotFound -> failure(
                code = "UNKNOWN_MCP_TOOL",
                message = "未找到已启用的 MCP 工具，请先调用 ${McpCatalogTools.SEARCH_TOOL} 确认名称",
            )
        }
    }

    private fun invokeTool(tool: McpRunTool, arguments: JSONObject): AgentModelClient.ToolResult {
        if (tool.server.authorizationType == McpAuthorizationType.OAUTH && tool.bearerToken.isNullOrBlank()) {
            return failure(
                code = "MCP_OAUTH_REAUTH_REQUIRED",
                message = "MCP 服务器「${tool.server.name}」的 OAuth 授权已失效或未完成，请前往「设置 → MCP 服务器」重新授权",
            )
        }
        return runCatching {
            val client = synchronized(lifecycleLock) {
                if (closed) return failure("MCP_EXECUTOR_CLOSED", "MCP 工具执行器已关闭")
                clients[tool.server.id] ?: McpHttpClient(
                    server = tool.server,
                    bearerToken = tool.bearerToken,
                    onUnauthorizedRefresh = if (tool.server.authorizationType == McpAuthorizationType.OAUTH) {
                        { rejected -> McpOAuthManager.refreshOnUnauthorized(tool.server, rejected) }
                    } else {
                        null
                    },
                ).also { clients[tool.server.id] = it }
            }
            adaptResult(tool, client.callTool(tool.definition, arguments))
        }.getOrElse { failure ->
            when {
                failure is McpOAuthException && failure.requiresReauthorization -> failure(
                    code = "MCP_OAUTH_REAUTH_REQUIRED",
                    message = "MCP 服务器「${tool.server.name}」的 OAuth 授权已过期，请前往「设置 → MCP 服务器」重新授权",
                )
                failure is McpHttpStatusException && isOAuthAuthFailure(tool.server, failure) -> failure(
                    code = "MCP_OAUTH_REAUTH_REQUIRED",
                    message = "MCP 服务器「${tool.server.name}」需要重新完成 OAuth 授权，请前往「设置 → MCP 服务器」重新授权",
                )
                else -> failure("MCP_CALL_FAILED", "MCP 工具调用失败")
            }
        }
    }

    private fun isOAuthAuthFailure(server: McpServerSetting, failure: McpHttpStatusException): Boolean {
        if (server.authorizationType != McpAuthorizationType.OAUTH) return false
        if (failure.code == 401) return true
        if (failure.code == 403) {
            val challenge = failure.wwwAuthenticate?.let { McpOAuthClient.parseBearerChallenge(it.lines()) }
            return challenge?.error == "insufficient_scope"
        }
        return false
    }

    private fun adaptResult(tool: McpRunTool, result: JSONObject): AgentModelClient.ToolResult {
        val resultType = result.optString("resultType")
        if (resultType == "input_required") {
            return failure(
                code = "MCP_INPUT_REQUIRED_UNSUPPORTED",
                message = "当前版本暂不支持 MCP 工具在执行中请求补充输入",
            )
        }
        if (tool.server.lastProtocolVersion == McpProtocolMode.LATEST && resultType != "complete") {
            return failure(
                code = "MCP_RESULT_TYPE_UNSUPPORTED",
                message = "MCP 工具返回了不支持的结果类型",
            )
        }
        val content = result.optJSONArray("content") ?: JSONArray()
        val textItems = JSONArray()
        val images = mutableListOf<AgentModelClient.ModelImage>()
        var textBytes = 0
        var imageBytes = 0
        var truncated = false
        var omittedItems = 0
        for (index in 0 until content.length()) {
            val item = content.optJSONObject(index) ?: continue
            when (item.optString("type")) {
                "text" -> {
                    val text = item.optString("text")
                    val remaining = MAX_TEXT_BYTES - textBytes
                    if (remaining > 0) {
                        val bounded = text.takeUtf8Bytes(remaining)
                        textItems.put(bounded)
                        textBytes += bounded.toByteArray().size
                        if (bounded.length < text.length) truncated = true
                    } else if (text.isNotEmpty()) {
                        truncated = true
                    }
                }
                "image" -> {
                    val mimeType = item.optString("mimeType")
                    val data = item.optString("data")
                    if (!mimeType.startsWith("image/") || data.isBlank()) {
                        omittedItems += 1
                        continue
                    }
                    val bytes = runCatching { Base64.decode(data, Base64.DEFAULT).size }.getOrNull()
                    if (bytes == null || bytes <= 0 || imageBytes + bytes > MAX_IMAGE_BYTES) {
                        omittedItems += 1
                        continue
                    }
                    images += AgentModelClient.ModelImage(
                        reference = "data:$mimeType;base64,$data",
                        mimeType = mimeType,
                        bytes = bytes,
                        source = "mcp",
                    )
                    imageBytes += bytes
                }
                "resource" -> {
                    val resource = item.optJSONObject("resource")
                    val resourceText = resource?.optString("text").orEmpty()
                    val remaining = MAX_TEXT_BYTES - textBytes
                    if (resourceText.isNotBlank() && remaining > 0) {
                        val bounded = resourceText.takeUtf8Bytes(remaining)
                        textItems.put(bounded)
                        textBytes += bounded.toByteArray().size
                        if (bounded.length < resourceText.length) truncated = true
                    } else if (resource?.has("blob") == true || resourceText.isNotBlank()) {
                        omittedItems += 1
                    }
                }
                "resource_link" -> {
                    val uri = item.optString("uri")
                    if (uri.isNotBlank()) {
                        val label = item.optString("name").ifBlank { item.optString("title") }
                        val rendered = if (label.isBlank()) uri else "$label: $uri"
                        val remaining = MAX_TEXT_BYTES - textBytes
                        if (remaining > 0) {
                            val bounded = rendered.takeUtf8Bytes(remaining)
                            textItems.put(bounded)
                            textBytes += bounded.toByteArray().size
                            if (bounded.length < rendered.length) truncated = true
                        } else {
                            truncated = true
                        }
                    } else {
                        omittedItems += 1
                    }
                }
                "audio" -> omittedItems += 1
                else -> omittedItems += 1
            }
        }
        val payload = JSONObject()
            .put("ok", !result.optBoolean("isError", false))
            .put("server", tool.server.name)
            .put("tool", tool.definition.name)
            .put("content", textItems)
        result.opt("structuredContent")?.takeUnless { it == JSONObject.NULL }?.let { structured ->
            val encoded = structured.toString()
            if (encoded.toByteArray().size <= MAX_STRUCTURED_BYTES) {
                payload.put("structured_content", structured)
            } else {
                truncated = true
            }
        }
        if (truncated) payload.put("truncated", true)
        if (omittedItems > 0) payload.put("omitted_items", omittedItems)
        if (result.optBoolean("isError", false)) payload.put("code", "MCP_TOOL_ERROR")
        return AgentModelClient.ToolResult(
            content = payload.toString(),
            images = images,
        )
    }

    private fun failure(code: String, message: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(
            content = JSONObject()
                .put("ok", false)
                .put("code", code)
                .put("message", message)
                .toString(),
        )

    private companion object {
        const val MAX_TEXT_BYTES = 64 * 1024
        const val MAX_STRUCTURED_BYTES = 64 * 1024
        const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    }
}

internal fun String.takeUtf8Bytes(maxBytes: Int): String {
    if (toByteArray().size <= maxBytes) return this
    var low = 0
    var high = length
    while (low < high) {
        val middle = (low + high + 1) / 2
        if (substring(0, middle).toByteArray().size <= maxBytes) low = middle else high = middle - 1
    }
    return substring(0, low)
}

internal class RoutingToolExecutor(
    private val local: AgentModelClient.ToolExecutor,
    private val mcp: McpToolExecutor,
    private val rea: AgentModelClient.ToolExecutor? = null,
) : AgentModelClient.ToolExecutor, AutoCloseable {
    override fun execute(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult = when {
        rea != null && toolCall.name in REA_TOOL_NAMES -> rea.execute(toolCall)
        mcp.contains(toolCall.name) -> mcp.execute(toolCall)
        else -> local.execute(toolCall)
    }

    override fun close() {
        (rea as? AutoCloseable)?.let { runCatching { it.close() } }
        runCatching { mcp.close() }
        (local as? AutoCloseable)?.let { runCatching { it.close() } }
    }

    private companion object {
        val REA_TOOL_NAMES = setOf(
            io.github.mangi.eta.agent.mcp.rea.ReaToolCatalog.SEARCH_TOOL,
            io.github.mangi.eta.agent.mcp.rea.ReaToolCatalog.CALL_TOOL,
        )
    }
}
