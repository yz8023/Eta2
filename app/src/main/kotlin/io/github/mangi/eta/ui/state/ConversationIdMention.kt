package io.github.mangi.eta.ui.state

/**
 * 解析输入中的对话引用。应用内对话 ID 的格式是 `conv-<uuid>`，但用户可能只复制了
 * uuid 部分，或直接粘贴完整的 `conv-...` 而没有加 `@`，这里全部兼容。
 */
internal data class ConversationIdMention(
    val conversationId: String,
    val remainingText: String,
) {
    companion object {
        const val CONVERSATION_ID_PREFIX = "conv-"

        private const val UUID_REGEX =
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
        private val UUID_PATTERN = Regex(
            "@?($CONVERSATION_ID_PREFIX)?($UUID_REGEX)(?![0-9a-fA-F-])",
        )
        private val COMPACT_HEX_PATTERN = Regex("@([0-9a-fA-F]{32})(?![0-9a-fA-F])")

        fun parse(text: String): ConversationIdMention? {
            val uuidMatch = UUID_PATTERN.find(text)
            if (uuidMatch != null) {
                val core = uuidMatch.groupValues[2]
                return ConversationIdMention(
                    conversationId = "$CONVERSATION_ID_PREFIX$core",
                    remainingText = text.removeRange(uuidMatch.range).trim(),
                )
            }
            val compactMatch = COMPACT_HEX_PATTERN.find(text) ?: return null
            return ConversationIdMention(
                conversationId = compactMatch.groupValues[1],
                remainingText = text.removeRange(compactMatch.range).trim(),
            )
        }

        /** 引用可能对应的实际对话 ID，按优先级排列（兼容 conv- 前缀有无）。 */
        fun candidateIds(conversationId: String): List<String> {
            val trimmed = conversationId.trim()
            if (trimmed.isEmpty()) return emptyList()
            val prefixed = if (trimmed.startsWith(CONVERSATION_ID_PREFIX)) {
                trimmed
            } else {
                "$CONVERSATION_ID_PREFIX$trimmed"
            }
            val bare = trimmed.removePrefix(CONVERSATION_ID_PREFIX)
            return listOf(prefixed, bare).distinct()
        }
    }
}
