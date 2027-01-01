package io.github.mangi.eta.data.provider

import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.model.ProviderAuthModes
import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderHealthTest {
    private fun provider(
        baseUrl: String = "https://gateway.example/v1",
        apiKey: String = "sk-test",
        authMode: String = ProviderAuthModes.API_KEY,
        models: List<Model> = listOf(Model(id = "m1", modelId = "gpt-x", displayName = "GPT X")),
    ) = OpenAiCompatibleProviderSetting(
        id = "p1", name = "Gateway", baseUrl = baseUrl,
        apiKey = apiKey, authMode = authMode, models = models,
    )

    @Test
    fun readyWhenUrlKeyAndModelPresent() {
        assertEquals(ProviderHealth.READY, provider().health())
    }

    @Test
    fun missingKeyWhenApiKeyBlank() {
        assertEquals(ProviderHealth.MISSING_KEY, provider(apiKey = " ").health())
    }

    @Test
    fun invalidWhenBaseUrlMalformed() {
        assertEquals(ProviderHealth.INVALID_CONFIG, provider(baseUrl = "not-a-url").health())
        assertEquals(ProviderHealth.INVALID_CONFIG, provider(baseUrl = "").health())
    }

    @Test
    fun invalidWhenNoEnabledModel() {
        assertEquals(ProviderHealth.INVALID_CONFIG, provider(models = emptyList()).health())
        assertEquals(
            ProviderHealth.INVALID_CONFIG,
            provider(models = listOf(Model(id = "m1", modelId = "gpt-x", displayName = "GPT X", isEnabled = false))).health(),
        )
    }

    @Test
    fun oauthMissingCredentialCountsAsMissingKeyOnlyWhenKnown() {
        val oauth = provider(apiKey = "", authMode = ProviderAuthModes.OPENAI_CHATGPT)
        assertEquals(ProviderHealth.MISSING_KEY, oauth.health(hasCredential = false))
        assertEquals(ProviderHealth.READY, oauth.health(hasCredential = true))
        assertEquals(ProviderHealth.READY, oauth.health())
    }
}
