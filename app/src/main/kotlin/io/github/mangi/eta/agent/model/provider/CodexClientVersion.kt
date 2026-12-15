package io.github.mangi.eta.agent.model.provider

import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 严格中转站（如 Keyruo）只放行「最新官方 Codex 客户端」。
 *
 * 2026-12-14 起 Keyruo 把门禁抬到最新版：`codex_cli_rs/0.150.x` 与 `0.160.x`
 * 返回 `403 client_not_allowed`，`0.170.0` 起才放行。版本从 npm registry 协商，
 * 失败时回退基线，避免硬编码版本过期后再次被整站拒绝。
 */
internal object CodexClientVersion {
    const val BASELINE = "0.177.4"

    private const val REGISTRY_URL = "https://registry.npmjs.org/@openai/codex/latest"
    private const val SUCCESS_TTL_MS = 10 * 60_000L
    private const val FAILURE_COOLDOWN_MS = 30_000L
    private val VERSION = Regex("^\\d+\\.\\d+\\.\\d+$")

    @Volatile
    private var resolved: String = BASELINE

    @Volatile
    private var nextAttemptAtMs: Long = 0L

    @Volatile
    private var inflight: Boolean = false

    val current: String get() = resolved

    fun userAgent(version: String = current): String =
        "codex_cli_rs/$version (Windows 11; x86_64) codex-cli"

    /** 后台协商，不阻塞模型请求；同一时刻只保留一个在途任务。 */
    fun refreshAsync() {
        val now = System.currentTimeMillis()
        if (now < nextAttemptAtMs || inflight) return
        nextAttemptAtMs = now + FAILURE_COOLDOWN_MS
        inflight = true
        Thread({
            try {
                val request = Request.Builder().url(REGISTRY_URL).get().build()
                AgentHttpClient.client.newBuilder()
                    .callTimeout(5, TimeUnit.SECONDS)
                    .build()
                    .newCall(request)
                    .execute()
                    .use { response ->
                        if (!response.isSuccessful) return@use
                        val remote = JSONObject(response.body.string()).optString("version").trim()
                        if (VERSION.matches(remote) && compare(remote, resolved) > 0) {
                            resolved = remote
                        }
                        nextAttemptAtMs = System.currentTimeMillis() + SUCCESS_TTL_MS
                    }
            } catch (_: Throwable) {
                // 协商失败不影响对话，继续使用基线版本。
            } finally {
                inflight = false
            }
        }, "codex-version-refresh").start()
    }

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
