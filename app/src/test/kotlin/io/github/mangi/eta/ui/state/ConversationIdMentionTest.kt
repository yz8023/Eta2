package io.github.mangi.eta.ui.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationIdMentionTest {
    private val uuid = "5df353cd-ddc4-4b68-80ec-999a4b1cbc8c"
    private val fullId = "conv-$uuid"

    @Test
    fun parsesPrefixedMentionWithText() {
        val mention = ConversationIdMention.parse("@$fullId 继续上次的任务")

        assertEquals(fullId, mention?.conversationId)
        assertEquals("继续上次的任务", mention?.remainingText)
    }

    @Test
    fun parsesBareConversationIdWithoutAtSign() {
        val mention = ConversationIdMention.parse(fullId)

        assertEquals(fullId, mention?.conversationId)
        assertEquals("", mention?.remainingText)
    }

    @Test
    fun normalizesRawUuidToConversationId() {
        val mention = ConversationIdMention.parse("@$uuid")

        assertEquals(fullId, mention?.conversationId)
    }

    @Test
    fun parsesCompactHexFallback() {
        val mention = ConversationIdMention.parse("@${"a".repeat(32)}")

        assertEquals("a".repeat(32), mention?.conversationId)
    }

    @Test
    fun returnsNullForPlainText() {
        assertNull(ConversationIdMention.parse("你好，继续上次的工作"))
    }

    @Test
    fun candidateIdsCoverBothPrefixForms() {
        assertEquals(listOf(fullId, uuid), ConversationIdMention.candidateIds(fullId))
        assertEquals(listOf(fullId, uuid), ConversationIdMention.candidateIds(uuid))
        assertEquals(emptyList<String>(), ConversationIdMention.candidateIds("  "))
    }
}
