package io.github.mangi.eta.data.provider

import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.AgentMessage
import io.github.mangi.eta.agent.model.provider.AgentModelFailure
import io.github.mangi.eta.agent.model.provider.ProviderClientFactory
import io.github.mangi.eta.agent.model.provider.ProviderEvent
import io.github.mangi.eta.agent.model.provider.ProviderRequest
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Sends one real model request without attaching a conversation or running tools. */
internal object ProviderInferenceProbe {
    private const val TIMEOUT_MS = 60_000L

    suspend fun send(provider: ProviderSetting, model: Model): Result<Unit> =
        withTimeoutOrNull(TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                suspendCancellableCoroutine { continuation ->
                    val controller = AgentRunController()
                    continuation.invokeOnCancellation { controller.cancel() }
                    try {
                        controller.throwIfCancelled()
                        val result = sendOnce(provider, model, controller)
                        controller.throwIfCancelled()
                        continuation.resume(result)
                    } catch (cancelled: CancellationException) {
                        continuation.cancel(cancelled)
                    } catch (cancelled: AgentRunCancelledException) {
                        continuation.cancel(CancellationException("Model probe cancelled", cancelled))
                    }
                }
            }
        } ?: failure(AppStrings.get(R.string.provider_probe_timeout, "模型试发超时，请检查网络和服务商状态。"))

    private fun sendOnce(provider: ProviderSetting, model: Model, controller: AgentRunController): Result<Unit> {
        if (provider.authMode == ProviderAuthModes.API_KEY && provider.apiKey.isBlank()) {
            return failure(AppStrings.get(R.string.model_err_api_key_required, "请先配置 API Key"))
        }
        var httpStatus: Int? = null
        return try {
            val config = RuntimeConfigRepository.buildRuntimeConfig(provider, model)
                .copy(systemPrompt = "", hostedWebSearchEnabled = false)
            val response = ProviderClientFactory.getClient(config).complete(
                ProviderRequest(
                    config = config,
                    messages = listOf(AgentMessage.userText("Reply with OK.")),
                ),
                controller,
            ) { event ->
                if (event is ProviderEvent.ResponseHeaders) httpStatus = event.httpCode
            }
            if (response.assistantMessage.textContent.isBlank()) {
                failure(AppStrings.get(R.string.provider_probe_empty_reply, "收到模型响应，但没有返回文本。"))
            } else {
                Result.success(Unit)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (cancelled: AgentRunCancelledException) {
            throw cancelled
        } catch (failure: Exception) {
            failure(safeFailureMessage(failure, httpStatus))
        }
    }

    private fun safeFailureMessage(exception: Exception, httpStatus: Int?): String {
        val modelFailure = AgentModelFailure.transport(exception)
        // HTTP failures from the provider client already use fixed, localized descriptions.
        // Stream parser exceptions can contain provider-echoed data.
        if (httpStatus != null && httpStatus !in 200..299) {
            val safeError = modelFailure?.takeIf { it.code == "HTTP_$httpStatus" }
                ?: AgentModelFailure.http(httpStatus, "")
            return safeError.message.orEmpty()
        }
        return when (modelFailure?.code) {
            "MODEL_TIMEOUT" -> AppStrings.get(R.string.provider_probe_timeout, "模型试发超时，请检查网络和服务商状态。")
            "MODEL_CONNECTION_FAILED" -> AppStrings.get(
                R.string.model_err_connection_failed,
                "模型连接中断或暂时无法建立，请检查网络与服务商状态。",
            )
            "PROVIDER_AUTH_FAILED" -> AppStrings.get(R.string.model_err_auth_failed, "模型接口认证失败，请检查 API Key。")
            else -> AppStrings.get(
                R.string.provider_probe_failed,
                "模型试发失败，请检查接口地址、协议和模型 ID。",
            )
        }
    }

    private fun failure(message: String): Result<Unit> = Result.failure(IllegalStateException(message))
}
