package io.github.mangi.eta.ui.screens.providers

import androidx.compose.runtime.saveable.mapSaver
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.provider.CustomBodyFilter
import io.github.mangi.eta.agent.model.provider.CustomHeaderFilter
import io.github.mangi.eta.agent.model.provider.ProviderUrls
import io.github.mangi.eta.data.model.AnthropicProviderSetting
import io.github.mangi.eta.data.model.ApiProtocol
import io.github.mangi.eta.data.model.CustomBody
import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.data.model.CustomProviderSetting
import io.github.mangi.eta.data.model.GeminiProviderSetting
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.model.ProviderSourceTypes
import io.github.mangi.eta.data.model.configuredProtocol
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.provider.ProviderConnectionProfile
import io.github.mangi.eta.data.provider.ProviderSourceRegistry
import io.github.mangi.eta.data.provider.effectiveProtocol
import java.util.UUID

internal data class ProviderHeaderDraft(
    val id: String = UUID.randomUUID().toString(),
    val header: CustomHeader = CustomHeader("", ""),
)

internal data class ProviderConfigDraft(
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val systemPrompt: String,
    val isEnabled: Boolean,
    val protocol: ApiProtocol,
    val hostedWebSearchEnabled: Boolean,
    val anthropicVersion: String,
    val headers: List<ProviderHeaderDraft> = emptyList(),
    val customBodyJson: String = "",
    val modelCatalogUrl: String = "",
    val authMode: String = ProviderAuthModes.API_KEY,
    val vertexProject: String = "",
    val vertexLocation: String = GeminiProviderSetting.DEFAULT_VERTEX_LOCATION,
) {
    companion object {
        fun from(provider: ProviderSetting): ProviderConfigDraft {
            val profile = ProviderConnectionProfile.forAuthMode(provider.authMode)
            return ProviderConfigDraft(
                headers = provider.customHeaders.map { ProviderHeaderDraft(header = it) },
                customBodyJson = CustomBodyFilter.formatJsonObject(provider.customBody),
                name = provider.name,
                baseUrl = profile?.baseUrl ?: provider.baseUrl,
                modelCatalogUrl = provider.modelCatalogUrl,
                apiKey = provider.apiKey,
                authMode = provider.authMode,
                systemPrompt = provider.systemPrompt.orEmpty(),
                isEnabled = provider.isEnabled,
                protocol = provider.effectiveProtocol(),
                hostedWebSearchEnabled = provider.hostedWebSearchEnabled,
                anthropicVersion = (provider as? AnthropicProviderSetting)?.anthropicVersion
                    ?: AnthropicProviderSetting.DEFAULT_ANTHROPIC_VERSION,
                vertexProject = (provider as? GeminiProviderSetting)?.vertexProject.orEmpty(),
                vertexLocation = (provider as? GeminiProviderSetting)?.vertexLocation
                    ?.ifBlank { GeminiProviderSetting.DEFAULT_VERTEX_LOCATION }
                    ?: GeminiProviderSetting.DEFAULT_VERTEX_LOCATION,
            )
        }
    }
}

