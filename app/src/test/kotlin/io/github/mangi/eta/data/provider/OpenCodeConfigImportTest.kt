package io.github.mangi.eta.data.provider

import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.data.model.ReasoningEffort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class OpenCodeConfigImportTest {
    @Test
    fun importsRequestedProvidersAndPreservesTheExactDefaultModelAlias() {
        val file = """
            {
              // Model aliases can share the same API model ID.
              "model": "proxy/fast",
              "provider": {
                "proxy": {
                  "npm": "@ai-sdk/openai",
                  "name": "Local Responses",
                  "options": {
                    "baseURL": "https://gateway.example/v1/",
                    "apiKey": "{env:GATEWAY_KEY}",
                    "headers": {"X-Channel": "alpha"},
                  },
                  "models": {
                    "fast": {
                      "id": "upstream-model",
                      "name": "Fast",
                      "limit": {"context": 400000, "output": 120000},
                      "headers": {"X-Model-Route": "fast"},
                      "options": {"store": false, "reasoningEffort": "low"},
                      "variants": {"none": {}, "deliberate": {"reasoningEffort": "xhigh"}, "max": {"disabled": true}},
                    },
                    "default": {"id": "upstream-model"},
                  },
                },
                "other": {"npm": "@ai-sdk/openai-compatible", "models": {"chat": {}}},
              },
            }
        """.trimIndent()
        val provider = OpenCodeConfigImport.parse("\uFEFF$file").single()
        assertEquals("proxy", provider.id)
        assertEquals("Local Responses", provider.name)
        assertEquals("https://gateway.example/v1", provider.baseUrl)
        assertEquals(listOf(CustomHeader("X-Channel", "alpha")), provider.customHeaders)
        assertEquals("fast", provider.defaultModelId)
        assertEquals(listOf("fast", "default"), provider.models.map { it.id })
        assertEquals(listOf("upstream-model", "upstream-model"), provider.models.map { it.modelId })
        val model = provider.models.first()
        assertEquals("Fast", model.displayName)
        assertEquals(400_000, model.contextWindow)
        assertEquals(120_000, model.maxOutputTokens)
        assertEquals(listOf(CustomHeader("X-Model-Route", "fast")), model.customHeaders)
        val reasoning = requireNotNull(model.reasoningCapabilities)
        assertEquals(ReasoningEffort.LOW, reasoning.defaultEffort)
        assertEquals(
            listOf(ReasoningEffort.OFF, ReasoningEffort.DEFAULT, ReasoningEffort.LOW, ReasoningEffort.XHIGH),
            reasoning.selectableEfforts,
        )
    }

    @Test
    fun mergesIdenticalModelEntriesAndReportsConflictingDefinitions() {
        val models = """"model": {"name": "First"}, "model": {"name": "First"}"""
        val config = """{"provider":{"openai":{"models":{$models}}}}"""
        assertEquals("First", OpenCodeConfigImport.parse(config).single().models.single().displayName)

        val conflict = """{"provider":{"openai":{"models":{"model":{"name":"A"},"model":{"name":"B"}}}}}"""
        assertImportError(OpenCodeImportError.CONFLICTING_MODEL, conflict)
    }

    @Test
    fun usesConfiguredDefaultIfThereIsNoLocalModelList() {
        val provider = OpenCodeConfigImport.parse(
            """{"model":"openai/example","provider":{"openai":{}}}""",
        ).single()
        assertEquals("example", provider.defaultModelId)
        assertEquals("example", provider.models.single().modelId)
        assertNull(provider.models.single().reasoningCapabilities)
    }

    @Test
    fun checksEmbeddedReferencesWithoutRejectingLiteralBraces() {
        fun config(header: String) = """
            {"provider":{"openai":{
              "options":{"headers":{"X-Route":"$header"}},
              "models":{"example":{}}
            }}}
        """.trimIndent()

        val literal = "route-{region}-01"
        val provider = OpenCodeConfigImport.parse(config(literal)).single()
        assertEquals(literal, provider.customHeaders.single().value)
        assertImportError(OpenCodeImportError.INVALID_HEADERS, config("route-{env:REGION}-01"))
        assertImportError(OpenCodeImportError.INVALID_HEADERS, config("prefix {file:route.txt} suffix"))
        assertImportError(
            OpenCodeImportError.INVALID_PROVIDER,
            """{"provider":{"openai":{"options":{"baseURL":"https://example.org/{env:PATH}/v1"},"models":{"m":{}}}}}""",
        )
    }

    @Test
    fun rejectsIncompatibleStorageAndInvalidHeadersWithoutLoggingTheirValues() {
        assertImportError(
            OpenCodeImportError.UNSUPPORTED_STORAGE,
            """{"provider":{"openai":{"models":{"model":{"options":{"store":true}}}}}}""",
        )
        assertImportError(
            OpenCodeImportError.INVALID_HEADERS,
            """{"provider":{"openai":{"options":{"headers":{"X-Gateway":"{file:secret.txt}"}},"models":{"model":{}}}}}""",
        )
        assertImportError(
            OpenCodeImportError.INVALID_PROVIDER,
            """{"provider":{"openai":{"options":{"baseURL":"https://{env:GATEWAY}/v1"},"models":{"model":{}}}}}""",
        )
        assertImportError(
            OpenCodeImportError.INVALID_PROVIDER,
            """{"provider":{"relay":{"npm":"@ai-sdk/openai","models":{"model":{}}}}}""",
        )
        val error = assertThrows(OpenCodeImportException::class.java) {
            OpenCodeConfigImport.parse("""{"provider":{"openai":{"options":{"apiKey":"an-example-secret"}""")
        }
        assertEquals(OpenCodeImportError.INVALID_JSON, error.reason)
        assertNull(error.cause)
        assertFalse(error.message.orEmpty().contains("an-example-secret"))
    }

    private fun assertImportError(expected: OpenCodeImportError, source: String) {
        val error = assertThrows(OpenCodeImportException::class.java) { OpenCodeConfigImport.parse(source) }
        assertEquals(expected, error.reason)
    }
}
