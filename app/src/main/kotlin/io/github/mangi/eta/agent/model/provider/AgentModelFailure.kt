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
        )
        private val transientCodes = setOf(
            "rate_limit_exceeded", "rate_limit_error", "overloaded_error", "server_error",
            "api_error", "internal_error", "provider_unavailable", "service_unavailable",
            "gateway_concurrency_limit", "concurrency_limit",
            "RESOURCE_EXHAUSTED", "UNAVAILABLE", "INTERNAL", "DEADLINE_EXCEEDED",
        )

        private val invalidApiKeyReasons = setOf("API_KEY_INVALID", "API_KEY_EXPIRED")

        fun http(status: Int, body: String, includeParameterDetails: Boolean = false): AgentModelFailure {
            val error = try {
                JSONObject(body).optJSONObject("error")
            } catch (_: org.json.JSONException) {
                null
            }
            authenticationFailure(error)?.let { return it }
            clientGateFailure(error, body)?.let { return it }
            if (isContextOverflow(error)) return AgentModelFailure(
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
                retryable = status in transientStatus && !permanent,
                // 400 的参数诊断已单独脱敏；其余状态附带结构化错误码，避免只显示“HTTP 429”而看不到原因。
                message = if (status == 400) baseMessage else appendDetail(baseMessage, providerDetail(error)),
            )
        }

        fun stream(error: JSONObject, message: String): AgentModelFailure {
            authenticationFailure(error)?.let { return it }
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
            )
            return AgentModelFailure(
                code = "PROVIDER_STREAM_ERROR",
                retryable = !isPermanent(error, error.optString("message")) &&
                    codes.any { it in transientCodes || it.toIntOrNull() in transientStatus },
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

        private fun isContextOverflow(error: JSONObject?): Boolean {
            if (error == null) return false
            if (listOf(error.optString("code"), error.optString("type")).any {
                it in setOf("context_length_exceeded", "context_window_exceeded", "prompt_too_long", "input_too_long")
            }) return true
            val message = error.optString("message").lowercase()
            return message.contains("maximum context length") || message.contains("prompt is too long") ||
                message.contains("exceeds the context window") || message.contains("too many tokens") ||
                message.contains("request payload size exceeds") ||
                ((message.contains("input token count") || message.contains("total token count") ||
                    message.contains("prompt token")) && message.contains("exceed")) ||
                (message.contains("exceeds the maximum") && message.contains("input tokens"))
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

        /**
         * 中转站的客户端门禁错误：Keyruo 等站点关闭 Chat Completions 或只放行最新版官方客户端。
         * 这两类错误必须给出可操作的提示，不能只显示笼统的 HTTP 400/403。
         */
        private fun clientGateFailure(error: JSONObject?, body: String): AgentModelFailure? {
            val code = error?.optString("code").orEmpty().ifBlank { topLevelString(body, "code") }
                .trim().lowercase()
            if (code != "client_not_allowed" && code != "chat_completions_disabled") return null
            val rawMessage = error?.optString("message").orEmpty().ifBlank { topLevelString(body, "message") }
                .trim()
            val detail = listOfNotNull(
                providerDetail(error).takeIf { it.isNotBlank() },
                providerMessage(rawMessage).takeIf { it.isNotBlank() },
            )
                .joinToString(", ")
            return if (code == "client_not_allowed") {
                AgentModelFailure(
                    "CLIENT_NOT_ALLOWED",
                    false,
                    appendDetail(
                        AppStrings.get(
                            R.string.model_err_client_not_allowed,
                            "中转站拒绝了当前客户端标识。请在服务商设置中把客户端身份切换为「Codex CLI」并使用 Responses API；Keyruo 等站点还要求最新版客户端。",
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
                            "该中转站已关闭 Chat Completions 接口。请把客户端身份切换为「Codex CLI」并使用 Responses API。",
                        ),
                        detail,
                    ),
                )
            }
        }

        private fun topLevelString(body: String, key: String): String =
            try {
                JSONObject(body).optString(key).orEmpty()
            } catch (_: org.json.JSONException) {
                ""
            }

        /** 只保留中转站错误说明，限制长度并压平空白，避免把响应正文整段回显。 */
        private fun providerMessage(message: String): String =
            message.replace(Regex("\\s+"), " ").trim().take(200)

        private fun isPermanent(error: JSONObject?, body: String): Boolean =
            error?.optString("code")?.lowercase() in permanentCodes ||
                error?.optString("type")?.lowercase() in permanentCodes ||
                listOf(
                    "insufficient_quota", "quota exceeded", "out of budget", "billing", "usage limit",
                    "额度", "余额不足", "配额",
                ).any { body.contains(it, ignoreCase = true) }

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
    }
}
