package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.R
import io.github.mangi.eta.core.AppStrings
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import javax.net.ssl.SSLException

/** Provider 边界只分类失败；重试预算与上下文由 Loop 持有。 */
internal class AgentModelFailure(
    val code: String,
    val retryable: Boolean,
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause) {
    companion object {
        private val transientStatus = setOf(408, 429, 500, 502, 503, 504, 524, 529)
        private val permanentCodes = setOf(
            "insufficient_quota", "quota_exceeded", "billing_error", "usage_limit_reached",
            "gousagelimiterror", "freeusagelimiterror",
            "subscription_sharing_usage_limit_exceeded",
            "subscription_sharing_workplace_individual_usage_limit_exceeded",
        )
        private val permanentMessageHints = listOf(
            "insufficient_quota",
            "quota exceeded",
            "out of budget",
            "billing",
            "usage limit",
            "available balance",
            "gousagelimiterror",
            "freeusagelimiterror",
        )
        /** 统一按小写规范化匹配，避免供应商/网关大小写与 `_error` 后缀差异漏判瞬态重试。 */
        private val transientCodes = setOf(
            "rate_limit_exceeded", "rate_limit_error", "too_many_requests",
            "overloaded", "overloaded_error", "model_overloaded", "capacity_exceeded", "slow_down",
            "server_error", "internal_server_error", "internal_error", "api_error",
            "provider_unavailable", "service_unavailable", "service_unavailable_error", "upstream_unavailable",
            "upstream_error", "upstream_stream_read_error", "bad_gateway", "gateway_timeout",
            "upstream_http2_stream_error",
            "request_timeout", "timeout",
            "gateway_concurrency_limit", "concurrency_limit",
            "resource_exhausted", "unavailable", "internal", "deadline_exceeded", "aborted",
        )
        private val transientMessagePattern = Regex(
            listOf(
                "overloaded",
                "server_busy",
                "servers are currently busy",
                "currently experiencing high demand",
                "model is at capacity",
                "rate.?limit",
                "concurren(?:cy|t).{0,48}(?:limit|capacity|requests?)",
                "(?:limit|capacity).{0,48}(?:concurren(?:cy|t)|parallel)",
                "too many concurrent requests",
                "maximum (?:number of )?concurrent requests",
                "too many requests",
                "service.?(?:is.?)?(?:temporarily.?)?unavailable",
                "provider.?(?:is.?)?temporarily.?unavailable",
                "upstream.?(?:sse.?)?(?:stream|request).?failed",
                "unable to forward upstream",
                "stream disconnected before completion",
                "stream was interrupted",
                "connection.?(?:closed|reset|lost|refused)",
                "socket hang up",
                "please retry your request",
                "try your request again",
                "you can retry your request",
            ).joinToString("|"),
            RegexOption.IGNORE_CASE,
        )
        private val thirdPartyPolicyPattern = Regex(
            listOf(
                "third[ -]party.{0,40}(?:client|application|app|proxy|traffic|request)",
                "low[ -]quality.{0,40}(?:traffic|request)",
                "第三方.{0,24}(?:客户端|应用|代理|流量|调用)",
                "低质量.{0,24}(?:流量|请求)",
                "自动封号",
                "免封保留",
            ).joinToString("|"),
            RegexOption.IGNORE_CASE,
        )
        private val nonOverflowPattern = Regex(
            "rate.?limit|too many requests|throttling|service.?unavailable|overloaded",
            RegexOption.IGNORE_CASE,
        )
        private val overflowCodes = setOf(
            "context_length_exceeded",
            "context_window_exceeded",
            "model_context_window_exceeded",
            "prompt_too_long",
            "input_too_long",
            "request_too_large",
        )
        private val overflowMessagePattern = Regex(
            listOf(
                "maximum context length",
                "prompt (?:is )?too long",
                "prompt exceeds max length",
                "input is too long",
                "exceeds the context window",
                "context window exceeded",
                "context window exceeds",
                "model_context_window_exceeded",
                "exceeded model token limit",
                "token limit exceeded",
                "too many tokens",
                "request payload size exceeds",
                "decoded body exceeds \\d+ bytes",
                "range of input length should be",
                "(?:input|total|prompt) token(?: count)?.*exceed",
                "exceeds the maximum.*input tokens",
            ).joinToString("|"),
            RegexOption.IGNORE_CASE,
        )

        private val invalidApiKeyReasons = setOf("API_KEY_INVALID", "API_KEY_EXPIRED")

        fun http(status: Int, body: String, includeParameterDetails: Boolean = false): AgentModelFailure {
            val error = try {
                val root = JSONObject(body)
                root.optJSONObject("error") ?: root
            } catch (_: org.json.JSONException) {
                null
            }
            authenticationFailure(error)?.let { return it }
            clientGateFailure(error, body)?.let { return it }
            upstreamClientPolicyFailure(body, status)?.let { return it }
            if (isContextOverflow(error, status)) return AgentModelFailure(
                "CONTEXT_OVERFLOW",
                false,
                AppStrings.get(R.string.model_err_context_overflow, "模型上下文超过容量限制。"),
            )
            accountStatusFailure(error)?.let { return it }
            val permanent = isPermanent(error, body)
            if (status == 400 && includeParameterDetails && !permanent) {
                ProviderParameterDiagnostics.describe(error)?.let { details ->
                    return AgentModelFailure(
                        "HTTP_400",
                        false,
                        AppStrings.get(
                            R.string.model_err_http_400_details,
                            "模型请求参数无效（HTTP 400；%1\$s），请检查模型配置。",
                            details,
                        ),
                    )
                }
            }
            val baseMessage = if (permanent) {
                AppStrings.get(
                    R.string.model_err_http_quota,
                    "模型接口额度或计费受限（HTTP %1\$d），请检查服务商账户。",
                    status,
                )
            } else when (status) {
                400 -> AppStrings.get(R.string.model_err_http_400, "模型请求参数无效（HTTP 400），请检查模型配置。")
                401 -> AppStrings.get(R.string.model_err_http_401, "模型接口认证失败（HTTP 401），请检查 API Key。")
                403 -> AppStrings.get(R.string.model_err_http_403, "模型接口拒绝访问（HTTP 403），请检查账户与模型权限。")
                404 -> AppStrings.get(R.string.model_err_http_404, "模型接口或模型不存在（HTTP 404），请检查接口地址与模型名称。")
                429 -> AppStrings.get(R.string.model_err_http_429, "模型接口暂时限流（HTTP 429）。")
                else -> AppStrings.get(R.string.model_err_http_other, "模型接口返回 HTTP %1\$d", status)
            }
            return AgentModelFailure(
                code = "HTTP_$status",
                retryable = (status in transientStatus || transientMessagePattern.containsMatchIn(body)) &&
                    !permanent,
                // 400 的参数诊断已单独脱敏；其余状态附带结构化错误码，避免只显示“HTTP 429”而看不到原因。
                message = if (status == 400) baseMessage else appendDetail(baseMessage, providerDetail(error)),
            )
        }

        fun stream(error: JSONObject, message: String): AgentModelFailure {
            authenticationFailure(error)?.let { return it }
            clientGateFailure(error, error.toString())?.let { return it }
            upstreamClientPolicyFailure(error.optString("message"), null)?.let { return it }
            if (isContextOverflow(error)) return AgentModelFailure(
                "CONTEXT_OVERFLOW",
                false,
                AppStrings.get(R.string.model_err_context_overflow, "模型上下文超过容量限制。"),
            )
            val codes = listOf(
                error.optString("code"),
                error.optString("type"),
                error.optString("status"),
                error.optJSONObject("metadata")?.optString("error_type").orEmpty(),
            ).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val errorMessage = error.optString("message")
            return AgentModelFailure(
                code = "PROVIDER_STREAM_ERROR",
                retryable = !isPermanent(error, errorMessage) &&
                    (codes.any { it in transientCodes || it.toIntOrNull() in transientStatus } ||
                        transientMessagePattern.containsMatchIn(errorMessage)),
                message = message,
            )
        }

        fun incompleteStream(message: String) = AgentModelFailure("STREAM_INCOMPLETE", true, message)

        fun transport(failure: Exception): AgentModelFailure? = when (failure) {
            is AgentModelFailure -> failure
            is InterruptedIOException -> AgentModelFailure(
                "MODEL_TIMEOUT",
                true,
                AppStrings.get(
                    R.string.model_err_timeout,
                    "模型请求等待超时（连接或写入超时，或读取响应等待超过 %1\$d 分钟）。",
                    AgentHttpClient.MODEL_READ_TIMEOUT_MS / 60_000,
                ),
                failure,
            )
            is SSLException, is ProtocolException -> null
            is IOException -> AgentModelFailure(
                "MODEL_CONNECTION_FAILED",
                true,
                AppStrings.get(
                    R.string.model_err_connection_failed,
                    "模型连接中断或暂时无法建立，请检查网络与服务商状态。",
                ),
                failure,
            )
            else -> null
        }

        private fun isContextOverflow(error: JSONObject?, status: Int? = null): Boolean {
            if (status == 413) return true
            if (error == null) return false
            val code = error.optString("code").trim().lowercase()
            val type = error.optString("type").trim().lowercase()
            if (code in overflowCodes || type in overflowCodes) return true
            val message = error.optString("message")
            if (message.isBlank() || nonOverflowPattern.containsMatchIn(message)) return false
            return overflowMessagePattern.containsMatchIn(message)
        }

        private fun authenticationFailure(error: JSONObject?): AgentModelFailure? {
            if (error == null) return null
            val details = error.optJSONArray("details")
            val invalidKey = (0 until (details?.length() ?: 0)).any { index ->
                details?.optJSONObject(index)?.optString("reason") in invalidApiKeyReasons
            }
            return if (invalidKey || error.optString("status") == "UNAUTHENTICATED") {
                AgentModelFailure(
                    "PROVIDER_AUTH_FAILED",
                    false,
                    AppStrings.get(R.string.model_err_auth_failed, "模型接口认证失败，请检查 API Key。"),
                )
            } else null
        }

        /** 服务商明确返回的客户端或接口门禁错误；这类策略限制不应自动重试。 */
        private fun clientGateFailure(error: JSONObject?, body: String): AgentModelFailure? {
            val code = error?.optString("code").orEmpty().ifBlank { topLevelString(body, "code") }
                .trim().lowercase()
            if (code != "client_not_allowed" && code != "chat_completions_disabled") return null
            val detail = providerDetail(error)
            return if (code == "client_not_allowed") {
                val providerMessage = error?.optString("message").orEmpty()
                val claudeCodeOnly = requiresLatestClaudeCode(providerMessage)
                AgentModelFailure(
                    "CLIENT_NOT_ALLOWED",
                    false,
                    appendDetail(
                        AppStrings.get(
                            if (claudeCodeOnly) {
                                R.string.model_err_claude_code_client_required
                            } else {
                                R.string.model_err_client_not_allowed
                            },
                            if (claudeCodeOnly) {
                                "该上游只允许最新版 Claude Code；Eta2 不是 Claude Code，不能靠伪造客户端身份绕过此限制。请使用服务商允许的官方客户端，或联系服务商开通 Eta/API 访问。"
                            } else {
                                "上游拒绝了当前 API 客户端或请求方式（client_not_allowed）。这是服务商访问策略；Eta2 不会自动切换身份或重试。请查看服务商支持列表，或联系服务商确认。"
                            },
                        ),
                        detail,
                    ),
                )
            } else {
                AgentModelFailure(
                    "CHAT_COMPLETIONS_DISABLED",
                    false,
                    appendDetail(
                        AppStrings.get(
                            R.string.model_err_chat_completions_disabled,
                            "上游已关闭 Chat Completions 接口。仅在服务商文档明确支持时切换到其他协议；单改客户端身份或请求头不能开启该接口。",
                        ),
                        detail,
                    ),
                )
            }
        }

        private fun requiresLatestClaudeCode(message: String): Boolean {
            if (message.isBlank()) return false
            val normalized = message.lowercase()
            val namesClaudeCode = normalized.contains("claude code")
            val requiresLatest = normalized.contains("latest") || normalized.contains("newest") || normalized.contains("最新")
            val saysOnly = normalized.contains("only") || normalized.contains("仅") || normalized.contains("只允许")
            return namesClaudeCode && requiresLatest && saysOnly
        }

        /**
         * 有些服务商会把第三方客户端政策作为非结构化错误正文返回。
         * 这类明确政策提示不能按限流错误重试，也不能通过自动轮换身份预设处理。
         */
        private fun upstreamClientPolicyFailure(body: String, status: Int?): AgentModelFailure? {
            if (!thirdPartyPolicyPattern.containsMatchIn(body)) return null
            val httpDetail = status?.let { "（HTTP $it）" }.orEmpty()
            return AgentModelFailure(
                "UPSTREAM_CLIENT_POLICY",
                false,
                AppStrings.get(
                    R.string.model_err_upstream_client_policy,
                    "服务商返回了第三方客户端/代理调用的策略提示%1\$s。Eta2 不会自动重试；请查看服务商支持范围或联系服务商确认。",
                    httpDetail,
                ),
            )
        }

        private fun topLevelString(body: String, key: String): String =
            try {
                JSONObject(body).optString(key).orEmpty()
            } catch (_: org.json.JSONException) {
                ""
            }

        /** 账号停用类错误单独归类，避免被当成普通 401/403 只提示检查 Key。 */
        private fun accountStatusFailure(error: JSONObject?): AgentModelFailure? {
            val code = error?.optString("code").orEmpty()
            val inactive = listOf(
                "USER_INACTIVE", "ACCOUNT_INACTIVE", "USER_SUSPENDED",
                "ACCOUNT_DISABLED", "ACCOUNT_DEACTIVATED",
            ).any { code.equals(it, ignoreCase = true) }
            if (!inactive) return null
            return AgentModelFailure(
                "ACCOUNT_INACTIVE",
                false,
                appendDetail(
                    AppStrings.get(
                        R.string.model_err_account_inactive,
                        "模型账号未激活或已被停用，请检查服务商账户状态。",
                    ),
                    providerDetail(error),
                ),
            )
        }

        /** 只提取结构化字段，不回显响应正文，避免把请求内容泄露到错误提示里。 */
        private fun providerDetail(error: JSONObject?): String {
            error ?: return ""
            val code = error.optString("code").trim()
            val type = error.optString("type").trim()
            val status = error.optString("status").trim()
            return listOfNotNull(
                code.takeIf { it.isNotBlank() && it.length <= 64 }?.let { "code=$it" },
                type.takeIf { it.isNotBlank() && it.length <= 64 && it != code }?.let { "type=$it" },
                status.takeIf { it.isNotBlank() && it.length <= 64 && it != code && it != type }
                    ?.let { "status=$it" },
            ).joinToString(", ")
        }

        private fun appendDetail(message: String, detail: String): String {
            if (detail.isBlank() || message.contains(detail)) return message
            return if (message.endsWith("。")) {
                message.dropLast(1) + "（$detail）。"
            } else {
                "$message（$detail）"
            }
        }

        private fun isPermanent(error: JSONObject?, body: String): Boolean {
            val code = error?.optString("code")?.trim()?.lowercase()
            val type = error?.optString("type")?.trim()?.lowercase()
            return code in permanentCodes || type in permanentCodes ||
                permanentMessageHints.any { body.contains(it, ignoreCase = true) } ||
                listOf("余额不足", "配额", "额度受限").any { body.contains(it, ignoreCase = true) }
        }
    }
}
