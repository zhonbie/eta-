package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.data.model.ApiProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderUrlsTest {
    @Test
    fun appendsProviderSpecificPathsToRootBaseUrl() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ProviderUrls.openAiChatCompletionsUrl("https://api.openai.com/v1/")
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            ProviderUrls.openAiModelsUrl("https://api.openai.com/v1")
        )
        assertEquals(
            "https://api.openai.com/v1/responses",
            ProviderUrls.openAiResponsesUrl("https://api.openai.com/v1/")
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ProviderUrls.anthropicMessagesUrl("https://api.anthropic.com/")
        )
        assertEquals(
            "https://api.anthropic.com/v1/models",
            ProviderUrls.anthropicModelsUrl("https://api.anthropic.com")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/interactions",
            ProviderUrls.geminiInteractionsUrl(" https://generativelanguage.googleapis.com/v1beta/ "),
        )
        assertEquals(
            "https://proxy.invalid/google/v1beta/models",
            ProviderUrls.geminiModelsUrl("https://proxy.invalid/google/v1beta/"),
        )
    }

    @Test
    fun customModelCatalogCanChangeThePathAndQueryOnTheSameOrigin() {
        val baseUrl = "https://gateway.example/v1"
        assertEquals(
            "https://gateway.example/catalog?format=codex",
            ProviderUrls.openAiModelsUrl(baseUrl, " https://gateway.example/catalog?format=codex "),
        )
    }

    @Test
    fun customModelCatalogCanUseAnotherOriginWithoutCredentialsInUrl() {
        val baseUrl = "https://gateway.example/v1"
        assertEquals(
            "https://other.example/catalog",
            ProviderUrls.openAiModelsUrl(baseUrl, "https://other.example/catalog"),
        )
        assertEquals(
            "http://gateway.example/catalog",
            ProviderUrls.openAiModelsUrl(baseUrl, "http://gateway.example/catalog"),
        )
        assertFalse(ProviderUrls.isSameOrigin(baseUrl, "https://other.example/catalog"))
        assertFalse(ProviderUrls.isSameOrigin(baseUrl, "http://gateway.example/catalog"))
        for (url in listOf(
            "https://user:password@gateway.example/catalog",
            "https://gateway.example/catalog#fragment",
            "file:///tmp/models.json",
        )) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                ProviderUrls.openAiModelsUrl(baseUrl, url)
            }
        }
    }

    @Test
    fun anthropicUrlsAvoidDuplicatingTrailingV1Segment() {
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ProviderUrls.anthropicMessagesUrl("https://api.anthropic.com/v1"),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ProviderUrls.anthropicMessagesUrl("https://api.anthropic.com/v1/"),
        )
        assertEquals(
            "https://api.minimax.io/anthropic/v1/messages",
            ProviderUrls.anthropicMessagesUrl("https://api.minimax.io/anthropic/v1"),
        )
        assertEquals(
            "https://api.deepseek.com/anthropic/v1/messages",
            ProviderUrls.anthropicMessagesUrl("https://api.deepseek.com/anthropic"),
        )
        assertEquals(
            "https://openrouter.ai/api/v1/models",
            ProviderUrls.anthropicModelsUrl("https://openrouter.ai/api/v1/"),
        )
        assertEquals(
            "https://proxy.example/v1beta/v1/messages",
            ProviderUrls.anthropicMessagesUrl("https://proxy.example/v1beta"),
        )
        assertEquals(
            "https://proxy.example/myv1/v1/messages",
            ProviderUrls.anthropicMessagesUrl("https://proxy.example/myv1"),
        )
    }

    @Test
    fun previewsInferenceUrlForEachProtocolAndRejectsInvalidBaseUrl() {
        assertNull(ProviderUrls.previewInferenceUrl(ApiProtocol.OPENAI_RESPONSES, ""))
        assertNull(ProviderUrls.previewInferenceUrl(ApiProtocol.OPENAI_RESPONSES, "not-a-url"))
        assertEquals(
            "https://gateway.example/v1/responses",
            ProviderUrls.previewInferenceUrl(ApiProtocol.OPENAI_RESPONSES, "https://gateway.example/v1/"),
        )
        assertEquals(
            "https://gateway.example/v1/messages",
            ProviderUrls.previewInferenceUrl(ApiProtocol.ANTHROPIC_MESSAGES, "https://gateway.example/v1"),
        )
        assertEquals(
            "https://gateway.example/v1/chat/completions",
            ProviderUrls.previewInferenceUrl(ApiProtocol.OPENAI_CHAT_COMPLETIONS, "https://gateway.example/v1"),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/interactions",
            ProviderUrls.previewInferenceUrl(
                ApiProtocol.GEMINI_INTERACTIONS,
                "https://generativelanguage.googleapis.com/v1beta",
            ),
        )
        assertEquals(
            "https://aiplatform.googleapis.com/v1beta1/projects/demo/locations/global/publishers/google/models/{model}:streamGenerateContent?alt=sse",
            ProviderUrls.previewInferenceUrl(
                protocol = ApiProtocol.GEMINI_VERTEX_AI,
                baseUrl = "https://aiplatform.googleapis.com/v1beta1",
                vertexProject = "demo",
                vertexLocation = "global",
            ),
        )
    }

    @Test
    fun fullEndpointPastedAsBaseUrlDoesNotDuplicatePath() {
        assertEquals(
            "https://gateway.example/v1/chat/completions",
            ProviderUrls.openAiChatCompletionsUrl("https://gateway.example/v1/chat/completions/"),
        )
        assertEquals(
            "https://gateway.example/v1/models",
            ProviderUrls.openAiModelsUrl("https://gateway.example/v1/chat/completions"),
        )
        assertEquals(
            "https://gateway.example/v1/responses",
            ProviderUrls.openAiResponsesUrl("https://gateway.example/v1/responses"),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ProviderUrls.anthropicMessagesUrl("https://api.anthropic.com/v1/messages"),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ProviderUrls.anthropicMessagesUrl("https://api.anthropic.com/messages"),
        )
        assertEquals(
            "https://api.anthropic.com/v1/models",
            ProviderUrls.anthropicModelsUrl("https://api.anthropic.com/v1/messages"),
        )
    }

    @Test
    fun v1FallbackInsertsVersionSegmentBeforeOpenAiEndpoint() {
        assertEquals(
            "https://gateway.example/v1/chat/completions",
            ProviderUrls.openAiV1FallbackUrl("https://gateway.example/chat/completions".toHttpUrl()).toString(),
        )
        assertEquals(
            "https://gateway.example/api/v1/models",
            ProviderUrls.openAiV1FallbackUrl("https://gateway.example/api/models".toHttpUrl()).toString(),
        )
        assertEquals(
            "https://gateway.example/v1/responses",
            ProviderUrls.openAiV1FallbackUrl("https://gateway.example/responses".toHttpUrl()).toString(),
        )
    }

    @Test
    fun v1FallbackSkipsVersionedOrUnknownPaths() {
        for (url in listOf(
            "https://gateway.example/v1/chat/completions",
            "https://ark.example/api/v3/chat/completions",
            "https://generativelanguage.googleapis.com/v1beta/models",
            "https://api.anthropic.com/v1/messages",
            "https://gateway.example/custom/endpoint",
        )) {
            assertNull(url, ProviderUrls.openAiV1FallbackUrl(url.toHttpUrl()))
        }
    }
}
