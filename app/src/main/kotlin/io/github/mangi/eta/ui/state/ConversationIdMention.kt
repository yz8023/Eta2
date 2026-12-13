package io.github.mangi.eta.ui.state

/** 解析输入中的 @<对话ID>，用于从任意对话直接跳转并继续指定对话。 */
internal data class ConversationIdMention(
    val conversationId: String,
    val remainingText: String,
) {
    companion object {
        private val UUID_PATTERN = Regex(
            "@([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})",
        )
        private val COMPACT_HEX_PATTERN = Regex("@([0-9a-fA-F]{32})(?![0-9a-fA-F])")

        fun parse(text: String): ConversationIdMention? {
            val match = UUID_PATTERN.find(text) ?: COMPACT_HEX_PATTERN.find(text) ?: return null
            return ConversationIdMention(
                conversationId = match.groupValues[1],
                remainingText = text.removeRange(match.range).trim(),
            )
        }
    }
}
