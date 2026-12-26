package io.github.mangi.eta.agent.runtime

import io.github.mangi.eta.config.AgentAuthorizationMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.ArrayDeque
import java.util.LinkedHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal class AgentRunController {
    private val resources = CopyOnWriteArraySet<CancellableResource>()

    @Volatile
    private var cancelled = false

    val isCancelled: Boolean
        get() = cancelled

    private val lock = ReentrantLock()
    private val pauseCondition = lock.newCondition()
    private val steeringMessages = ArrayDeque<String>()
    private var acceptingSteering = true
    private var activeUserQuestionId: String? = null
    private var activeUserQuestionAnswer: String? = null
    private var activeUserQuestionAutoAnswer: String? = null
    private var activeUserQuestionFingerprint: String? = null
    private var activeUserQuestionAutoAuthorized = false
    private val answeredUserQuestions = LinkedHashMap<String, CachedUserQuestionAnswer>()
    private var lastResolvedUserQuestionId: String? = null
    private var lastResolvedUserQuestionAnswer: String? = null
    private var lastResolvedUserQuestionAutoAuthorized = false
    @Volatile
    private var paused = false

    val isPaused: Boolean
        get() = paused

    fun cancel() {
        lock.withLock {
            cancelled = true
            acceptingSteering = false
            steeringMessages.clear()
            activeUserQuestionId = null
            activeUserQuestionAnswer = null
            activeUserQuestionAutoAnswer = null
            activeUserQuestionFingerprint = null
            activeUserQuestionAutoAuthorized = false
            answeredUserQuestions.clear()
            lastResolvedUserQuestionId = null
            lastResolvedUserQuestionAnswer = null
            lastResolvedUserQuestionAutoAuthorized = false
            paused = false
            pauseCondition.signalAll()
        }
        resources.forEach { resource ->
            runCatching { resource.cancel() }
        }
    }

    /**
     * 将补充指令排入下一个 turn。steering 不取消当前模型请求或工具批次。
     */
    fun steer(text: String): Boolean {
        val prompt = text.trim()
        if (prompt.isBlank()) return false
        lock.withLock {
            if (cancelled || !acceptingSteering) return false
            steeringMessages.addLast(prompt)
        }
        return true
    }

    /** 默认逐条消费，避免后来的补充指令越过前一条的模型回合。 */
    fun pollSteeringMessage(): String? =
        lock.withLock { steeringMessages.pollFirst() }

    /**
     * 自然结束前原子地消费最后一条 steering；若队列为空则永久关闭本 run 的接收入口。
     * 这样 Service 不会在 loop 已返回后仍把补充指令误报为已接收。
     */
    fun pollSteeringOrSeal(): String? =
        lock.withLock {
            steeringMessages.pollFirst()?.let { return it }
            acceptingSteering = false
            null
        }

    /**
     * Register before publishing the question card so a fast tap cannot race the waiter startup.
     */
    fun prepareUserQuestion(
        questionId: String,
        autoAuthorizationOptionId: String? = null,
        authorizationMode: AgentAuthorizationMode = AgentAuthorizationMode.ASK_EVERY_TIME,
        questionFingerprint: String? = null,
    ) {
        require(questionId.isNotBlank())
        lock.withLock {
            if (cancelled) throw AgentRunCancelledException()
            if (activeUserQuestionId == questionId) return
            check(activeUserQuestionId == null) { "Only one user question can wait in a run" }
            activeUserQuestionId = questionId
            val autoAnswer = autoAuthorizationOptionId
                ?.trim()
                ?.takeIf(String::isNotBlank)
            val cachedAnswer = questionFingerprint
                ?.takeIf(String::isNotBlank)
                ?.let(answeredUserQuestions::get)
            activeUserQuestionAutoAnswer = autoAnswer
            activeUserQuestionFingerprint = questionFingerprint
            activeUserQuestionAnswer = cachedAnswer?.optionId
                ?: autoAnswer.takeIf { authorizationMode == AgentAuthorizationMode.AUTHORIZE_ALL }
            activeUserQuestionAutoAuthorized = when {
                cachedAnswer != null -> cachedAnswer.autoAuthorized
                activeUserQuestionAnswer != null -> true
                else -> false
            }
        }
    }

    /**
     * Ask-user tool waits inside the active run so the chosen answer returns to the same tool call.
     * Timeout or cancellation never supplies an affirmative default.
     */
    fun awaitUserQuestion(questionId: String, timeoutMs: Long): String? {
        require(questionId.isNotBlank())
        val timeoutNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs.coerceAtLeast(1L))
        val deadline = System.nanoTime() + timeoutNanos
        return lock.withLock {
            if (cancelled) throw AgentRunCancelledException()
            if (activeUserQuestionId == null) {
                activeUserQuestionId = questionId
                activeUserQuestionAnswer = null
                activeUserQuestionAutoAnswer = null
                activeUserQuestionFingerprint = null
                activeUserQuestionAutoAuthorized = false
            } else {
                check(activeUserQuestionId == questionId) { "A different user question is already waiting" }
            }
            try {
                while (
                    !cancelled &&
                    activeUserQuestionId == questionId &&
                    activeUserQuestionAnswer == null
                ) {
                    val remainingNanos = deadline - System.nanoTime()
                    if (remainingNanos <= 0L) return@withLock null
                    try {
                        pauseCondition.awaitNanos(remainingNanos)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        cancelled = true
                    }
                }
                if (cancelled) throw AgentRunCancelledException()
                val answer = activeUserQuestionAnswer
                if (answer != null) {
                    rememberUserQuestionAnswer(
                        fingerprint = activeUserQuestionFingerprint,
                        optionId = answer,
                        autoAuthorized = activeUserQuestionAutoAuthorized,
                    )
                    lastResolvedUserQuestionId = questionId
                    lastResolvedUserQuestionAnswer = answer
                    lastResolvedUserQuestionAutoAuthorized = activeUserQuestionAutoAuthorized
                }
                answer
            } finally {
                if (activeUserQuestionId == questionId) {
                    activeUserQuestionId = null
                    activeUserQuestionAnswer = null
                    activeUserQuestionAutoAnswer = null
                    activeUserQuestionFingerprint = null
                    activeUserQuestionAutoAuthorized = false
                }
            }
        }
    }

    /** 切换到“授权全部”时，解除已显示且已判定为可自动授权的待答卡片。 */
    fun updateAuthorizationMode(mode: AgentAuthorizationMode): Boolean {
        if (mode != AgentAuthorizationMode.AUTHORIZE_ALL) return false
        return lock.withLock {
            val autoAnswer = activeUserQuestionAutoAnswer
            if (
                cancelled ||
                activeUserQuestionId == null ||
                activeUserQuestionAnswer != null ||
                autoAnswer.isNullOrBlank()
            ) {
                return@withLock false
            }
            activeUserQuestionAnswer = autoAnswer
            activeUserQuestionAutoAuthorized = true
            pauseCondition.signalAll()
            true
        }
    }

    fun clearUserQuestion(questionId: String) {
        if (questionId.isBlank()) return
        lock.withLock {
            if (activeUserQuestionId == questionId) {
                activeUserQuestionId = null
                activeUserQuestionAnswer = null
                activeUserQuestionAutoAnswer = null
                activeUserQuestionFingerprint = null
                activeUserQuestionAutoAuthorized = false
                pauseCondition.signalAll()
            }
        }
    }

    fun answerUserQuestion(questionId: String, optionId: String): Boolean {
        val answer = optionId.trim()
        if (questionId.isBlank() || answer.isBlank() || answer.length > 128) return false
        return lock.withLock {
            if (
                cancelled ||
                activeUserQuestionId != questionId ||
                activeUserQuestionAnswer != null
            ) {
                return@withLock false
            }
            activeUserQuestionAnswer = answer
            activeUserQuestionAutoAuthorized = false
            pauseCondition.signalAll()
            true
        }
    }

    fun wasLastUserQuestionAutoAuthorized(questionId: String, optionId: String): Boolean =
        lock.withLock {
            lastResolvedUserQuestionId == questionId &&
                lastResolvedUserQuestionAnswer == optionId &&
                lastResolvedUserQuestionAutoAuthorized
        }

    private fun rememberUserQuestionAnswer(
        fingerprint: String?,
        optionId: String,
        autoAuthorized: Boolean,
    ) {
        val key = fingerprint?.takeIf(String::isNotBlank) ?: return
        answeredUserQuestions[key] = CachedUserQuestionAnswer(optionId, autoAuthorized)
        while (answeredUserQuestions.size > MAX_CACHED_USER_QUESTIONS) {
            val oldest = answeredUserQuestions.entries.iterator()
            if (!oldest.hasNext()) break
            oldest.next()
            oldest.remove()
        }
    }

    private data class CachedUserQuestionAnswer(
        val optionId: String,
        val autoAuthorized: Boolean,
    )

    companion object {
        private const val MAX_CACHED_USER_QUESTIONS = 64
    }

    val hasPendingSteering: Boolean
        get() = lock.withLock { steeringMessages.isNotEmpty() }

    /**
     * 暂停执行：后续 [throwIfCancelled] 调用会阻塞挂起，直到 [resume] 或 [cancel]。
     * 在工作线程的检查点调用，不会阻塞调用方线程。
     */
    fun pause() {
        lock.withLock { paused = true }
    }

    /**
     * 恢复执行：唤醒被 [throwIfCancelled] 阻塞的工作线程，从挂起点继续。
     */
    fun resume() {
        lock.withLock {
            paused = false
            pauseCondition.signalAll()
        }
    }

    /**
     * 检查点：若已取消则抛异常；若已暂停则阻塞挂起直到恢复或取消。
     * 在 agent 循环的每轮/每步调用，实现暂停可恢复、取消即终止。
     */
    fun throwIfCancelled() {
        lock.withLock {
            while (paused && !cancelled) {
                try {
                    pauseCondition.await()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    cancelled = true
                }
            }
        }
        if (cancelled) throw AgentRunCancelledException()
    }

    fun awaitRetryDelay(delayMs: Long) {
        throwIfCancelled()
        val cancelledLatch = CountDownLatch(1)
        val binding = register { cancelledLatch.countDown() }
        try {
            cancelledLatch.await(delayMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw AgentRunCancelledException()
        } finally {
            binding.close()
        }
        throwIfCancelled()
    }

    fun register(cancel: () -> Unit): ResourceBinding {
        val resource = CancellableResource(cancel)
        resources.add(resource)
        if (cancelled) resource.cancel()
        return ResourceBinding { resources.remove(resource) }
    }

    inner class ResourceBinding internal constructor(private val closeBlock: () -> Unit) {
        fun close() {
            closeBlock()
        }
    }

    private class CancellableResource(private val cancelBlock: () -> Unit) {
        private val cancelled = AtomicBoolean(false)

        fun cancel() {
            if (cancelled.compareAndSet(false, true)) cancelBlock()
        }
    }
}

internal class AgentRunCancelledException : RuntimeException("Agent run cancelled")
