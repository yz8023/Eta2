package io.github.mangi.eta.agent.memory

import io.github.mangi.eta.data.repository.AgentMemorySnapshot

internal data class AgentMemoryContext(
    val enabled: Boolean,
    val revision: String,
    val byteSize: Int,
    val coreContent: String,
    val coreTruncated: Boolean,
    val headingIndex: String,
    val coreBudgetChars: Int,
) {
    companion object {
        val DISABLED = AgentMemoryContext(
            enabled = false,
            revision = "",
            byteSize = 0,
            coreContent = "",
            coreTruncated = false,
            headingIndex = "",
            coreBudgetChars = 0,
        )
    }
}

internal object AgentMemoryContextBuilder {
    fun empty(contextWindow: Int?): AgentMemoryContext = build(
        snapshot = AgentMemorySnapshot(
            content = "",
            revision = EMPTY_SHA256,
            byteSize = 0,
            lineCount = 0,
        ),
        contextWindow = contextWindow,
    )

    fun build(
        snapshot: AgentMemorySnapshot,
        contextWindow: Int?,
    ): AgentMemoryContext {
        val coreBudget = coreBudgetChars(contextWindow)
        val autoInjectedMemory = selectAutoInjectedMemory(snapshot.content)
        val headings = snapshot.content.lineSequence()
            .filter { line -> HEADING.matches(line.trimEnd()) }
            .joinToString("\n")
            .take(MAX_HEADING_INDEX_CHARS)
        return AgentMemoryContext(
            enabled = true,
            revision = snapshot.revision,
            byteSize = snapshot.byteSize,
            coreContent = autoInjectedMemory.take(coreBudget),
            coreTruncated = autoInjectedMemory.length > coreBudget,
            headingIndex = headings,
            coreBudgetChars = coreBudget,
        )
    }

    fun coreBudgetChars(contextWindow: Int?): Int {
        val resolvedWindow = contextWindow?.takeIf { it > 0 } ?: DEFAULT_CONTEXT_WINDOW
        return (resolvedWindow / CONTEXT_WINDOW_DIVISOR)
            .coerceIn(MIN_CORE_CHARS, MAX_CORE_CHARS)
    }

    private fun extractCore(content: String): String {
        if (content.isEmpty()) return ""
        val lines = content.split('\n')
        val start = lines.indexOfFirst { it.trim() == CORE_HEADING }
        if (start < 0) return ""
        val end = ((start + 1) until lines.size)
            .firstOrNull { index -> lines[index].startsWith("# ") }
            ?: lines.size
        return lines.subList(start, end).joinToString("\n")
    }

    /**
     * If the user has not created a dedicated core section, inject a bounded set of explicitly
     * preference/project headings. Small files fit in full. This prevents a valid MEMORY.md with
     * ordinary headings from showing only titles while the Agent never reads the actual entries.
     */
    private fun selectAutoInjectedMemory(content: String): String {
        if (content.isBlank()) return ""
        extractCore(content).takeIf { section ->
            section.lineSequence().drop(1).any {
                it.isNotBlank() && !HEADING.matches(it.trimEnd())
            }
        }?.let { return it }
        val lines = content.split('\n')
        val headingIndexes = lines.indices.filter { index -> HEADING.matches(lines[index].trimEnd()) }
        val preferredSections = headingIndexes.mapNotNull { start ->
            val title = lines[start].trim().replaceFirst(Regex("^#{1,2}\\s+"), "")
            if (PREFERENCE_HEADING_MARKERS.none { marker -> title.contains(marker, ignoreCase = true) }) {
                return@mapNotNull null
            }
            val end = headingIndexes.firstOrNull { it > start } ?: lines.size
            lines.subList(start, end).joinToString("\n").trim().takeIf(String::isNotBlank)
        }.joinToString("\n\n")
        return preferredSections.ifBlank { content }
    }

    private val HEADING = Regex("^#{1,2}\\s+.+$")
    private const val CORE_HEADING = "# 核心记忆"
    private val PREFERENCE_HEADING_MARKERS = listOf(
        "偏好", "习惯", "工作方式", "常用", "目录", "路径", "项目规则", "长期", "用户要求",
    )
    /** 窗口未知时用于按比例分配记忆、世界书等注入预算的保守基准，不参与压缩判定。 */
    const val DEFAULT_CONTEXT_WINDOW = 128_000
    private const val CONTEXT_WINDOW_DIVISOR = 16
    private const val MIN_CORE_CHARS = 4_000
    private const val MAX_CORE_CHARS = 32_000
    private const val MAX_HEADING_INDEX_CHARS = 4_000
    private const val EMPTY_SHA256 =
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
}
