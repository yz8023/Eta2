package io.github.mangi.eta.agent.memory

import org.json.JSONArray
import org.json.JSONObject

internal enum class ConversationKnowledgeCategory(val wireValue: String) {
    MEMORY("memory"),
    REQUIREMENT("requirement"),
    CONCLUSION("conclusion"),
    EXPERIENCE("experience");

    val contextLabel: String
        get() = when (this) {
            MEMORY -> "记忆"
            REQUIREMENT -> "要求"
            CONCLUSION -> "结论"
            EXPERIENCE -> "经验"
        }

    companion object {
        fun fromWire(value: String): ConversationKnowledgeCategory? =
            entries.firstOrNull { it.wireValue == value }
    }
}

internal enum class ConversationKnowledgeGraphScope {
    CONVERSATION,
    LONG_TERM_MEMORY,
}

internal enum class ConversationGraphSourceKind {
    USER,
    ASSISTANT,
    EXPERIENCE,
}

internal data class ConversationGraphSourceMessage(
    val id: String,
    val kind: ConversationGraphSourceKind,
    val content: String,
    val order: Int,
)

internal data class ConversationKnowledgeNode(
    val id: String,
    val category: ConversationKnowledgeCategory,
    val title: String,
    val body: String,
    val messageId: String,
    val order: Int,
)

internal data class ConversationKnowledgeEdge(
    val fromId: String,
    val toId: String,
)

internal data class ConversationKnowledgeGraph(
    val nodes: List<ConversationKnowledgeNode> = emptyList(),
    val edges: List<ConversationKnowledgeEdge> = emptyList(),
    val sourceMessageCount: Int = 0,
    val omittedNodeCount: Int = 0,
    val syncedAtMillis: Long = 0L,
)

/** Local, bounded graph extraction. It only runs after the user taps Sync. */
internal object ConversationKnowledgeGraphBuilder {
    const val MAX_NODES = 80
    const val MAX_NODE_BODY_CHARS = 1_200
    const val MAX_SELECTED_CONTEXT_CHARS = 8_000
    private val memoryMarkers = listOf("记住", "记忆", "偏好", "以后", "我通常", "习惯", "长期", "不要再", "始终")
    private val experienceMarkers = listOf("问题", "原因", "根因", "修复", "验证", "报错", "失败", "经验", "错误", "测试", "解决")
    private val markdownPrefix = Regex("""^\s{0,3}(?:#{1,6}\s*|[-*+]\s+|\d+[.)]\s+)""")

    fun build(
        messages: List<ConversationGraphSourceMessage>,
        syncedAtMillis: Long = System.currentTimeMillis(),
    ): ConversationKnowledgeGraph {
        val candidates = messages
            .sortedBy(ConversationGraphSourceMessage::order)
            .mapNotNull { message ->
                val body = cleanBody(message.content)
                if (body.isBlank()) return@mapNotNull null
                val category = when (message.kind) {
                    ConversationGraphSourceKind.USER ->
                        if (memoryMarkers.any(body::contains)) {
                            ConversationKnowledgeCategory.MEMORY
                        } else {
                            ConversationKnowledgeCategory.REQUIREMENT
                        }

                    ConversationGraphSourceKind.ASSISTANT ->
                        if (experienceMarkers.any(body::contains)) {
                            ConversationKnowledgeCategory.EXPERIENCE
                        } else {
                            ConversationKnowledgeCategory.CONCLUSION
                        }

                    ConversationGraphSourceKind.EXPERIENCE -> ConversationKnowledgeCategory.EXPERIENCE
                }
                val title = titleFrom(body)
                if (title.isBlank()) return@mapNotNull null
                ConversationKnowledgeNode(
                    id = "conversation/${message.id}",
                    category = category,
                    title = title,
                    body = body.take(MAX_NODE_BODY_CHARS),
                    messageId = message.id,
                    order = message.order,
                )
            }
        val nodes = candidates.takeLast(MAX_NODES)
        val edges = nodes.zipWithNext { from, to ->
            ConversationKnowledgeEdge(fromId = from.id, toId = to.id)
        }
        return ConversationKnowledgeGraph(
            nodes = nodes,
            edges = edges,
            sourceMessageCount = messages.size,
            omittedNodeCount = (candidates.size - nodes.size).coerceAtLeast(0),
            syncedAtMillis = syncedAtMillis,
        )
    }

