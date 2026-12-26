package io.github.mangi.eta.ui.state

import java.util.Locale

/** Produces a single continuation marker and a monotonically increasing number per root title. */
internal object ConversationContinuationTitle {
    data class Next(val rootTitle: String, val number: Int)

    fun next(
        sourceTitle: String,
        existingTitles: Collection<String>,
        fallbackTitle: String = sourceTitle.trim(),
    ): Next {
        val source = parse(sourceTitle)
        val root = source.rootTitle.ifBlank { fallbackTitle.trim() }
        val rootKey = canonical(root)
        val highestExisting = existingTitles
            .asSequence()
            .map { title -> parse(title) }
            .filter { canonical(it.rootTitle) == rootKey }
            .maxOfOrNull { it.number }
            ?: 0
        return Next(
            rootTitle = root,
            number = maxOf(source.number, highestExisting) + 1,
        )
    }

    private fun parse(rawTitle: String, depth: Int = 0): Parsed {
        val title = rawTitle.trim()
        if (title.isEmpty() || depth >= MAX_PREFIX_DEPTH) return Parsed(title, 0)

        val numbered = NUMBERED_PATTERNS.firstNotNullOfOrNull { pattern -> pattern.matchEntire(title) }
        if (numbered != null) {
            val nested = parse(numbered.groupValues[1], depth + 1)
            val number = numbered.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: 1
            return Parsed(
                rootTitle = nested.rootTitle,
                number = maxOf(number, nested.number),
            )
        }
        val legacy = LEGACY_PREFIX_PATTERNS.firstNotNullOfOrNull { pattern -> pattern.matchEntire(title) }
        if (legacy != null) {
            val nested = parse(legacy.groupValues[1], depth + 1)
            return Parsed(
                rootTitle = nested.rootTitle,
                number = maxOf(1, nested.number + 1),
            )
        }
        return Parsed(title, 0)
    }

    private fun canonical(value: String): String =
        value.trim().replace(WHITESPACE, " ").lowercase(Locale.ROOT)

    private data class Parsed(val rootTitle: String, val number: Int)

    private val NUMBERED_PATTERNS = listOf(
        Regex("""^续聊[（(](.*)[）)]\s*(\d+)$"""),
        Regex("""^續聊[（(](.*)[）)]\s*(\d+)$"""),
        Regex("""^continue\s*[（(](.*)[）)]\s*(\d+)$""", RegexOption.IGNORE_CASE),
    )

    private val LEGACY_PREFIX_PATTERNS = listOf(
        Regex("""^(?:续聊|續聊)\s*[:：]\s*(.*)$"""),
        Regex("""^continue\s*:\s*(.*)$""", RegexOption.IGNORE_CASE),
    )
    private val WHITESPACE = Regex("\\s+")
    private const val MAX_PREFIX_DEPTH = 24
}
