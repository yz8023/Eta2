package io.github.mangi.eta.agent.memory

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal enum class ConversationKnowledgeCategory(val wireValue: String) {
    MEMORY("memory"),
    REQUIREMENT("requirement"),
    CONCLUSION("conclusion"),
    EXPERIENCE("experience"),
    CORRECTION("correction");

    val contextLabel: String
        get() = when (this) {
            MEMORY -> "记忆"
            REQUIREMENT -> "要求"
            CONCLUSION -> "结论"
            EXPERIENCE -> "经验"
            CORRECTION -> "更正"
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

internal enum class ConversationGraphSourceKind(val wireValue: String) {
    USER("user"),
    ASSISTANT("assistant"),
    EXPERIENCE("experience");

    companion object {
        fun fromWire(value: String): ConversationGraphSourceKind? =
            entries.firstOrNull { it.wireValue == value }
    }
}

internal enum class ConversationKnowledgeEdgeProvenance(val wireValue: String) {
    EXTRACTED("extracted"),
    INFERRED("inferred");

    companion object {
        fun fromWire(value: String): ConversationKnowledgeEdgeProvenance? =
            entries.firstOrNull { it.wireValue == value }
    }
}

internal data class ConversationGraphSourceMessage(
    val id: String,
    val kind: ConversationGraphSourceKind,
    val content: String,
    val order: Int,
)

internal data class ConversationKnowledgeGraphSourceBatch(
    val messages: List<ConversationGraphSourceMessage>,
    val totalMessageCount: Int,
)

internal data class ConversationKnowledgeNode(
    val id: String,
    val category: ConversationKnowledgeCategory,
    val title: String,
    val body: String,
    val messageId: String,
    val order: Int,
    val topics: List<String> = emptyList(),
    val sourceKind: ConversationGraphSourceKind? = null,
)

internal data class ConversationKnowledgeEdge(
    val fromId: String,
    val toId: String,
    val relation: String = "关联",
    val evidence: List<String> = emptyList(),
    val provenance: ConversationKnowledgeEdgeProvenance = ConversationKnowledgeEdgeProvenance.INFERRED,
    val directed: Boolean = false,
)

internal data class ConversationKnowledgeGraph(
    val nodes: List<ConversationKnowledgeNode> = emptyList(),
    val edges: List<ConversationKnowledgeEdge> = emptyList(),
    val sourceMessageCount: Int = 0,
    val omittedNodeCount: Int = 0,
    val syncedAtMillis: Long = 0L,
    val schemaVersion: Int = ConversationKnowledgeGraphCodec.CURRENT_VERSION,
    val omittedSourceMessageCount: Int = 0,
)

/** Local, bounded graph extraction. It only runs after the user taps Sync. */
internal object ConversationKnowledgeGraphBuilder {
    const val MAX_NODES = 80
    const val MAX_EDGES = 240
    const val MAX_SOURCE_MESSAGES = 400
    const val MAX_SOURCE_BODY_CHARS = 4_800
    const val MAX_NODE_BODY_CHARS = 1_200
    const val MAX_SELECTED_CONTEXT_CHARS = 8_000
    const val MAX_TOPICS_PER_NODE = 10
    private val memoryMarkers = listOf("记住", "记忆", "偏好", "以后", "我通常", "习惯", "长期", "不要再", "始终")
    private val correctionMarkers = listOf(
        "更正为",
        "更正成",
        "前面说错",
        "之前说错",
        "上一条说错",
        "之前说的改为",
        "之前说的改成",
        "前面提到的改为",
        "前面提到的改成",
        "刚才那句不对",
        "前面描述不准确",
        "之前描述不准确",
        "修正为",
        "刚才说错",
        "我说错了",
        "更正",
    )
    private val experienceMarkers = listOf("问题", "原因", "根因", "修复", "验证", "报错", "失败", "经验", "错误", "测试", "解决")
    private val markdownPrefix = Regex("""^\s{0,3}(?:#{1,6}\s*|[-*+]\s+|\d+[.)]\s+)""")
    private val hanRuns = Regex("""\p{IsHan}{2,}""")
    private val latinTerms = Regex("""(?<![A-Za-z0-9_])[A-Za-z][A-Za-z0-9_./+#-]{1,}(?![A-Za-z0-9_])""")
    private val capitalizedEntities = Regex("""(?<![A-Za-z0-9_])[A-Z][A-Za-z0-9]*(?:[._/-][A-Za-z0-9]+)*(?![A-Za-z0-9_])""")
    private val packageNames = Regex("""(?<![A-Za-z0-9_])(?:[A-Za-z_][A-Za-z0-9_]*\.)+[A-Za-z_][A-Za-z0-9_]*(?![A-Za-z0-9_])""")
    private val wikiLinks = Regex("""\[\[([^\]]+)\]\]""")
    private val stopTopics = setOf(
        "what", "when", "where", "which", "while", "with", "from", "have", "this", "that", "then",
        "than", "there", "their", "them", "they", "will", "would", "could", "should", "please", "about",
        "also", "only", "into", "your", "you", "the", "and", "for", "not", "are", "was", "were", "can",
        "api", "apk", "md",
        "一个", "这个", "那个", "这些", "那些", "什么", "为什么", "怎么", "如何", "问题", "功能",
        "进行", "看看", "现在", "以后", "已经", "还是", "可以", "需要", "请你", "帮我", "还有",
        "通过", "相关", "处理", "目前", "修复", "工作", "完成", "显示", "导致", "感觉", "希望",
        "内容", "使用", "当前", "项目", "用户", "因为", "所以", "然后", "应该", "对应", "情况",
        "里面", "消息", "对话", "会话", "设置", "页面", "方法", "结果", "测试", "运行", "数据",
        "部分", "其他", "整体", "服务", "或者", "是否", "之后", "同时", "直接", "代码", "系统",
        "还是", "没有", "不是", "作为", "并且", "一下", "哪个", "一个", "一种",
    )

    fun build(
        messages: List<ConversationGraphSourceMessage>,
        syncedAtMillis: Long = System.currentTimeMillis(),
        totalSourceMessageCount: Int = messages.size,
    ): ConversationKnowledgeGraph {
        val sourceWindow = messages
            .sortedBy(ConversationGraphSourceMessage::order)
            .takeLast(MAX_SOURCE_MESSAGES)
        val candidates = sourceWindow
            .mapNotNull { message ->
                val body = cleanBody(message.content.take(MAX_SOURCE_BODY_CHARS))
                    .take(MAX_NODE_BODY_CHARS)
                if (body.isBlank()) return@mapNotNull null
                val category = when {
                    message.kind == ConversationGraphSourceKind.USER &&
                        correctionMarkers.any(body::contains) -> ConversationKnowledgeCategory.CORRECTION
                    message.kind == ConversationGraphSourceKind.USER ->
                        if (memoryMarkers.any(body::contains)) {
                            ConversationKnowledgeCategory.MEMORY
                        } else {
                            ConversationKnowledgeCategory.REQUIREMENT
                        }

                    message.kind == ConversationGraphSourceKind.ASSISTANT ->
                        if (experienceMarkers.any(body::contains)) {
                            ConversationKnowledgeCategory.EXPERIENCE
                        } else {
                            ConversationKnowledgeCategory.CONCLUSION
                        }

                    else -> ConversationKnowledgeCategory.EXPERIENCE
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
                    topics = extractTopics(body).take(MAX_TOPICS_PER_NODE),
                    sourceKind = message.kind,
                )
            }
        val nodes = candidates.takeLast(MAX_NODES)
        val edges = buildRelationships(nodes)
        return ConversationKnowledgeGraph(
            nodes = nodes,
            edges = edges,
            sourceMessageCount = sourceWindow.size,
            omittedNodeCount = (candidates.size - nodes.size).coerceAtLeast(0),
            syncedAtMillis = syncedAtMillis,
            omittedSourceMessageCount = (totalSourceMessageCount - sourceWindow.size).coerceAtLeast(0),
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
            buildString {
                append("## ").append(node.category.contextLabel).append(": ").append(escape(node.title))
                if (node.topics.isNotEmpty()) {
                    append("\n关联主题：").append(node.topics.take(4).joinToString("、") { escape(it) })
                }
                append('\n').append(escape(node.body))
            }
        }
        val opening = "<user_selected_conversation_graph>\n"
        val closing = "\n</user_selected_conversation_graph>"
        if (maxChars <= opening.length + closing.length) return ""
        return opening + content.take(maxChars - opening.length - closing.length) + closing
    }

    private data class TopicProfile(
        val terms: Set<String>,
        val entities: Set<String>,
        val explicitReferences: Set<String>,
    )

    private data class CandidateEdge(
        val edge: ConversationKnowledgeEdge,
        val strength: Int,
        val orderDistance: Int,
    )

    private fun buildRelationships(nodes: List<ConversationKnowledgeNode>): List<ConversationKnowledgeEdge> {
        if (nodes.size < 2) return emptyList()
        val profiles = nodes.associate { node ->
            node.id to TopicProfile(
                terms = node.topics.toSet(),
                entities = extractEntities(node.body),
                explicitReferences = explicitReferences(node.body),
            )
        }
        val entityFrequency = profiles.values
            .flatMap(TopicProfile::entities)
            .groupingBy { it }
            .eachCount()
        val topicFrequency = profiles.values
            .flatMap(TopicProfile::terms)
            .groupingBy { it }
            .eachCount()
        val commonTopicLimit = maxOf(2, (nodes.size * 0.5f).toInt())
        val candidates = buildList {
            for (leftIndex in nodes.indices) {
                val left = nodes[leftIndex]
                val leftProfile = profiles.getValue(left.id)
                for (rightIndex in leftIndex + 1 until nodes.size) {
                    val right = nodes[rightIndex]
                    val rightProfile = profiles.getValue(right.id)

                    val explicitReference = leftProfile.explicitReferences.firstOrNull { reference ->
                        matchesNodeReference(reference, right)
                    } ?: rightProfile.explicitReferences.firstOrNull { reference ->
                        matchesNodeReference(reference, left)
                    }
                    if (explicitReference != null) {
                        val pointsFrom = if (leftProfile.explicitReferences.any { it == explicitReference }) left else right
                        val pointsTo = if (pointsFrom.id == left.id) right else left
                        add(
                            CandidateEdge(
                                edge = ConversationKnowledgeEdge(
                                    fromId = pointsFrom.id,
                                    toId = pointsTo.id,
                                    relation = "显式引用",
                                    evidence = listOf(explicitReference),
                                    provenance = ConversationKnowledgeEdgeProvenance.EXTRACTED,
                                    directed = true,
                                ),
                                strength = 100,
                                orderDistance = kotlin.math.abs(left.order - right.order),
                            ),
                        )
                        continue
                    }

                    val sharedCorrectionTopics = leftProfile.terms.intersect(rightProfile.terms)
                        .filter {
                            (entityFrequency[it] ?: 0) <= commonTopicLimit &&
                                (topicFrequency[it] ?: 0) <= commonTopicLimit
                        }
                        .sortedWith(compareByDescending<String> { it.length }.thenBy { it })
                    if (
                        right.category == ConversationKnowledgeCategory.CORRECTION &&
                        sharedCorrectionTopics.isNotEmpty()
                    ) {
                        add(
                            CandidateEdge(
                                edge = ConversationKnowledgeEdge(
                                    fromId = left.id,
                                    toId = right.id,
                                    relation = "后续更正",
                                    evidence = sharedCorrectionTopics.take(MAX_EDGE_EVIDENCE),
                                    provenance = ConversationKnowledgeEdgeProvenance.INFERRED,
                                    directed = true,
                                ),
                                strength = 85 + sharedCorrectionTopics.size,
                                orderDistance = kotlin.math.abs(left.order - right.order),
                            ),
                        )
                        continue
                    }

                    val sharedEntities = leftProfile.entities.intersect(rightProfile.entities)
                        .filter { (entityFrequency[it] ?: 0) <= commonTopicLimit }
                        .sorted()
                    if (sharedEntities.isNotEmpty()) {
                        add(
                            CandidateEdge(
                                edge = ConversationKnowledgeEdge(
                                    fromId = left.id,
                                    toId = right.id,
                                    relation = "共同提及",
                                    evidence = sharedEntities.take(MAX_EDGE_EVIDENCE),
                                    provenance = ConversationKnowledgeEdgeProvenance.EXTRACTED,
                                ),
                                strength = 80 + sharedEntities.size,
                                orderDistance = kotlin.math.abs(left.order - right.order),
                            ),
                        )
                        continue
                    }

                    val sharedTerms = leftProfile.terms.intersect(rightProfile.terms)
                        .filter {
                            (entityFrequency[it] ?: 0) <= commonTopicLimit &&
                                (topicFrequency[it] ?: 0) <= commonTopicLimit
                        }
                        .sortedWith(compareByDescending<String> { it.length }.thenBy { it })
                    val titleOverlap = sharedTerms.any { term ->
                        left.title.contains(term, ignoreCase = true) &&
                            right.title.contains(term, ignoreCase = true)
                    }
                    if (sharedTerms.size >= 2 || titleOverlap) {
                        add(
                            CandidateEdge(
                                edge = ConversationKnowledgeEdge(
                                    fromId = left.id,
                                    toId = right.id,
                                    relation = "主题相近",
                                    evidence = sharedTerms.take(MAX_EDGE_EVIDENCE),
                                    provenance = ConversationKnowledgeEdgeProvenance.INFERRED,
                                ),
                                strength = sharedTerms.size * 10 + if (titleOverlap) 5 else 0,
                                orderDistance = kotlin.math.abs(left.order - right.order),
                            ),
                        )
                    }
                }
            }
        }.sortedWith(
            compareByDescending<CandidateEdge> { it.strength }
                .thenBy { it.orderDistance },
        )

        val degree = mutableMapOf<String, Int>()
        val edges = mutableListOf<ConversationKnowledgeEdge>()
        candidates.forEach { candidate ->
            if (edges.size >= MAX_EDGES) return@forEach
            val edge = candidate.edge
            if (
                degree.getOrDefault(edge.fromId, 0) >= MAX_RELATIONS_PER_NODE ||
                degree.getOrDefault(edge.toId, 0) >= MAX_RELATIONS_PER_NODE
            ) {
                return@forEach
            }
            edges += edge
            degree[edge.fromId] = degree.getOrDefault(edge.fromId, 0) + 1
            degree[edge.toId] = degree.getOrDefault(edge.toId, 0) + 1
        }
        return edges
    }

    private fun extractTopics(value: String): List<String> {
        val topics = linkedSetOf<String>()
        val entities = extractEntities(value)
        entities.forEach(topics::add)
        wikiLinks.findAll(value).forEach { match ->
            topics += match.groupValues[1].substringBefore('|').substringBefore('#').trim()
        }
        hanRuns.findAll(value).forEach { match ->
            val run = match.value
            for (length in 2..minOf(4, run.length)) {
                for (start in 0..run.length - length) {
                    val term = run.substring(start, start + length)
                    if (term !in stopTopics) topics += term
                }
            }
        }
        latinTerms.findAll(value).forEach { match ->
            val term = match.value.trim('.', '/', '#', '+', '-')
            val normalized = term.lowercase(Locale.ROOT)
            if (term.length >= 3 && normalized !in stopTopics) topics += term
        }
        return topics
            .filter { it.length >= 2 && it.lowercase(Locale.ROOT) !in stopTopics }
            .sortedWith(
                compareByDescending<String> { it in entities }
                    .thenByDescending(String::length)
                    .thenBy { it.lowercase(Locale.ROOT) },
            )
    }

    private fun extractEntities(value: String): Set<String> = buildSet {
        packageNames.findAll(value).forEach { match ->
            add(match.value.lowercase(Locale.ROOT))
        }
        capitalizedEntities.findAll(value).forEach { match ->
            val entity = match.value
            if (entity.lowercase(Locale.ROOT) !in stopTopics) add(entity)
        }
    }

    private fun explicitReferences(value: String): Set<String> =
        wikiLinks.findAll(value)
            .map { it.groupValues[1].substringBefore('|').substringBefore('#').trim() }
            .filter(String::isNotBlank)
            .toSet()

    private fun matchesNodeReference(reference: String, node: ConversationKnowledgeNode): Boolean {
        val normalized = normalize(reference)
        return normalized == normalize(node.title) ||
            node.topics.any { normalize(it) == normalized }
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()

    private const val MAX_EDGE_EVIDENCE = 5
    private const val MAX_RELATIONS_PER_NODE = 6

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
    const val CURRENT_VERSION = 3

    fun encode(graph: ConversationKnowledgeGraph): String = JSONObject()
        .put("version", CURRENT_VERSION)
        .put("sourceMessageCount", graph.sourceMessageCount)
        .put("omittedSourceMessageCount", graph.omittedSourceMessageCount)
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
                        .put("order", node.order)
                        .put("sourceKind", node.sourceKind?.wireValue.orEmpty())
                        .put("topics", JSONArray().apply { node.topics.forEach { put(it) } }),
                )
            }
        })
        .put("edges", JSONArray().apply {
            graph.edges.forEach { edge ->
                put(
                    JSONObject()
                        .put("fromId", edge.fromId)
                        .put("toId", edge.toId)
                        .put("relation", edge.relation)
                        .put("provenance", edge.provenance.wireValue)
                        .put("directed", edge.directed)
                        .put("evidence", JSONArray().apply { edge.evidence.forEach { put(it) } }),
                )
            }
        })
        .toString()

    fun decode(encoded: String): ConversationKnowledgeGraph? = runCatching {
        if (encoded.isBlank() || encoded.length > MAX_ENCODED_CHARS) return null
        val root = JSONObject(encoded)
        val version = root.optInt("version")
        if (version !in 1..CURRENT_VERSION) return null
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
                val topicsJson = value.optJSONArray("topics")
                val topics = if (topicsJson == null) {
                    emptyList()
                } else {
                    buildList {
                        for (topicIndex in 0 until topicsJson.length()) {
                            val topic = topicsJson.optString(topicIndex).trim()
                            if (topic.isNotBlank()) add(topic.take(MAX_TOPIC_CHARS))
                        }
                    }.distinct().take(ConversationKnowledgeGraphBuilder.MAX_TOPICS_PER_NODE)
                }
                add(
                    ConversationKnowledgeNode(
                        id = id,
                        category = category,
                        title = title,
                        body = value.optString("body").take(ConversationKnowledgeGraphBuilder.MAX_NODE_BODY_CHARS),
                        messageId = messageId,
                        order = value.optInt("order"),
                        topics = topics,
                        sourceKind = ConversationGraphSourceKind.fromWire(value.optString("sourceKind")),
                    ),
                )
            }
        }
        val nodeIds = nodes.mapTo(mutableSetOf(), ConversationKnowledgeNode::id)
        // v1 only stored the chronological neighbor chain. Keep its nodes visible,
        // but force a user-requested resync before showing or applying those fake links.
        val edgesJson = if (version >= 2) root.optJSONArray("edges") ?: JSONArray() else JSONArray()
        if (edgesJson.length() > ConversationKnowledgeGraphBuilder.MAX_EDGES) return null
        val edges = buildList {
            for (index in 0 until edgesJson.length()) {
                val value = edgesJson.optJSONObject(index) ?: continue
                val from = value.optString("fromId")
                val to = value.optString("toId")
                if (from in nodeIds && to in nodeIds && from != to) {
                    val provenance = ConversationKnowledgeEdgeProvenance.fromWire(value.optString("provenance"))
                        ?: continue
                    val evidenceJson = value.optJSONArray("evidence") ?: JSONArray()
                    val evidence = buildList {
                        for (evidenceIndex in 0 until minOf(evidenceJson.length(), MAX_EDGE_EVIDENCE)) {
                            val item = evidenceJson.optString(evidenceIndex).trim()
                            if (item.isNotBlank()) add(item.take(MAX_TOPIC_CHARS))
                        }
                    }.distinct()
                    add(
                        ConversationKnowledgeEdge(
                            fromId = from,
                            toId = to,
                            relation = value.optString("relation", "关联").take(MAX_RELATION_CHARS),
                            evidence = evidence,
                            provenance = provenance,
                            directed = value.optBoolean("directed"),
                        ),
                    )
                }
            }
        }.distinct()
        ConversationKnowledgeGraph(
            nodes = nodes,
            edges = edges,
            sourceMessageCount = root.optInt("sourceMessageCount").coerceAtLeast(0),
            omittedNodeCount = root.optInt("omittedNodeCount").coerceAtLeast(0),
            syncedAtMillis = root.optLong("syncedAtMillis").coerceAtLeast(0L),
            schemaVersion = version,
            omittedSourceMessageCount = root.optInt("omittedSourceMessageCount").coerceAtLeast(0),
        )
    }.getOrNull()

    private const val MAX_TOPIC_CHARS = 48
    private const val MAX_EDGE_EVIDENCE = 5
    private const val MAX_RELATION_CHARS = 64
    private const val MAX_ENCODED_CHARS = 1_000_000
}
