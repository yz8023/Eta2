package io.github.mangi.eta.agent.model.provider

/**
 * Codex 兼容预设使用的静态协议标识。
 *
 * 不查询 npm，也不把“最新官方客户端版本”自动写入 Eta2 请求头。服务商是否允许第三方客户端，
 * 应由其公开支持范围决定；更换请求头不能把 Eta2 变成官方 Codex 客户端。
 */
internal object CodexClientVersion {
    const val BASELINE = "0.178.0"

    fun userAgent(version: String = BASELINE): String =
        "codex_cli_rs/$version (Windows 11; x86_64) codex-cli"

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
