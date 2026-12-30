package io.github.mangi.eta.agent.model.provider

/** Version shape used by the versioned Codex Responses profile. */
internal object CodexClientVersion {
    const val BASELINE = "0.179.0"

    fun userAgent(version: String = BASELINE): String =
        "codex_cli_rs/$version (Ubuntu 24.04; x86_64) codex-cli"

    internal fun compare(left: String, right: String): Int {
        val leftParts = left.split('.').map { it.toIntOrNull() ?: 0 }
        val rightParts = right.split('.').map { it.toIntOrNull() ?: 0 }
        for (index in 0 until maxOf(leftParts.size, rightParts.size)) {
            val diff = leftParts.getOrElse(index) { 0 } - rightParts.getOrElse(index) { 0 }
            if (diff != 0) return diff
        }
        return 0
    }
}
