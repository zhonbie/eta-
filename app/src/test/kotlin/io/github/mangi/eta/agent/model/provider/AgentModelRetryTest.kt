package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.agent.model.AgentMessage
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AgentModelRetryTest {
    @Test
    fun gatewayDenialsOnlyExposeKnownCategories() {
        for ((code, hint) in listOf("codex_only" to "客户端", "ip_not_allowed" to "IP", "model_not_allowed" to "模型 ID")) {
            val result = AgentModelFailure.http(403, """{"error":{"code":"$code","message":"private_key_here"}}""")
            assertFalse(result.retryable)
            assertEquals("HTTP_403", result.code)
            assertTrue(result.message.orEmpty().contains(hint))
            assertFalse(result.message.orEmpty().contains("private_key_here"))
        }
        assertEquals(AgentModelFailure.http(403, "").message,
            AgentModelFailure.http(403, "<html>private response</html>").message)
    }

    @Test
    fun retriesAreBoundedAndBackoffIsPerModelRound() {
        val delays = mutableListOf<Long>()
        val retry = AgentModelRetry { _, delay -> delays += delay }
        var calls = 0
        val failure = assertThrows(AgentModelFailure::class.java) {
            complete(retry, provider { _, _ -> calls++; throw SocketTimeoutException("timeout") })
        }
        assertEquals(4, calls)
        // 指数退避 2s/4s/8s + 0~50% 随机抖动。
        assertEquals(3, delays.size)
        assertTrue(delays[0] in 2_000L..3_000L)
        assertTrue(delays[1] in 4_000L..6_000L)
        assertTrue(delays[2] in 8_000L..12_000L)
        assertTrue(failure.message.orEmpty().contains("已重试 3 次"))
        delays.clear()
        calls = 0
        val result = complete(retry, provider { _, _ ->
            if (calls++ == 0) throw IOException("connection reset")
            response()
        })
        assertEquals(2, result.round)
        assertEquals(1, delays.size)
        assertTrue(delays.single() in 2_000L..3_000L)
    }

    @Test
    fun retriesTruncatedHttpResponsesButNotMalformedProtocol() {
        for (detail in listOf("connection closed", "connection is closed", "unexpected end of stream")) {
            val disconnect = ProtocolException(detail)
            val classified = requireNotNull(AgentModelFailure.transport(disconnect))
            assertEquals("MODEL_CONNECTION_FAILED", classified.code)
            assertTrue(classified.retryable)
            assertSame(disconnect, classified.cause)

            var calls = 0
            val delays = mutableListOf<Long>()
            val result = complete(AgentModelRetry { _, delay -> delays += delay }, provider { _, _ ->
                if (calls++ == 0) throw disconnect
                response()
            })
            assertEquals(2, result.round)
            assertEquals(2, calls)
            assertEquals(1, delays.size)
        assertTrue(delays.single() in 2_000L..3_000L)
        }
        val malformed = ProtocolException("Unexpected status line")
        assertSame(malformed, assertThrows(ProtocolException::class.java) {
            complete(AgentModelRetry { _, _ -> fail("Unexpected retry") }, provider { _, _ -> throw malformed })
        })
    }

    @Test
    fun cancellationDuringBackoffStopsBeforeAnotherRequest() {
        val controller = AgentRunController()
        var calls = 0
        assertThrows(AgentRunCancelledException::class.java) {
            complete(
                AgentModelRetry { control, _ -> control.cancel() },
                provider { _, _ -> calls++; throw SocketTimeoutException() },
                controller,
            )
        }
        assertEquals(1, calls)
    }

    @Test
    fun callbackFailuresAndHostedToolFailuresDoNotReplayProvider() {
        val noRetry = AgentModelRetry { _, _ -> fail("不应重试") }
        val callbackFailure = IOException("checkpoint write failed")
        val thrown = assertThrows(IOException::class.java) {
            complete(noRetry, provider { _, emit ->
                emit(ProviderEvent.RequestStarted)
                response()
            }, onProviderEvent = { _, _ -> throw callbackFailure })
        }
        assertSame(callbackFailure, thrown)
        assertThrows(AgentModelFailure::class.java) {
            complete(noRetry, provider { _, emit ->
                emit(ProviderEvent.HostedToolStarted("search-1", "web_search"))
                throw SocketTimeoutException()
            })
        }
    }

    @Test
    fun classifiesTransientFailuresWithoutRetryingPermanentFailures() {
        for (status in listOf(408, 429, 500, 502, 503, 504, 529)) {
            assertTrue(AgentModelFailure.http(status, "").retryable)
        }
        for (status in listOf(400, 401, 403, 404)) {
            assertFalse(AgentModelFailure.http(status, "").retryable)
        }
        assertFalse(AgentModelFailure.http(429, """{"error":{"code":"insufficient_quota"}}""").retryable)
        assertNull(AgentModelFailure.transport(SSLHandshakeException("certificate")))
        assertNull(AgentModelFailure.transport(org.json.JSONException("invalid JSON")))
        assertTrue(AgentModelFailure.stream(JSONObject().put("type", "overloaded_error"), "过载").retryable)
        assertTrue(AgentModelFailure.stream(JSONObject().put("type", "service_unavailable_error"), "服务暂不可用").retryable)
        assertTrue(AgentModelFailure.stream(JSONObject().put("code", "SERVICE_UNAVAILABLE"), "服务不可用").retryable)
        assertTrue(AgentModelFailure.stream(JSONObject().put("type", "Overloaded"), "过载").retryable)
        assertTrue(AgentModelFailure.stream(JSONObject().put("code", "internal_server_error"), "内部错误").retryable)
        assertTrue(
            AgentModelFailure.stream(
                JSONObject().put("message", "The service is temporarily unavailable. Please retry your request."),
                "暂不可用",
            ).retryable,
        )
        assertTrue(
            AgentModelFailure.stream(
                JSONObject().put("message", "stream disconnected before completion"),
                "断流",
            ).retryable,
        )
        assertFalse(
            AgentModelFailure.stream(
                JSONObject().put("type", "service_unavailable_error").put("code", "insufficient_quota"),
                "额度不足",
            ).retryable,
        )
        assertFalse(
            AgentModelFailure.stream(
                JSONObject().put("type", "FreeUsageLimitError").put("message", "The service is temporarily unavailable"),
                "套餐限额",
            ).retryable,
        )
        assertFalse(AgentModelFailure.stream(JSONObject().put("type", "authentication_error"), "认证失败").retryable)
        assertEquals("CONTEXT_OVERFLOW", AgentModelFailure.http(413, "").code)
        assertEquals(
            "CONTEXT_OVERFLOW",
            AgentModelFailure.http(400, """{"error":{"message":"decoded body exceeds 50331648 bytes"}}""").code,
        )
        // 限流文案中出现 "Too many tokens" 不得误判为 CONTEXT_OVERFLOW，而应保留 429 可重试属性。
        val throttled = AgentModelFailure.http(
            429,
            """{"error":{"message":"ThrottlingException: Too many tokens, please wait before trying again."}}""",
        )
        assertEquals("HTTP_429", throttled.code)
        assertTrue(throttled.retryable)
        assertFalse(AgentModelFailure.http(503, "secret request text").message.orEmpty().contains("secret"))
    }

    @Test
    fun retryAfterAndErrorDetailsAreRespectedAndSanitized() {
        // 错误体中的 retry_after（秒）优先于本地退避。
        val throttled = AgentModelFailure.http(
            429,
            """{"error":{"message":"slow down","retry_after":20}}""",
        )
        assertEquals(20_000L, throttled.retryAfterMs)
        assertEquals(20_000L, AgentModelRetry.backoffDelayMs(1, throttled.retryAfterMs))
        assertTrue(throttled.message.orEmpty().contains("服务端消息：slow down"))
        // 服务端消息脱敏：密钥不外泄。
        val leaked = AgentModelFailure.http(
            503,
            """{"error":{"message":"upstream failed for sk-abcdefgh12345678"}}""",
        )
        assertFalse(leaked.message.orEmpty().contains("sk-abcdefgh"))
        assertTrue(leaked.message.orEmpty().contains("HTTP 503"))
        // 断流 / 服务端报错 / 空闲超时文案可区分。
        assertTrue(AgentModelFailure.incompleteStream("缺少终止事件").message.orEmpty().startsWith("中转断流："))
        assertTrue(
            AgentModelFailure.stream(JSONObject().put("type", "overloaded_error"), "过载")
                .message.orEmpty().startsWith("服务端报错："),
        )
        val idle = AgentModelFailure.idleTimeout(90)
        assertEquals("MODEL_IDLE_TIMEOUT", idle.code)
        assertTrue(idle.retryable)
        assertTrue(idle.message.orEmpty().contains("空闲超时"))
        // 传输异常带原始原因类型。
        val reset = requireNotNull(AgentModelFailure.transport(IOException("connection reset")))
        assertTrue(reset.message.orEmpty().contains("IOException: connection reset"))
    }

    private fun complete(
        retry: AgentModelRetry,
        provider: AgentProviderClient,
        controller: AgentRunController = AgentRunController(),
        onProviderEvent: (Int, ProviderEvent) -> Unit = { _, _ -> },
    ) = retry.complete(
        initialRound = 1,
        request = ProviderRequest(
            AgentModelClient.ModelConfig(
                baseUrl = "https://example.invalid",
                apiKey = "test-key",
                model = "test-model",
                systemPrompt = "",
            ),
            emptyList(),
        ),
        provider = provider,
        controller = controller,
        onEvent = {},
        onProviderEvent = onProviderEvent,
        discardAttemptReasoning = {},
    )

    private fun response() = ProviderResponse(AgentMessage.assistant(content = "完成", rawStopReason = "stop"))

    private fun provider(action: (ProviderRequest, (ProviderEvent) -> Unit) -> ProviderResponse) =
        object : AgentProviderClient {
            override val id = "test"
            override val capabilities = ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS, toolResultImages = false)
            override fun complete(
                request: ProviderRequest,
                runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit,
            ) = action(request, onEvent)
        }
}
