package io.github.mangi.eta.data.provider

import io.github.mangi.eta.agent.model.provider.CustomHeaderFilter
import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.ReasoningEffort
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class OpenCodeProviderImport(
    val id: String,
    val name: String,
    val baseUrl: String,
    val models: List<Model>,
    val customHeaders: List<CustomHeader>,
    val defaultModelId: String?,
)

internal enum class OpenCodeImportError {
    INVALID_JSON,
    NO_RESPONSES_PROVIDERS,
    INVALID_PROVIDER,
    INVALID_MODEL,
    CONFLICTING_MODEL,
    INVALID_HEADERS,
    UNSUPPORTED_STORAGE,
}

internal class OpenCodeImportException(val reason: OpenCodeImportError) : IllegalArgumentException(reason.name)

internal object OpenCodeConfigImport {
    const val MAX_FILE_BYTES = 1024 * 1024
    private const val MAX_PROVIDERS = 32
    private const val MAX_MODELS = 512
    private const val MAX_MODEL_ENTRIES = 1024
    private const val OPENAI_SDK = "@ai-sdk/openai"
    private const val OPENAI_URL = "https://api.openai.com/v1"

    // Match OpenCode placeholders without compiling a platform-dependent regex at startup.
    private fun hasExternalReference(value: String): Boolean {
        val end = value.lastIndexOf('}')
        if (end < 0) return false
        return value.lastIndexOf("{env:", end) >= 0 || value.lastIndexOf("{file:", end) >= 0
    }

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        allowComments = true
        allowTrailingComma = true
        ignoreUnknownKeys = true
    }

    fun parse(source: String): List<OpenCodeProviderImport> {
        if (source.length > MAX_FILE_BYTES) invalid(OpenCodeImportError.INVALID_JSON)
        val config = try {
            json.decodeFromString<Config>(source.removePrefix("\uFEFF"))
        } catch (_: SerializationException) {
            // Do not relay parser diagnostics, which can contain a credential from the source.
            invalid(OpenCodeImportError.INVALID_JSON)
        }
        if (config.provider.size > MAX_PROVIDERS) invalid(OpenCodeImportError.INVALID_PROVIDER)
        return config.provider.mapNotNull { (id, provider) ->
            if (provider.npm == OPENAI_SDK || (id == "openai" && provider.npm == null)) {
                val defaultAlias = config.model?.takeIf { it.startsWith("$id/") }
                    ?.substringAfter('/')?.takeIf(String::isNotBlank)
                parseProvider(id, provider, defaultAlias)
            } else {
                null
            }
        }.ifEmpty {
            invalid(OpenCodeImportError.NO_RESPONSES_PROVIDERS)
        }
    }

    private fun parseProvider(
        id: String,
        provider: Provider,
        defaultAlias: String?,
    ): OpenCodeProviderImport? {
        if (id.isBlank()) invalid(OpenCodeImportError.INVALID_PROVIDER)
        val options = provider.options
        if (id != "openai" && "baseURL" !in options) invalid(OpenCodeImportError.INVALID_PROVIDER)
        val baseUrl = options["baseURL"]?.let {
            val raw = (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.trim()
                ?: invalid(OpenCodeImportError.INVALID_PROVIDER)
            val url = raw.toHttpUrlOrNull() ?: invalid(OpenCodeImportError.INVALID_PROVIDER)
            if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null ||
                url.fragment != null || hasExternalReference(raw)
            ) {
                invalid(OpenCodeImportError.INVALID_PROVIDER)
            }
            url.toString().trimEnd('/')
        } ?: OPENAI_URL
        validateStorage(options)
        val definitions = provider.models.ifEmpty {
            defaultAlias?.let { mapOf(it to JsonObject(emptyMap())) }.orEmpty()
        }
        if (definitions.isEmpty()) return null
        val models = definitions.entries.mapIndexed { index, (alias, model) ->
            parseModel(alias, model, index)
        }
        return OpenCodeProviderImport(
            id = id,
            name = provider.name?.trim()?.takeIf(String::isNotEmpty) ?: id,
            baseUrl = baseUrl,
            models = models,
            customHeaders = headers(options, "headers"),
            defaultModelId = defaultAlias?.takeIf { it in definitions },
        )
    }

    private fun parseModel(alias: String, model: JsonObject, position: Int): Model {
        if (alias.isBlank()) invalid(OpenCodeImportError.INVALID_MODEL)
        val id = model["id"]?.let {
            (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(String::isNotBlank)
                ?: invalid(OpenCodeImportError.INVALID_MODEL)
        } ?: alias
        val limits = model.objectOrEmpty("limit", OpenCodeImportError.INVALID_MODEL)
        val options = model.objectOrEmpty("options", OpenCodeImportError.INVALID_MODEL)
        validateStorage(options)
        val variants = model.objectOrEmpty("variants", OpenCodeImportError.INVALID_MODEL)
        val reasoning = model.boolean("reasoning")
        val reasoningCapabilities = if (reasoning == false) null else reasoningCapabilities(variants, options)
        return Model(
            id = alias,
            modelId = id,
            displayName = model.string("name")?.trim()?.takeIf(String::isNotEmpty) ?: alias,
            sortOrder = position,
            contextWindow = limits.positiveInt("context"),
            maxOutputTokens = limits.positiveInt("output"),
            toolCall = model.boolean("tool_call"),
            attachment = model.boolean("attachment"),
            reasoning = reasoning ?: reasoningCapabilities?.let { true },
            reasoningCapabilities = reasoningCapabilities,
            customHeaders = headers(model, "headers"),
        )
    }

    private fun reasoningCapabilities(variants: JsonObject, options: JsonObject): ModelReasoningCapabilities? {
        val efforts = variants.mapNotNull { (name, entry) ->
            val variant = entry as? JsonObject ?: invalid(OpenCodeImportError.INVALID_MODEL)
            if (variant.boolean("disabled") == true) return@mapNotNull null
            ReasoningEffort.fromWireValue(variant.string("reasoningEffort") ?: name)
        }
        val default = ReasoningEffort.fromWireValue(options.string("reasoningEffort"))
        val known = (efforts + listOfNotNull(default)).distinct()
        if (known.isEmpty()) return null
        return ModelReasoningCapabilities(
            supportedEfforts = known.filter { it != ReasoningEffort.OFF && it != ReasoningEffort.DEFAULT },
            defaultEffort = default,
            defaultEnabled = default?.enablesReasoning,
            canDisable = ReasoningEffort.OFF in known,
        )
    }

    private fun validateStorage(options: JsonObject) {
        if (options["store"] != null && options.boolean("store") != false) {
            invalid(OpenCodeImportError.UNSUPPORTED_STORAGE)
        }
    }

    private fun headers(parent: JsonObject, key: String): List<CustomHeader> {
        val headers = parent.objectOrEmpty(key, OpenCodeImportError.INVALID_HEADERS).map { (name, entry) ->
            val value = (entry as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content
                ?: invalid(OpenCodeImportError.INVALID_HEADERS)
            if (hasExternalReference(value)) invalid(OpenCodeImportError.INVALID_HEADERS)
            CustomHeader(name, value)
        }
        if (CustomHeaderFilter.validationError(headers) != null) invalid(OpenCodeImportError.INVALID_HEADERS)
        return headers
    }

    private fun JsonObject.objectOrEmpty(key: String, reason: OpenCodeImportError): JsonObject {
        val entry = this[key] ?: return JsonObject(emptyMap())
        return entry as? JsonObject ?: invalid(reason)
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content

    private fun JsonObject.boolean(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.booleanOrNull

    private fun JsonObject.positiveInt(key: String): Int? {
        val entry = this[key] ?: return null
        return (entry as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.intOrNull?.takeIf { it > 0 }
            ?: invalid(OpenCodeImportError.INVALID_MODEL)
    }

    private fun invalid(reason: OpenCodeImportError): Nothing = throw OpenCodeImportException(reason)

    @Serializable
    private data class Config(
        val provider: Map<String, Provider> = emptyMap(),
        val model: String? = null,
    )

    @Serializable
    private data class Provider(
        val npm: String? = null,
        val name: String? = null,
        val options: JsonObject = JsonObject(emptyMap()),
        @Serializable(with = ModelDefinitionsSerializer::class)
        val models: Map<String, JsonObject> = emptyMap(),
    )

    /** Read entries directly so duplicate keys are checked before they can overwrite each other. */
    private object ModelDefinitionsSerializer : KSerializer<Map<String, JsonObject>> {
        private val delegate = MapSerializer(String.serializer(), JsonObject.serializer())
        override val descriptor: SerialDescriptor = delegate.descriptor

        override fun deserialize(decoder: Decoder): Map<String, JsonObject> = decoder.decodeStructure(descriptor) {
            val models = linkedMapOf<String, JsonObject>()
            var entries = 0
            while (true) {
                val keyIndex = decodeElementIndex(descriptor)
                if (keyIndex == CompositeDecoder.DECODE_DONE) break
                val id = decodeStringElement(descriptor, keyIndex)
                val valueIndex = decodeElementIndex(descriptor)
                if (valueIndex != keyIndex + 1) invalid(OpenCodeImportError.INVALID_JSON)
                val model = decodeSerializableElement(descriptor, valueIndex, JsonObject.serializer())
                val previous = models.put(id, model)
                if (previous != null && previous != model) invalid(OpenCodeImportError.CONFLICTING_MODEL)
                entries++
                if (models.size > MAX_MODELS || entries > MAX_MODEL_ENTRIES) {
                    invalid(OpenCodeImportError.INVALID_MODEL)
                }
            }
            models
        }

        override fun serialize(encoder: Encoder, value: Map<String, JsonObject>) = delegate.serialize(encoder, value)
    }
}