internal val ProviderConfigDraftSaver = mapSaver(
    save = { draft ->
        mapOf(
            "headers" to ArrayList(draft.headers.flatMap { listOf(it.id, it.header.name, it.header.value) }),
            "customBodyJson" to draft.customBodyJson,
            "name" to draft.name,
            "baseUrl" to draft.baseUrl,
            "modelCatalogUrl" to draft.modelCatalogUrl,
            // API Key 不进 savedState，避免明文落盘；恢复后由详情页从供应商数据补回。
            "authMode" to draft.authMode,
            "systemPrompt" to draft.systemPrompt,
            "isEnabled" to draft.isEnabled,
            "protocol" to draft.protocol.wireId,
            "hostedWebSearchEnabled" to draft.hostedWebSearchEnabled,
            "anthropicVersion" to draft.anthropicVersion,
            "vertexProject" to draft.vertexProject,
            "vertexLocation" to draft.vertexLocation,
        )
    },
    restore = { state ->
        ProviderConfigDraft(
            headers = (state["headers"] as? List<*>)?.chunked(3)?.mapNotNull { parts ->
                val id = parts.getOrNull(0) as? String ?: return@mapNotNull null
                val name = parts.getOrNull(1) as? String ?: return@mapNotNull null
                val value = parts.getOrNull(2) as? String ?: return@mapNotNull null
                ProviderHeaderDraft(id, CustomHeader(name, value))
            }.orEmpty(),
            customBodyJson = state["customBodyJson"] as? String ?: "",
            name = state["name"] as? String ?: "",
            baseUrl = state["baseUrl"] as? String ?: "",
            modelCatalogUrl = state["modelCatalogUrl"] as? String ?: "",
            apiKey = state["apiKey"] as? String ?: "",
            authMode = state["authMode"] as? String ?: ProviderAuthModes.API_KEY,
            systemPrompt = state["systemPrompt"] as? String ?: "",
            isEnabled = state["isEnabled"] as? Boolean ?: true,
            protocol = ApiProtocol.fromWire(state["protocol"] as? String) ?: ApiProtocol.ANTHROPIC_MESSAGES,
            hostedWebSearchEnabled = state["hostedWebSearchEnabled"] as? Boolean ?: false,
            anthropicVersion = state["anthropicVersion"] as? String
                ?: AnthropicProviderSetting.DEFAULT_ANTHROPIC_VERSION,
            vertexProject = state["vertexProject"] as? String ?: "",
            vertexLocation = (state["vertexLocation"] as? String)
                ?.takeIf(String::isNotBlank)
                ?: GeminiProviderSetting.DEFAULT_VERTEX_LOCATION,
        )
    },
)

