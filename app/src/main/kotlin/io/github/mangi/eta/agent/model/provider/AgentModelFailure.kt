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
    /** 服务端在错误体中给出的 Retry-After（毫秒）；无则为 null，退避时取其与本地退避的较大值。 */
    val retryAfterMs: Long? = null,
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
            "request_timeout", "timeout",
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
                JSONObject(body).optJSONObject("error")
            } catch (_: org.json.JSONException) {
                null
            }
            authenticationFailure(error)?.let { return it }
            if (isContextOverflow(error, status)) return AgentModelFailure(
                "CONTEXT_OVERFLOW",
                false,
                AppStrings.get(R.string.model_err_context_overflow, "模型上下文超过容量限制。"),
            )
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
                403 -> forbiddenMessage(error)
                404 -> AppStrings.get(R.string.model_err_http_404, "模型接口或模型不存在（HTTP 404），请检查接口地址与模型名称。")
                429 -> AppStrings.get(R.string.model_err_http_429, "模型接口暂时限流（HTTP 429）。")
                else -> AppStrings.get(R.string.model_err_http_other, "模型接口返回 HTTP %1\$d", status)
            }
            // 仅瞬态状态（限流/上游 5xx）附脱敏后的服务端消息便于区分中转与上游报错；
            // 400/401/403 等可能回显提示词与凭据，保持固定文案（与既有诊断脱敏策略一致）。
            val serverDetail = if (status in transientStatus && !permanent) {
                sanitizedServerMessage(error)
            } else {
                null
            }
            return AgentModelFailure(
                code = "HTTP_$status",
                retryable = status in transientStatus && !permanent,
                message = if (serverDetail == null) baseMessage else "$baseMessage（服务端消息：$serverDetail）",
                retryAfterMs = retryAfterMs(error),
            )
        }

        // Gateways may echo prompts and credentials. Only expose fixed descriptions.
        private fun forbiddenMessage(error: JSONObject?): String {
            val codes = listOf(error?.optString("code"), error?.optString("type"))
                .map { it.orEmpty().trim().lowercase() }
            val message = error?.optString("message").orEmpty().lowercase()
            return when {
                codes.any { it in setOf("model_not_allowed", "model_access_denied", "model_not_found") } ||
                    "not allowed to use this model" in message || "无权使用该模型" in message ->
                    AppStrings.get(R.string.model_err_forbidden_model,
                        "服务商拒绝了当前模型（HTTP 403）。请核对模型 ID 和密钥分组的模型权限。")
                codes.any { it in setOf("codex_only", "client_not_allowed", "unsupported_client") } ||
                    "only allows codex" in message || "only supports codex" in message ||
                    "codex clients only" in message || "仅允许 codex" in message || "仅支持 codex" in message ->
                    AppStrings.get(R.string.model_err_forbidden_client,
                        "服务商限制了客户端（HTTP 403）。请向服务商申请允许通用 API 客户端的渠道。")
                codes.any { it in setOf("ip_not_allowed", "ip_blocked", "ip_forbidden") } ->
                    AppStrings.get(R.string.model_err_forbidden_ip,
                        "服务商限制了来源 IP（HTTP 403）。请核对密钥的 IP 白名单。")
                else -> AppStrings.get(R.string.model_err_http_403, "模型接口拒绝访问（HTTP 403），请检查账户与模型权限。")
            }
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
            ).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val errorMessage = error.optString("message")
            val detail = sanitizedServerMessage(error)
            val withDetail = if (detail == null || message.contains(detail)) {
                message
            } else {
                "$message（服务端消息：$detail）"
            }
            return AgentModelFailure(
                code = "PROVIDER_STREAM_ERROR",
                retryable = !isPermanent(error, errorMessage) &&
                    (codes.any { it in transientCodes || it.toIntOrNull() in transientStatus } ||
                        transientMessagePattern.containsMatchIn(errorMessage)),
                message = "服务端报错：$withDetail",
                retryAfterMs = retryAfterMs(error),
            )
        }

        /** 流在终态事件前结束：属于中转/上游断流，与服务端明确报错、等待超时区分展示。 */
        fun incompleteStream(message: String) =
            AgentModelFailure("STREAM_INCOMPLETE", true, "中转断流：$message")

        /** 流式空闲看门狗触发：长时间无任何数据，主动断开。 */
        fun idleTimeout(idleSeconds: Long) = AgentModelFailure(
            "MODEL_IDLE_TIMEOUT",
            true,
            "模型流式响应空闲超时：$idleSeconds 秒未收到任何数据" +
                "（中转或上游可能已挂起），已主动断开。",
        )

        fun transport(failure: Exception): AgentModelFailure? = when (failure) {
            is AgentModelFailure -> failure
            is InterruptedIOException -> AgentModelFailure(
                "MODEL_TIMEOUT",
                true,
                AppStrings.get(
                    R.string.model_err_timeout,
                    "模型请求等待超时（连接或写入超时，或读取响应等待超过 %1\$d 分钟）。",
                    AgentHttpClient.MODEL_READ_TIMEOUT_MS / 60_000,
                ) + "（原始原因：${causeDetail(failure)}）",
                failure,
            )
            is SSLException -> null
            is ProtocolException -> when (failure.message?.trim()?.lowercase()) {
                // HTTP also uses ProtocolException for truncated bodies, separate from malformed replies.
                "connection closed", "connection is closed", "unexpected end of stream" -> connectionFailure(failure)
                else -> null
            }
            is IOException -> connectionFailure(failure)
            else -> null
        }

        private fun connectionFailure(cause: IOException) = AgentModelFailure(
            "MODEL_CONNECTION_FAILED",
            true,
            AppStrings.get(
                R.string.model_err_connection_failed,
                "模型连接中断或暂时无法建立，请检查网络与服务商状态。",
            ) + "（原始原因：${causeDetail(cause)}）",
            cause,
        )

        /** 异常类型 + 脱敏、截断后的异常消息；不带堆栈与请求内容。 */
        private fun causeDetail(cause: Throwable): String {
            val type = cause.javaClass.simpleName.ifBlank { "IOException" }
            val detail = cause.message?.let(::sanitizeDetail)?.takeIf(String::isNotBlank)
            return if (detail == null) type else "$type: $detail"
        }

        private fun sanitizedServerMessage(error: JSONObject?): String? =
            error?.optString("message")?.let(::sanitizeDetail)?.takeIf(String::isNotBlank)

        /**
         * 脱敏：去掉疑似密钥、Bearer 令牌与长串凭据，压平换行并截断。
         * 服务端/网关可能回显提示词与凭据，只保留可读的短错误描述。
         */
        private fun sanitizeDetail(raw: String): String {
            var text = raw.replace(Regex("[\r\n\t]+"), " ").trim()
            text = text.replace(Regex("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+"), "Bearer ***")
            text = text.replace(Regex("(?i)\\bsk-[A-Za-z0-9_-]{8,}"), "sk-***")
            text = text.replace(Regex("\\b[A-Za-z0-9_-]{40,}\\b"), "***")
            return if (text.length > MAX_DETAIL_CHARS) text.take(MAX_DETAIL_CHARS) + "…" else text
        }

        private const val MAX_DETAIL_CHARS = 200

        /** 错误体中的 retry_after / retryAfter（秒）或 retry_after_ms；HTTP 头的 Retry-After 调用方未透传，见 NOTES。 */
        private fun retryAfterMs(error: JSONObject?): Long? {
            if (error == null) return null
            val ms = listOf("retry_after_ms", "retryAfterMs").firstNotNullOfOrNull { key ->
                error.opt(key)?.toString()?.toLongOrNull()
            }
            if (ms != null) return ms.coerceIn(0L, MAX_RETRY_AFTER_MS)
            val seconds = listOf("retry_after", "retryAfter").firstNotNullOfOrNull { key ->
                error.opt(key)?.toString()?.toDoubleOrNull()
            } ?: return null
            return (seconds * 1_000).toLong().coerceIn(0L, MAX_RETRY_AFTER_MS)
        }

        private const val MAX_RETRY_AFTER_MS = 120_000L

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

        private fun isPermanent(error: JSONObject?, body: String): Boolean {
            val code = error?.optString("code")?.trim()?.lowercase()
            val type = error?.optString("type")?.trim()?.lowercase()
            return code in permanentCodes || type in permanentCodes ||
                permanentMessageHints.any { body.contains(it, ignoreCase = true) }
        }
    }
}
