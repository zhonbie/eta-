package io.github.mangi.eta.data.provider

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderInferenceProbeTest {
    @Test
    fun sendsResponsesRequestWithModelAndProviderHeaders() = runBlocking {
        val request = CompletableDeferred<JSONObject>()
        withServer({ exchange ->
            request.complete(JSONObject().apply {
                put("method", exchange.requestMethod)
                put("auth", exchange.requestHeaders.getFirst("Authorization"))
                put("route", exchange.requestHeaders.getFirst("X-Route"))
                put("body", JSONObject(exchange.requestBody.bufferedReader().use { it.readText() }))
            })
            exchange.send(200, """data: {"type":"response.completed","response":{"output":[{"type":"message",
                "id":"msg_1","role":"assistant","content":[{"type":"output_text","text":"OK"}]}]}}"""
                .replace("\n", "") + "\n\n")
        }) { provider ->
            ProviderInferenceProbe.send(provider, model).getOrThrow()
            val sent = request.await()
            assertEquals("POST", sent.getString("method"))
            assertEquals("Bearer fixture-key", sent.getString("auth"))
            assertEquals("testing", sent.getString("route"))
            val body = sent.getJSONObject("body")
            assertEquals(model.modelId, body.getString("model"))
            assertFalse(body.getBoolean("store"))
            assertEquals(2048, body.getInt("max_output_tokens"))
            assertTrue(body.getJSONArray("input").toString().contains("Reply with OK."))
        }
    }

    @Test
    fun keepsHttpStatusButHidesProviderEchoes() = runBlocking {
        val secret = "echoed-test-credential"
        withServer({ exchange ->
            exchange.send(403, """{"error":{"code":"model_not_allowed","message":"$secret"}}""")
        }) { provider ->
            val failure = ProviderInferenceProbe.send(provider, model).exceptionOrNull()
            val message = requireNotNull(failure?.message)
            assertTrue(message.contains("403"))
            assertFalse(message.contains(secret))
        }
        withServer({ exchange ->
            exchange.send(200, """data: {"type":"error","message":"$secret"}""" + "\n\n")
        }) { provider ->
            val failure = ProviderInferenceProbe.send(provider, model).exceptionOrNull()
            assertFalse(requireNotNull(failure?.message).contains(secret))
        }
    }

    @Test
    fun successStatusWithoutAssistantTextFailsTheProbe() = runBlocking {
        withServer({ exchange ->
            exchange.send(200, """data: {"type":"response.completed","response":{"output":[]}}""" + "\n\n")
        }) { provider ->
            assertTrue(ProviderInferenceProbe.send(provider, model).isFailure)
        }
    }

    @Test
    fun cancellationStopsWaitingForTheResponse() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        try {
            withServer({ exchange ->
                exchange.sendResponseHeaders(200, 0)
                exchange.responseBody.write("data: {}".toByteArray())
                exchange.responseBody.flush()
                entered.complete(Unit)
                release.await(10, TimeUnit.SECONDS)
            }) { provider ->
                val pending = async { ProviderInferenceProbe.send(provider, model) }
                withTimeout(5_000) { entered.await() }
                withTimeout(5_000) { pending.cancelAndJoin() }
                assertTrue(pending.isCancelled)
                release.countDown()
            }
        } finally {
            release.countDown()
        }
    }

    private suspend fun withServer(
        respond: (HttpExchange) -> Unit,
        checkProbe: suspend (OpenAiCompatibleProviderSetting) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/responses") { exchange ->
            try {
                respond(exchange)
            } finally {
                exchange.close()
            }
        }
        server.start()
        try {
            checkProbe(
                OpenAiCompatibleProviderSetting(
                    id = "fixture",
                    name = "OpenCode fixture",
                    baseUrl = "http://127.0.0.1:${server.address.port}/v1",
                    apiKey = "fixture-key",
                    endpointMode = OpenAiEndpointMode.RESPONSES,
                    customHeaders = listOf(CustomHeader("X-Route", "testing")),
                ),
            )
        } finally {
            server.stop(0)
        }
    }

    private fun HttpExchange.send(status: Int, body: String) {
        val contentType = if (status == 200) "text/event-stream" else "application/json"
        val bytes = body.toByteArray()
        responseHeaders.set("Content-Type", contentType)
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private val model = Model(
        id = "model",
        modelId = "fixture-model",
        displayName = "Fixture model",
        maxOutputTokens = 2048,
    )
}