internal fun buildUpdatedProvider(
    source: ProviderSetting,
    name: String,
    baseUrl: String,
    apiKey: String,
    systemPrompt: String,
    isEnabled: Boolean,
    protocol: ApiProtocol,
    hostedWebSearchEnabled: Boolean,
    anthropicVersion: String,
    customHeaders: List<CustomHeader>,
    customBody: List<CustomBody> = source.customBody,
    authMode: String = source.authMode,
    vertexProject: String = "",
    vertexLocation: String = GeminiProviderSetting.DEFAULT_VERTEX_LOCATION,
    modelCatalogUrl: String = source.modelCatalogUrl,
): ProviderSetting {
    val trimmedName = name.trim()
    val trimmedUrl = baseUrl.trim()
    val trimmedKey = apiKey.trim()
    val trimmedHeaders = customHeaders.map { it.copy(name = it.name.trim()) }
    val prompt = systemPrompt.trim().takeIf { it.isNotBlank() }
    val keepOpenAiStorage = source.isBuiltIn || source is OpenAiCompatibleProviderSetting
    val profile = ProviderConnectionProfile.forAuthMode(authMode)
    if (profile != null) {
        return if (keepOpenAiStorage) {
            OpenAiCompatibleProviderSetting(
                id = source.id,
                name = trimmedName,
                baseUrl = profile.baseUrl,
                sourceType = profile.sourceType,
                apiKey = trimmedKey,
                isEnabled = isEnabled,
                isBuiltIn = source.isBuiltIn,
                sortOrder = source.sortOrder,
                systemPrompt = prompt,
                models = source.models,
                customHeaders = trimmedHeaders,
                customBody = customBody,
                createdAt = source.createdAt,
                endpointMode = profile.endpointMode,
                hostedWebSearchEnabled = hostedWebSearchEnabled,
                authMode = authMode,
            )
        } else {
            CustomProviderSetting(
                id = source.id,
                name = trimmedName,
                baseUrl = profile.baseUrl,
                sourceType = profile.sourceType,
                apiKey = trimmedKey,
                isEnabled = isEnabled,
                isBuiltIn = source.isBuiltIn,
                sortOrder = source.sortOrder,
                systemPrompt = prompt,
                models = source.models,
                customHeaders = trimmedHeaders,
                customBody = customBody,
                createdAt = source.createdAt,
                endpointMode = profile.endpointMode,
                hostedWebSearchEnabled = hostedWebSearchEnabled,
                authMode = authMode,
            )
        }
    }

    val effectiveSourceType = if (source.isBuiltIn) {
        source.sourceType
    } else {
        ProviderSourceTypes.CUSTOM
    }
    val effectiveWebSearch = hostedWebSearchEnabled && protocol.supportsHostedWebSearch
    return when (protocol) {
        ApiProtocol.ANTHROPIC_MESSAGES -> AnthropicProviderSetting(
            id = source.id,
            name = trimmedName,
            baseUrl = trimmedUrl,
            sourceType = effectiveSourceType,
            apiKey = trimmedKey,
            isEnabled = isEnabled,
            isBuiltIn = source.isBuiltIn,
            sortOrder = source.sortOrder,
            systemPrompt = prompt,
            models = source.models,
            customHeaders = trimmedHeaders,
            customBody = customBody,
            createdAt = source.createdAt,
            anthropicVersion = anthropicVersion.trim().ifBlank { AnthropicProviderSetting.DEFAULT_ANTHROPIC_VERSION },
            authMode = authMode,
        )
        ApiProtocol.GEMINI_INTERACTIONS,
        ApiProtocol.GEMINI_GENERATE_CONTENT,
        ApiProtocol.GEMINI_VERTEX_AI -> GeminiProviderSetting(
            id = source.id,
            name = trimmedName,
            baseUrl = trimmedUrl,
            sourceType = effectiveSourceType,
            apiKey = trimmedKey,
            isEnabled = isEnabled,
            isBuiltIn = source.isBuiltIn,
            sortOrder = source.sortOrder,
            systemPrompt = prompt,
            models = source.models,
            customHeaders = trimmedHeaders,
            customBody = customBody,
            createdAt = source.createdAt,
            hostedWebSearchEnabled = effectiveWebSearch,
            endpointMode = protocol.geminiEndpointMode,
            vertexProject = vertexProject.trim(),
            vertexLocation = vertexLocation.trim().ifBlank { GeminiProviderSetting.DEFAULT_VERTEX_LOCATION },
        )
        ApiProtocol.OPENAI_RESPONSES,
        ApiProtocol.OPENAI_CHAT_COMPLETIONS -> if (keepOpenAiStorage) {
            OpenAiCompatibleProviderSetting(
                id = source.id,
                name = trimmedName,
                baseUrl = trimmedUrl,
                sourceType = effectiveSourceType,
                apiKey = trimmedKey,
                isEnabled = isEnabled,
                isBuiltIn = source.isBuiltIn,
                sortOrder = source.sortOrder,
                systemPrompt = prompt,
                models = source.models,
                customHeaders = trimmedHeaders,
                customBody = customBody,
                createdAt = source.createdAt,
                endpointMode = protocol.openAiEndpointMode,
                modelCatalogUrl = modelCatalogUrl.trim(),
                hostedWebSearchEnabled = effectiveWebSearch,
                authMode = authMode,
            )
        } else {
            CustomProviderSetting(
                id = source.id,
                name = trimmedName,
                baseUrl = trimmedUrl,
                sourceType = effectiveSourceType,
                apiKey = trimmedKey,
                isEnabled = isEnabled,
                isBuiltIn = source.isBuiltIn,
                sortOrder = source.sortOrder,
                systemPrompt = prompt,
                models = source.models,
                customHeaders = trimmedHeaders,
                customBody = customBody,
                createdAt = source.createdAt,
                endpointMode = protocol.openAiEndpointMode,
                modelCatalogUrl = modelCatalogUrl.trim(),
                hostedWebSearchEnabled = effectiveWebSearch,
                authMode = authMode,
            )
        }
    }
}

internal fun ProviderConfigDraft.toProvider(source: ProviderSetting): ProviderSetting {
    val parsedCustomBody = when (val parsed = CustomBodyFilter.parseJsonObject(customBodyJson)) {
        is CustomBodyFilter.ParseResult.Valid -> parsed.entries
        is CustomBodyFilter.ParseResult.Invalid -> source.customBody
    }
    return buildUpdatedProvider(
        source = source,
        name = name,
        baseUrl = baseUrl,
        apiKey = apiKey,
        systemPrompt = systemPrompt,
        isEnabled = isEnabled,
        protocol = protocol,
        hostedWebSearchEnabled = hostedWebSearchEnabled,
        anthropicVersion = anthropicVersion,
        customHeaders = headers.map { it.header },
        customBody = parsedCustomBody,
        authMode = authMode,
        vertexProject = vertexProject,
        vertexLocation = vertexLocation,
        modelCatalogUrl = modelCatalogUrl,
    )
}

