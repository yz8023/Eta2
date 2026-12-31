package io.github.mangi.eta.agent.model

import kotlin.math.ceil

/**
 * Conservative local fallback for providers that omit input-token usage.
 * Provider-reported usage always replaces this estimate when it is available.
 */
internal object AgentInputTokenEstimator {
    private const val MESSAGE_OVERHEAD_TOKENS = 6L
    private const val TOOL_OVERHEAD_TOKENS = 12L
    private const val IMAGE_TOKEN_ESTIMATE = 1_536L

    fun estimate(
        messages: List<AgentMessage>,
        tools: List<AgentToolDefinition>,
    ): Int {
        var tokens = 0L
        messages.forEach { message ->
            tokens += MESSAGE_OVERHEAD_TOKENS
            when (message) {
                is AgentMessage.System -> tokens += estimateText(message.content)
                is AgentMessage.User -> {
                    tokens += estimateText(message.screenContext)
                    message.parts.forEach { part ->
                        when (part) {
                            is AgentUserContentPart.Text -> tokens += estimateText(part.text)
                            is AgentUserContentPart.Image ->
                                tokens += estimateText(part.reference) + IMAGE_TOKEN_ESTIMATE
                        }
                    }
                }
                is AgentMessage.Assistant -> message.blocks.forEach { block ->
                    tokens += when (block) {
                        is AgentAssistantBlock.Text -> estimateText(block.text)
                        is AgentAssistantBlock.Thinking ->
                            if (block.redacted) 0L else estimateText(block.thinking)
                        is AgentAssistantBlock.ToolCall ->
                            TOOL_OVERHEAD_TOKENS +
                                estimateText(block.name) +
                                estimateText(block.argumentsJson)
                    }
                }
                is AgentMessage.ToolResult -> {
                    tokens += estimateText(message.content) +
                        message.images.size * IMAGE_TOKEN_ESTIMATE
                }
            }
        }
        tools.forEach { tool ->
            tokens += TOOL_OVERHEAD_TOKENS +
                estimateText(tool.name) +
                estimateText(tool.description) +
                estimateText(tool.parametersObject().toString())
        }
        return tokens.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    internal fun estimateText(text: String): Long {
        var latinLikeCodePoints = 0L
        var wideCodePoints = 0L
        var otherCodePoints = 0L
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            when {
                codePoint <= 0x7f -> latinLikeCodePoints++
                codePoint.isCjkCodePoint() -> wideCodePoints++
                else -> otherCodePoints++
            }
            index += Character.charCount(codePoint)
        }
        return ceil(latinLikeCodePoints / LATIN_CHARS_PER_TOKEN).toLong() +
            wideCodePoints +
            ceil(otherCodePoints / OTHER_CHARS_PER_TOKEN).toLong()
    }

    private fun Int.isCjkCodePoint(): Boolean =
        this in 0x2e80..0x2fdf ||
            this in 0x3000..0x303f ||
            this in 0x3040..0x30ff ||
            this in 0x3400..0x4dbf ||
            this in 0x4e00..0x9fff ||
            this in 0xac00..0xd7af ||
            this in 0xf900..0xfaff

    private const val LATIN_CHARS_PER_TOKEN = 3.2
    private const val OTHER_CHARS_PER_TOKEN = 1.8
}
