package io.github.mangi.eta.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConversationHistoryAiGroupStoreTest {
    @Test
    fun storesOnlyBoundedNonblankGroupLabelsAcrossReads() {
        val context = RuntimeEnvironment.getApplication()
        val expected = mapOf(
            "conversation-one" to "拼多多",
            "conversation-two" to "模型与 API",
        )

        ConversationHistoryAiGroupStore.write(context, expected)

        assertEquals(expected, ConversationHistoryAiGroupStore.read(context))
    }
}