internal fun ProviderConfigDraft.withProtocol(
    next: ApiProtocol,
    providerId: String? = null,
): ProviderConfigDraft = copy(
    protocol = next,
    baseUrl = BuiltinProviders.switchBaseUrlForProtocol(providerId, baseUrl, next),
    hostedWebSearchEnabled = hostedWebSearchEnabled && next.supportsHostedWebSearch,
    vertexLocation = vertexLocation.ifBlank { GeminiProviderSetting.DEFAULT_VERTEX_LOCATION },
)

internal fun providerAccountAuthMode(provider: ProviderSetting): String? {
    if (ProviderAuthModes.isOAuth(provider.authMode)) return provider.authMode
    if (provider.isBuiltIn) {
        return when (provider.id) {
            BuiltinProviders.OPENAI_ID -> ProviderAuthModes.OPENAI_CHATGPT
            BuiltinProviders.XAI_ID -> ProviderAuthModes.XAI_GROK
            else -> null
        }
    }
    if (provider.configuredProtocol.isAnthropic || provider.configuredProtocol.isGemini) return null
    return when (ProviderSourceRegistry.resolve(provider)) {
        ProviderSourceTypes.OPENAI -> ProviderAuthModes.OPENAI_CHATGPT
        ProviderSourceTypes.XAI -> ProviderAuthModes.XAI_GROK
        else -> null
    }
}

internal fun ProviderConfigDraft.withAuthMode(mode: String, provider: ProviderSetting): ProviderConfigDraft {
    val profile = ProviderConnectionProfile.forAuthMode(mode)
    if (profile != null) {
        val boundProtocol = ApiProtocol.fromStorage(profile.providerType, openAiEndpointMode = profile.endpointMode)
        return copy(
            authMode = mode,
            baseUrl = profile.baseUrl,
            protocol = boundProtocol,
            hostedWebSearchEnabled = hostedWebSearchEnabled && boundProtocol.supportsHostedWebSearch,
        )
    }
    val original = ProviderConfigDraft.from(provider)
    if (provider.authMode == ProviderAuthModes.API_KEY) return copy(
        authMode = mode,
        baseUrl = original.baseUrl,
        protocol = original.protocol,
    )
    val apiProvider = BuiltinProviders.providerById(
        if (authMode == ProviderAuthModes.XAI_GROK) BuiltinProviders.XAI_ID else BuiltinProviders.OPENAI_ID,
    ) ?: return copy(
        authMode = mode,
        baseUrl = original.baseUrl,
        protocol = original.protocol,
    )
    return copy(
        authMode = mode,
        baseUrl = apiProvider.baseUrl,
        protocol = apiProvider.effectiveProtocol(),
    )
}

internal fun validateProviderDraft(context: android.content.Context, draft: ProviderConfigDraft): String? {
    if (draft.name.isBlank()) return context.getString(R.string.page_name_cannot_be_empty_ca8984)
    if (!ProviderAuthModes.isOAuth(draft.authMode) && !ProviderUrls.isValidHttpBaseUrl(draft.baseUrl)) {
        return context.getString(R.string.page_base_url_must_be_a_valid_http_s_address_0e7d58)
    }
    if (!ProviderAuthModes.isOAuth(draft.authMode) && draft.protocol.isVertexAi) {
        try {
            ProviderUrls.validateVertexChatEndpoint(draft.baseUrl, draft.vertexProject, draft.vertexLocation)
        } catch (failure: IllegalArgumentException) {
            return failure.message ?: context.getString(R.string.provider_i18n_vertex_config_invalid)
        }
    }
    if (draft.authMode == ProviderAuthModes.API_KEY &&
        (draft.protocol == ApiProtocol.OPENAI_RESPONSES || draft.protocol == ApiProtocol.OPENAI_CHAT_COMPLETIONS)
    ) {
        try {
            ProviderUrls.openAiModelsUrl(draft.baseUrl, draft.modelCatalogUrl)
        } catch (_: IllegalArgumentException) {
            return context.getString(R.string.provider_i18n_model_catalog_url_invalid)
        }
    }
    return CustomHeaderFilter.validationError(draft.headers.map { it.header })
        ?: customBodyValidationMessage(context, draft.customBodyJson)
}
