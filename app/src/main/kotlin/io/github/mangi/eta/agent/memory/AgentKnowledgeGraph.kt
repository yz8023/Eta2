package io.github.mangi.eta.agent.memory

import java.util.Locale

internal enum class AgentKnowledgeEdgeKind {
    HIERARCHY,
    REFERENCE,
}

internal data class AgentKnowledgeGraphNode(
    val id: String,
    val title: String,
    val body: String,
    val level: Int,
    val startLine: Int,
    val endLine: Int,
    val parentId: String?,
)

internal data class AgentKnowledgeGraphEdge(
    val fromId: String,
    val toId: String,
    val kind: AgentKnowledgeEdgeKind,
)

internal data class AgentKnowledgeGraph(
    val nodes: List<AgentKnowledgeGraphNode> = emptyList(),
    val edges: List<AgentKnowledgeGraphEdge> = emptyList(),
    val omittedNodeCount: Int = 0,
)

/**
 * Builds a local, deterministic graph from MEMORY.md headings and explicit [[links]].
 * It never calls a model or scans conversation transcripts.
 */
internal object AgentKnowledgeGraphBuilder {
    const val MAX_NODES = 80
    const val MAX_SELECTED_CONTEXT_CHARS = 8_000

    private data class Section(
        val title: String,
        val level: Int,
        val startLine: Int,
        val bodyLines: MutableList<String> = mutableListOf(),
        var endLine: Int = startLine,
    )

    private val heading = Regex("""^(#{1,6})\s+(.+?)\s*#*\s*$""")
    private val wikiLink = Regex("""\[\[([^\]]+)\]\]""")
    private val nonWord = Regex("""[^\p{L}\p{N}]+""")
    private val fenceMarkers = setOf('`', '~')

    fun build(markdown: String): AgentKnowledgeGraph {
        if (markdown.isBlank()) return AgentKnowledgeGraph()

        val sections = mutableListOf<Section>()
        val preamble = mutableListOf<String>()
        var preambleEndLine = 0
        var current: Section? = null
        markdown.lineSequence().forEachIndexed { index, line ->
            val lineNumber = index + 1
            val match = heading.matchEntire(line.trimEnd())
            if (match != null) {
                current?.endLine = lineNumber - 1
                current = Section(
                    title = match.groupValues[2].trim().ifBlank { "未命名章节" },
                    level = match.groupValues[1].length,
                    startLine = lineNumber,
                ).also(sections::add)
            } else if (current == null) {
                preamble += line
                if (line.isNotBlank()) preambleEndLine = lineNumber
            } else {
                current.bodyLines += line
                current.endLine = lineNumber
            }
        }
        current?.let { section ->
            section.endLine = maxOf(section.endLine, section.startLine)
        }
        if (preamble.any(String::isNotBlank)) {
            sections.add(
                0,
                Section(
                    title = "未分类记忆",
                    level = 0,
                    startLine = 1,
                    bodyLines = preamble,
                    endLine = maxOf(1, preambleEndLine),
                ),
            )
        }

        val visibleSections = sections.take(MAX_NODES)
        val nodes = mutableListOf<AgentKnowledgeGraphNode>()
        val hierarchy = mutableListOf<AgentKnowledgeGraphEdge>()
        val stack = mutableListOf<AgentKnowledgeGraphNode>()
        val siblingCounts = mutableMapOf<String, Int>()

        visibleSections.forEach { section ->
            while (stack.isNotEmpty() && stack.last().level >= section.level) stack.removeAt(stack.lastIndex)
            val parent = stack.lastOrNull()
            val slug = normalize(section.title).ifBlank { "section" }.take(MAX_SLUG_CHARS)
            val siblingKey = "${parent?.id.orEmpty()}|$slug"
            val occurrence = siblingCounts.getOrDefault(siblingKey, 0) + 1
            siblingCounts[siblingKey] = occurrence
            val id = buildString {
                append("memory/")
                parent?.let { append(it.id.removePrefix("memory/")).append('/') }
                append(slug).append('-').append(occurrence)
            }
            val node = AgentKnowledgeGraphNode(
                id = id,
                title = section.title,
                body = section.bodyLines.joinToString("\n").trim(),
                level = section.level,
                startLine = section.startLine,
                endLine = maxOf(section.startLine, section.endLine),
                parentId = parent?.id,
            )
            nodes += node
            if (parent != null) {
                hierarchy += AgentKnowledgeGraphEdge(
                    fromId = parent.id,
                    toId = node.id,
                    kind = AgentKnowledgeEdgeKind.HIERARCHY,
                )
            }
            stack += node
        }

        val firstNodeByTitle = nodes
            .groupBy { normalize(it.title) }
            .mapValues { (_, matches) -> matches.first() }
        val references = nodes.flatMap { node ->
            explicitTargets(node.body).mapNotNull { targetTitle ->
                val target = firstNodeByTitle[normalize(targetTitle)] ?: return@mapNotNull null
                if (target.id == node.id) return@mapNotNull null
                AgentKnowledgeGraphEdge(
                    fromId = node.id,
                    toId = target.id,
                    kind = AgentKnowledgeEdgeKind.REFERENCE,
                )
            }
        }.distinct()

        return AgentKnowledgeGraph(
            nodes = nodes,
            edges = (hierarchy + references).distinct(),
            omittedNodeCount = (sections.size - visibleSections.size).coerceAtLeast(0),
        )
    }

    private fun explicitTargets(body: String): List<String> {
        val targets = mutableListOf<String>()
        var fence: Char? = null
        body.lineSequence().forEach { line ->
            val trimmed = line.trimStart()
            val marker = trimmed.firstOrNull()
            if (fence == null && marker != null && marker in fenceMarkers &&
                trimmed.startsWith(marker.toString().repeat(3))
            ) {
                fence = marker
                return@forEach
            }
            if (fence != null) {
                if (marker != null && marker == fence && trimmed.startsWith(marker.toString().repeat(3))) {
                    fence = null
                }
                return@forEach
            }
            wikiLink.findAll(line).forEach { match ->
                targets += match.groupValues[1].substringBefore('|').substringBefore('#')
            }
        }
        return targets
    }

    fun selectedContext(
        graph: AgentKnowledgeGraph,
        selectedNodeIds: Set<String>,
        maxChars: Int = MAX_SELECTED_CONTEXT_CHARS,
    ): String {
        val selected = graph.nodes.filter { it.id in selectedNodeIds }
        if (selected.isEmpty() || maxChars <= 0) return ""

        val prefix = "<user_selected_knowledge_memory>\n"
        val suffix = "\n</user_selected_knowledge_memory>"
        if (maxChars < prefix.length + suffix.length) return ""
        val contentBudget = (maxChars - prefix.length - suffix.length).coerceAtLeast(0)
        val content = buildString {
            selected.forEach { node ->
                if (isNotEmpty()) append("\n\n")
                append("## ").append(escapeMemoryText(node.title))
                    .append(" (MEMORY.md:").append(node.startLine).append('-').append(node.endLine).append(")\n")
                append(escapeMemoryText(node.body.ifBlank { "(此章节没有正文)" }))
            }
        }.take(contentBudget)
        return prefix + content + suffix
    }

    private fun escapeMemoryText(value: String): String =
        value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(nonWord, " ")
            .trim()

    private const val MAX_SLUG_CHARS = 48
}