    fun selectedContext(
        graph: ConversationKnowledgeGraph,
        selectedNodeIds: Set<String>,
        maxChars: Int = MAX_SELECTED_CONTEXT_CHARS,
    ): String {
        if (maxChars <= 0) return ""
        val selected = graph.nodes.filter { it.id in selectedNodeIds }
        if (selected.isEmpty()) return ""
        val content = selected.joinToString("\n\n") { node ->
            "## ${node.category.contextLabel}: ${escape(node.title)}\n${escape(node.body)}"
        }
        val opening = "<user_selected_conversation_graph>\n"
        val closing = "\n</user_selected_conversation_graph>"
        if (maxChars <= opening.length + closing.length) return ""
        return opening + content.take(maxChars - opening.length - closing.length) + closing
    }

    private fun titleFrom(body: String): String {
        val heading = body.lineSequence()
            .map { it.replace(markdownPrefix, "").trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
        val sentence = heading
            .substringBefore('。')
            .substringBefore('！')
            .substringBefore('？')
            .substringBefore('\n')
            .trim()
        return sentence.take(MAX_TITLE_CHARS)
    }

    private fun cleanBody(value: String): String = value
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("""!\[[^\]]*]\([^)]*\)"""), " ")
        .replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "\$1")
        .replace(Regex("""<[^>]{1,160}>"""), " ")
        .replace(Regex("[\\t\\r\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]+"), " ")
        .replace(Regex(" {2,}"), " ")
        .trim()

    private fun escape(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private const val MAX_TITLE_CHARS = 48
}

internal object ConversationKnowledgeGraphCodec {
    fun encode(graph: ConversationKnowledgeGraph): String = JSONObject()
        .put("version", 1)
        .put("sourceMessageCount", graph.sourceMessageCount)
        .put("omittedNodeCount", graph.omittedNodeCount)
        .put("syncedAtMillis", graph.syncedAtMillis)
        .put("nodes", JSONArray().apply {
            graph.nodes.forEach { node ->
                put(
                    JSONObject()
                        .put("id", node.id)
                        .put("category", node.category.wireValue)
                        .put("title", node.title)
                        .put("body", node.body)
                        .put("messageId", node.messageId)
                        .put("order", node.order),
                )
            }
        })
        .put("edges", JSONArray().apply {
            graph.edges.forEach { edge ->
                put(JSONObject().put("fromId", edge.fromId).put("toId", edge.toId))
            }
        })
        .toString()

    fun decode(encoded: String): ConversationKnowledgeGraph? = runCatching {
        if (encoded.isBlank() || encoded.length > MAX_ENCODED_CHARS) return null
        val root = JSONObject(encoded)
        if (root.optInt("version") != 1) return null
        val nodesJson = root.optJSONArray("nodes") ?: return null
        if (nodesJson.length() > ConversationKnowledgeGraphBuilder.MAX_NODES) return null
        val nodes = buildList {
            for (index in 0 until nodesJson.length()) {
                val value = nodesJson.optJSONObject(index) ?: continue
                val category = ConversationKnowledgeCategory.fromWire(value.optString("category")) ?: continue
                val id = value.optString("id")
                val messageId = value.optString("messageId")
                val title = value.optString("title")
                if (id.isBlank() || messageId.isBlank() || title.isBlank()) continue
                add(
                    ConversationKnowledgeNode(
                        id = id,
                        category = category,
                        title = title,
                        body = value.optString("body").take(ConversationKnowledgeGraphBuilder.MAX_NODE_BODY_CHARS),
                        messageId = messageId,
                        order = value.optInt("order"),
                    ),
                )
            }
        }
        val nodeIds = nodes.mapTo(mutableSetOf(), ConversationKnowledgeNode::id)
        val edgesJson = root.optJSONArray("edges") ?: JSONArray()
        val edges = buildList {
            for (index in 0 until edgesJson.length()) {
                val value = edgesJson.optJSONObject(index) ?: continue
                val from = value.optString("fromId")
                val to = value.optString("toId")
                if (from in nodeIds && to in nodeIds && from != to) {
                    add(ConversationKnowledgeEdge(fromId = from, toId = to))
                }
            }
        }.distinct()
        ConversationKnowledgeGraph(
            nodes = nodes,
            edges = edges,
            sourceMessageCount = root.optInt("sourceMessageCount").coerceAtLeast(0),
            omittedNodeCount = root.optInt("omittedNodeCount").coerceAtLeast(0),
            syncedAtMillis = root.optLong("syncedAtMillis").coerceAtLeast(0L),
        )
    }.getOrNull()

    private const val MAX_ENCODED_CHARS = 1_000_000
}
