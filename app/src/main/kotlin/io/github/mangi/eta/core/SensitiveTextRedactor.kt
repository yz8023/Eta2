package io.github.mangi.eta.core

/**
 * Best-effort masking for diagnostics only.
 *
 * This deliberately does not modify prompts or provider requests: changing a request can alter
 * its meaning and must be a separate, explicit privacy feature. Keep log sanitization centralized
 * so newly added diagnostic messages get the same protection by default.
 */
internal object SensitiveTextRedactor {
    private const val MASK = "***"

    private val jsonSecret = Regex(
        """(?i)("(?:k|key|x-api[-_]?key|api[-_]?key|access[-_]?token|refresh[-_]?token|id[-_]?token|token|secret|password|passwd|authorization|cookie|session(?:[-_]?id)?)"\s*:\s*)"[^"]*${'"'}""",
    )
    private val urlSecret = Regex(
        """(?i)([?&](?:k|key|token|secret|passwd|password|api[-_]?key|access[-_]?token|refresh[-_]?token|auth|session)=)[^&\s"'<>]+""",
    )
    private val keyValueSecret = Regex(
        """(?i)(\b(?:k|key|x-api[-_]?key|api[-_]?key|access[-_]?token|refresh[-_]?token|id[-_]?token|token|secret|password|passwd|authorization|auth|cookie|session(?:[-_]?id)?|magpie_web_\d+)\s*[=:]\s*)["']?[A-Za-z0-9_\-+/=.:]{8,}["']?""",
    )
    private val cookieHeader = Regex("""(?im)(\b(?:set-cookie|cookie)\s*:\s*)[^\r\n]+""")
    private val bearer = Regex("""(?i)(\bbearer\s+)[^\s,"'<>]+""")
    private val openAiKey = Regex("""(?i)\bsk-[A-Za-z0-9_-]{12,}\b""")
    private val githubToken = Regex("""\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})\b""")
    private val googleApiKey = Regex("""\bAIza[0-9A-Za-z_-]{30,}\b""")
    private val privateKeyBlock = Regex(
        """(?s)-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*?-----END [A-Z0-9 ]*PRIVATE KEY-----""",
    )
    private val environmentSecret = Regex(
        """(?i)(\b[A-Z][A-Z0-9_]{2,}\s*=\s*)[A-Za-z0-9_\-+/=]{20,}""",
    )
    private val email = Regex("""(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b""")
    private val mainlandMobile = Regex("""(?<!\d)(?:\+?86[- ]?)?1[3-9]\d(?:[- ]?\d){8}(?!\d)""")
    private val mainlandIdentity = Regex("""(?<!\d)\d{17}[\dXx](?!\d)""")
    private val longHex = Regex("""\b[0-9a-fA-F]{32,}\b""")

    fun redact(value: String): String {
        var result = value
        result = jsonSecret.replace(result) { match -> match.groupValues[1] + "\"$MASK\"" }
        result = urlSecret.replace(result) { match -> match.groupValues[1] + MASK }
        result = keyValueSecret.replace(result) { match -> match.groupValues[1] + MASK }
        result = cookieHeader.replace(result) { match -> match.groupValues[1] + MASK }
        result = bearer.replace(result) { match -> match.groupValues[1] + MASK }
        result = openAiKey.replace(result, MASK)
        result = githubToken.replace(result, MASK)
        result = googleApiKey.replace(result, MASK)
        result = privateKeyBlock.replace(result, MASK)
        result = environmentSecret.replace(result) { match -> match.groupValues[1] + MASK }
        result = email.replace(result, MASK)
        result = mainlandMobile.replace(result, MASK)
        result = mainlandIdentity.replace(result, MASK)
        return longHex.replace(result, MASK)
    }
}
