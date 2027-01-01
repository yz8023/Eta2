package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.AgentModelFailure
import io.github.mangi.eta.agent.model.provider.AgentProviderClient
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.ipc.AgentEvent

/** 管理可替换的模型上下文；持久快照先提交，运行 transcript 始终追加。 */
internal class AgentContextSession(
    private val config: AgentModelClient.ModelConfig,
    private val messages: MutableList<AgentMessage>,
    private val systemCount: Int,
    private val operationId: String,
    private val provider: AgentProviderClient,
    private val runController: AgentRunController,
    private val onEvent: (AgentEvent) -> Unit,
    private val onContextSnapshot: (AgentContextSnapshot) -> Unit,
    private val transcriptSize: () -> Int = { 0 },
    private val roleplay: Boolean = false,
    private val mainToolsProvider: () -> List<AgentToolDefinition> = ::emptyList,
    private val mainSessionId: String = operationId,
    private val messageProjector: ((List<AgentMessage>) -> List<AgentMessage>)? = null,
    private val enableCacheReuse: Boolean = false,
    private val subagentsDigestProvider: (() -> String)? = null,
    private val summaryRetry: io.github.mangi.eta.agent.model.provider.AgentModelRetry =
        AgentContextSummarizer.defaultRetry(),
    private val useUnknownContextFallback: Boolean = true,
) {
    // A manually added model may omit its context limit. Keep auto compaction active with a
    // conservative estimate; a user-specified/catalogued limit always takes precedence.
    private val contextWindow = config.knownContextWindow
        ?: UNKNOWN_CONTEXT_WINDOW_TOKENS.takeIf {
            config.autoCompactionEnabled && useUnknownContextFallback
        }
    private var inputTokens: Int? = null
    private var compacted = false
    private var autoCompactionAttempted = false
    private var consumedSupplementCount = 0
    private var consumedUserTurns = (systemCount until messages.size).sumOf { index ->
        when (val message = messages[index]) {
            is AgentMessage.User -> 1
            is AgentMessage.Assistant -> message.summaryMeta?.compactedUserTurns ?: 0
            is AgentMessage.System,
            is AgentMessage.ToolResult,
            -> 0
        }
    }
    /** Raw user turns since the most recent successful compact, excluding archived summaries. */
    private var uncompactedUserTurns = messages.drop(systemCount).count {
        it is AgentMessage.User && !it.isTransientObservation
    }
    private var committedSnapshot: AgentContextSnapshot? = null

    fun snapshot(): AgentContextSnapshot? = committedSnapshot

    fun observeInputTokens(tokens: Int?) {
        tokens?.takeIf { it >= 0 }?.let { inputTokens = it }
    }

    fun observeEstimatedInputTokens(tokens: Int) {
        inputTokens = maxOf(inputTokens ?: 0, tokens.coerceAtLeast(0))
    }

    fun userAppended() {
        consumedUserTurns++
        consumedSupplementCount++
        uncompactedUserTurns++
    }

    private fun publishSnapshot(candidate: List<AgentMessage> = messages) {
        if (!compacted) return
        val snapshot = createSnapshot(candidate)
        snapshot.encode()
        onContextSnapshot(snapshot)
        committedSnapshot = snapshot
    }

    private fun createSnapshot(candidate: List<AgentMessage>): AgentContextSnapshot {
        val history = durableHistory(candidate)
        return AgentContextSnapshot(
            operationId = operationId,
            messages = history,
            coveredUserTurns = history.sumOf { it.compactedUserTurns },
            consumedUserTurns = consumedUserTurns,
            consumedSupplementCount = consumedSupplementCount,
            consumedTranscriptMessages = transcriptSize(),
        )
    }

    fun compact(force: Boolean = false, final: Boolean = false, retainRecentTail: Boolean = true) {
        val before = inputTokens
        if (SignedToolContext.hasPendingResponse(messages)) {
            if (force) {
                throw SignedToolContext.compactionFailure(messages)
            }
            return
        }
        val roundLimit = config.autoCompactionRoundLimit
        val roundTriggered = roundLimit > 0 && uncompactedUserTurns >= roundLimit
        val tokenTriggered = contextWindow != null && before != null &&
            before >= contextWindow * TRIGGER_RATIO
        if (!force && (
                (final && autoCompactionAttempted) ||
                    !config.autoCompactionEnabled ||
                    (!roundTriggered && !tokenTriggered) ||
                    !hasCompactableHistory()
                )
        ) {
            try {
                publishSnapshot()
            } catch (failure: Exception) {
                runController.throwIfCancelled()
                if (!final) throw failure
                committedSnapshot = createSnapshot(messages)
                onEvent(
                    AgentEvent.ContextCompaction(
                        operationId = operationId,
                        phase = AgentEvent.ContextCompaction.PHASE_FAILED,
                        tokensBefore = before,
                        reasonCode = "CONTEXT_CHECKPOINT_FAILED",
                    ),
                )
            }
            return
        }
        if (!force) autoCompactionAttempted = true
        val operation = java.util.UUID.randomUUID().toString()
        onEvent(AgentEvent.ContextCompaction(operation, AgentEvent.ContextCompaction.PHASE_STARTED, before))
        try {
            val outcome = AgentContextCompactor(
                config = config,
                provider = provider,
                controller = runController,
                roleplay = roleplay,
                mainTools = mainToolsProvider(),
                mainSessionId = mainSessionId,
                messageProjector = messageProjector,
                enableCacheReuse = enableCacheReuse,
                subagentsDigestProvider = subagentsDigestProvider,
                onProgress = { phase ->
                    onEvent(
                        AgentEvent.ContextCompaction(
                            operationId = operation,
                            phase = phase,
                            tokensBefore = before,
                        ),
                    )
                },
                summaryRetry = summaryRetry,
            ).compactWithOutcome(
                messages,
                systemCount,
                retainRecentTail = retainRecentTail,
            )
            val candidate = outcome.messages
            runController.throwIfCancelled()
            onEvent(
                AgentEvent.ContextCompaction(
                    operationId = operation,
                    phase = AgentEvent.ContextCompaction.PHASE_SAVING,
                    tokensBefore = before,
                ),
            )
            val wasCompacted = compacted
            compacted = true
            try {
                publishSnapshot(candidate)
            } catch (failure: Exception) {
                compacted = wasCompacted
                throw failure
            }
            messages.clear()
            messages.addAll(candidate)
            uncompactedUserTurns = candidate.drop(systemCount).count { message ->
                message is AgentMessage.User && !message.isTransientObservation
            }
            inputTokens = null
            onEvent(
                AgentEvent.ContextCompaction(
                    operationId = operation,
                    phase = AgentEvent.ContextCompaction.PHASE_COMPLETED,
                    tokensBefore = before,
                    usage = outcome.usage,
                    archiveId = outcome.archiveId,
                    summaryText = outcome.summaryText,
                    coveredUserTurns = outcome.coveredUserTurns,
                ),
            )
        } catch (failure: Exception) {
            runController.throwIfCancelled()
            val modelFailure = failure as? AgentModelFailure
            onEvent(
                AgentEvent.ContextCompaction(
                    operationId = operation,
                    phase = AgentEvent.ContextCompaction.PHASE_FAILED,
                    tokensBefore = before,
                    reasonCode = modelFailure?.code ?: "CONTEXT_SUMMARY_FAILED",
                    errorDetail = modelFailure?.message.orEmpty(),
                ),
            )
            when {
                final -> committedSnapshot = createSnapshot(messages)
                !force -> return
                else -> throw failure
            }
        }
    }

    private fun durableHistory(source: List<AgentMessage>): List<AgentModelClient.ConversationMessage> {
        val durable = source.subList(systemCount, source.size)
            .filterNot { it is AgentMessage.User && it.isTransientObservation }
        return AgentConversationCodec.transcript(durable, 0)
    }

    private fun hasCompactableHistory(): Boolean {
        val history = messages.drop(systemCount)
        if (!(1..history.size).any { end -> AgentContextCompactor.canSplit(history, end) }) return false
        val reducibleMessages = history.filterNot { it is AgentMessage.System }
        return AgentInputTokenEstimator.estimate(reducibleMessages, emptyList()) >=
            MIN_AUTO_COMPACTION_HISTORY_TOKENS
    }

    private companion object {
        const val UNKNOWN_CONTEXT_WINDOW_TOKENS = 16_000
        const val MIN_AUTO_COMPACTION_HISTORY_TOKENS = 2_000
        const val TRIGGER_RATIO = 0.75
    }
}
