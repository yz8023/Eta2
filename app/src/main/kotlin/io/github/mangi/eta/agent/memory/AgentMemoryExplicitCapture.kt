package io.github.mangi.eta.agent.memory

import io.github.mangi.eta.data.repository.AgentMemoryRepository
import io.github.mangi.eta.data.repository.AgentMemoryWriteResult

internal enum class AgentMemoryCaptureStatus {
    NOT_EXPLICIT,
    ALREADY_PRESENT,
    SAVED,
    CONFLICT,
    FAILED,
}

internal data class AgentMemoryCaptureOutcome(
    val status: AgentMemoryCaptureStatus,
    val revision: String = "",
)

/**
 * Zero-model-call fallback for clear, user-authored requests to remember a lasting preference.
 * Ordinary conversation stays model-decided; this only captures explicit durable instructions.
 */
internal object AgentMemoryExplicitCapture {
    fun capture(prompt: String): AgentMemoryCaptureOutcome {
        val preference = extractPreference(prompt)
            ?: return AgentMemoryCaptureOutcome(AgentMemoryCaptureStatus.NOT_EXPLICIT)
        return try {
            repeat(MAX_REVISION_RETRIES) {
                val current = AgentMemoryRepository.snapshot()
                val updated = mergeIntoCore(current.content, preference)
                if (updated == current.content) {
                    return AgentMemoryCaptureOutcome(
                        AgentMemoryCaptureStatus.ALREADY_PRESENT,
                        current.revision,
                    )
                }
                when (val write = AgentMemoryRepository.replaceAllIfRevision(updated, current.revision)) {
                    is AgentMemoryWriteResult.Success ->
                        return AgentMemoryCaptureOutcome(
                            AgentMemoryCaptureStatus.SAVED,
                            write.snapshot.revision,
                        )
                    is AgentMemoryWriteResult.Conflict -> Unit
                }
            }
            AgentMemoryCaptureOutcome(AgentMemoryCaptureStatus.CONFLICT)
        } catch (_: Exception) {
            AgentMemoryCaptureOutcome(AgentMemoryCaptureStatus.FAILED)
        }
    }

    internal fun extractPreference(prompt: String): String? {
        if (prompt.isBlank() || prompt.length > MAX_PROMPT_CHARS || SECRET_OR_PERSONAL_DATA.containsMatchIn(prompt)) {
            return null
        }
        val durableSentences = prompt
            .split(SENTENCE_BOUNDARY)
            .map(String::trim)
            .filter { sentence ->
                sentence.isNotBlank() &&
                    DURABLE_INTENT.containsMatchIn(sentence) &&
                    !ONE_TIME_CONTEXT.containsMatchIn(sentence)
            }
        if (durableSentences.isEmpty()) return null
        val preference = durableSentences
            .take(MAX_CAPTURED_SENTENCES)
            .joinToString("；")
            .replace(LEADING_REMEMBER_WORDING, "")
            .trim()
            .trim('。', '！', '？', '!', '?', '，', ',')
        if (preference.length !in MIN_CAPTURE_CHARS..MAX_CAPTURE_CHARS) return null
        return preference
    }

    internal fun mergeIntoCore(existing: String, preference: String): String {
        val normalizedPreference = normalize(preference)
        if (normalizedPreference.isEmpty() || normalize(existing).contains(normalizedPreference)) {
            return existing
        }
        val lines = existing.split('\n').toMutableList()
        val coreStart = lines.indexOfFirst { it.trim() == CORE_HEADING }
        if (coreStart < 0) {
            val prefix = existing.trimEnd()
            return if (prefix.isEmpty()) {
                "$CORE_HEADING\n- 用户明确要求：$preference"
            } else {
                "$prefix\n\n$CORE_HEADING\n- 用户明确要求：$preference"
            }
        }
        val coreEnd = ((coreStart + 1) until lines.size)
            .firstOrNull { index -> lines[index].startsWith("# ") }
            ?: lines.size
        val coreBody = lines.subList(coreStart + 1, coreEnd)
        if (normalize(coreBody.joinToString("\n")).contains(normalizedPreference)) return existing
        lines.add(coreEnd, "- 用户明确要求：$preference")
        return lines.joinToString("\n")
    }

    private fun normalize(value: String): String =
        value.lowercase().filterNot { it.isWhitespace() }.filterNot { it in NORMALIZATION_PUNCTUATION }

    private val SENTENCE_BOUNDARY = Regex("(?<=[。！？!?])\\s*|\\n")
    private val DURABLE_INTENT = Regex(
        "记住|以后|每次|固定|默认|习惯|偏好|常用|经常|总是|不要再|保存到|保存目录|保存路径",
    )
    private val ONE_TIME_CONTEXT = Regex("这次|本次|刚刚|今天|临时|一次性|当前任务")
    private val SECRET_OR_PERSONAL_DATA = Regex(
        "(?i)(?:api[_ -]?(?:key|secret)|access[_ -]?(?:token|key)|client[_ -]?secret|" +
            "refresh[_ -]?token|\\bbearer\\s+|\\btoken\\b|\\bsecret\\b|\\bpassword\\b|\\bpasswd\\b|" +
            "private[_ -]?key|sk-[a-z0-9]{12,}|" +
            "\\b(?:gh[pousr]_|github_pat_|glpat-|xox[baprs]-)[a-z0-9_-]{16,}\\b|" +
            "\\bAKIA[0-9A-Z]{16}\\b|\\bAIza[a-z0-9_-]{30,}\\b|" +
            "\\beyJ[a-z0-9_-]{10,}\\.[a-z0-9_-]{10,}(?:\\.[a-z0-9_-]{10,})?\\b|" +
            "密码|验证码|私钥|身份证|银行卡|信用卡|手机号|cookie|" +
            "[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}|" +
            "(?<!\\d)1[3-9]\\d{9}(?!\\d)|(?<!\\d)\\d{17}[\\dXx](?!\\d))",
    )
    private val LEADING_REMEMBER_WORDING = Regex("^(?:请)?(?:记住|记下|记录)[:：，,\\s]*")
    private val NORMALIZATION_PUNCTUATION = setOf(
        ' ', '\t', '\r', '\n', '，', ',', '。', '.', '；', ';', '：', ':',
        '！', '!', '？', '?', '“', '”', '"', '\'', '、',
    )

    private const val CORE_HEADING = "# 核心记忆"
    private const val MAX_PROMPT_CHARS = 2_000
    private const val MIN_CAPTURE_CHARS = 4
    private const val MAX_CAPTURE_CHARS = 320
    private const val MAX_CAPTURED_SENTENCES = 3
    private const val MAX_REVISION_RETRIES = 2
}
