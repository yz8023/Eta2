package io.github.mangi.eta.ui.state

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraph
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphBuilder
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphCodec
import io.github.mangi.eta.agent.memory.ConversationKnowledgeGraphSourceBatch
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.data.db.ConversationKnowledgeGraphEntity
import io.github.mangi.eta.data.db.EtaDatabase
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ConversationKnowledgeGraphUiState(
    val conversationId: String? = null,
    val graph: ConversationKnowledgeGraph? = null,
    val isLoading: Boolean = false,
    val isSyncing: Boolean = false,
    val hasError: Boolean = false,
)

/** Stores one user-requested local graph snapshot per conversation. */
internal class ConversationKnowledgeGraphStore(
    context: Context,
    private val scope: CoroutineScope,
    private val loadMessages: suspend (String) -> ConversationKnowledgeGraphSourceBatch,
) {
    private val appContext = context.applicationContext
    private val requestGeneration = AtomicLong(0L)

    var state by mutableStateOf(ConversationKnowledgeGraphUiState())
        private set

    fun open(conversationId: String?) {
        val id = conversationId?.takeIf(String::isNotBlank)
        if (id == null) {
            requestGeneration.incrementAndGet()
            state = ConversationKnowledgeGraphUiState()
            return
        }
        if (
            state.conversationId == id &&
            (state.isLoading || state.isSyncing)
        ) return
        val generation = requestGeneration.incrementAndGet()
        state = ConversationKnowledgeGraphUiState(conversationId = id, isLoading = true)
        scope.launch(Dispatchers.IO) {
            val loaded = runCatching {
                val row = EtaDatabase.get(appContext).conversationDao().conversationKnowledgeGraph(id)
                val graph = row?.let { ConversationKnowledgeGraphCodec.decode(it.graphJson) }
                check(row == null || graph != null) { "云图缓存格式无效，请重新同步" }
                graph
            }
            withContext(Dispatchers.Main) {
                if (requestGeneration.get() != generation) return@withContext
                state = ConversationKnowledgeGraphUiState(
                    conversationId = id,
                    graph = loaded.getOrNull(),
                    hasError = loaded.isFailure,
                )
                loaded.exceptionOrNull()?.let { error ->
                    AndroidAgentLogger.warnThrottled("conversation_graph_load_failed") {
                        "Conversation graph load failed: type=${error.safeLogType()}"
                    }
                }
            }
        }
    }

    fun sync(conversationId: String?) {
        val id = conversationId?.takeIf(String::isNotBlank) ?: return
        if (state.conversationId != id || state.isLoading || state.isSyncing) return
        val generation = requestGeneration.incrementAndGet()
        val previousGraph = state.graph.takeIf { state.conversationId == id }
        state = ConversationKnowledgeGraphUiState(
            conversationId = id,
            graph = previousGraph,
            isSyncing = true,
        )
        scope.launch(Dispatchers.IO) {
            try {
                val source = loadMessages(id)
                val graph = ConversationKnowledgeGraphBuilder.build(
                    messages = source.messages,
                    totalSourceMessageCount = source.totalMessageCount,
                )
                EtaDatabase.get(appContext).conversationDao().insertConversationKnowledgeGraph(
                    ConversationKnowledgeGraphEntity(
                        conversationId = id,
                        graphJson = ConversationKnowledgeGraphCodec.encode(graph),
                        syncedAt = graph.syncedAtMillis,
                        sourceMessageCount = graph.sourceMessageCount,
                    ),
                )
                withContext(Dispatchers.Main) {
                    if (requestGeneration.get() != generation) return@withContext
                    state = ConversationKnowledgeGraphUiState(conversationId = id, graph = graph)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                AndroidAgentLogger.warnThrottled("conversation_graph_sync_failed") {
                    "Conversation graph sync failed: type=${error.safeLogType()}"
                }
                withContext(Dispatchers.Main) {
                    if (requestGeneration.get() != generation) return@withContext
                    state = ConversationKnowledgeGraphUiState(
                        conversationId = id,
                        graph = previousGraph,
                        hasError = true,
                    )
                }
            }
        }
    }
}
