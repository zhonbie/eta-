package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.agent.auth.EncryptedProviderCredentialStorage
import io.github.mangi.eta.agent.auth.ProviderCredential
import io.github.mangi.eta.agent.model.provider.CustomHeaderFilter
import io.github.mangi.eta.data.model.CustomHeader
import java.net.URI
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal enum class CodexChannelProtocol(val label: String, val suffix: String) {
    RESPONSES("OpenAI Responses", "/responses"),
    CHAT_COMPLETIONS("OpenAI 兼容", "/chat/completions"),
    ANTHROPIC("Anthropic", "/messages"),
    GEMINI("Gemini", ""),
}

/** How a Codex relay authenticates requests. Secrets stay in the private pipe,
 * then Codex reads them through env_key or env_http_headers. */
internal object CodexChannelAuthModes {
    const val API_KEY = "api_key"
    const val API_KEY_HEADER = "api_key_header"
    const val NONE = "none"
    val values = listOf(API_KEY, API_KEY_HEADER, NONE)
}

internal data class CodexChannel(
    val id: String,
    val name: String,
    val endpoint: String,
    val model: String,
    val note: String = "",
    val modelCatalogUrl: String = "",
    val authMode: String = CodexChannelAuthModes.API_KEY,
    val authHeaderName: String = "x-api-key",
    val alternateAddresses: Map<CodexChannelProtocol, String> = emptyMap(),
    val models: List<String> = listOf(model),
) {
    val addresses: Map<CodexChannelProtocol, String>
        get() = buildMap {
            if (endpoint.isNotEmpty()) put(CodexChannelProtocol.RESPONSES, endpoint)
            putAll(alternateAddresses)
        }

    val supportsCodex: Boolean get() = endpoint.isNotEmpty()
    val host: String get() = URI(addresses.values.first()).host

    companion object {
        fun validateUrl(raw: String, protocol: CodexChannelProtocol = CodexChannelProtocol.RESPONSES): String {
            val uri = runCatching { URI(raw.trim()) }.getOrNull()
            require(uri?.scheme == "https" && uri.host != null && uri.rawUserInfo == null &&
                uri.rawQuery == null && uri.fragment == null) { "请输入 HTTPS API 地址，地址中不要包含凭据、查询参数或片段。" }
            val address = uri.toASCIIString().trimEnd('/')
            return if (protocol.suffix.isEmpty()) address else address.removeSuffix(protocol.suffix).trimEnd('/')
        }

        fun validateCatalogUrl(raw: String, baseUrl: String): String {
            val catalog = requireNotNull(runCatching { URI(raw.trim()) }.getOrNull()) {
                "模型目录必须与 Responses 地址使用相同 HTTPS 主机和端口，避免向其他服务转发凭据。"
            }
            val base = requireNotNull(runCatching { URI(baseUrl.trim()) }.getOrNull()) {
                "模型目录必须与 Responses 地址使用相同 HTTPS 主机和端口，避免向其他服务转发凭据。"
            }
            require(catalog.scheme.equals("https", true) && catalog.host != null &&
                catalog.rawUserInfo == null && catalog.rawQuery == null && catalog.fragment == null &&
                base.scheme.equals("https", true) && base.host != null &&
                catalog.host.equals(base.host, true) && catalog.port == base.port) {
                "模型目录必须与 Responses 地址使用相同 HTTPS 主机和端口，避免向其他服务转发凭据。"
            }
            return catalog.toASCIIString().trimEnd('/')
        }
    }
}

internal data class CodexDefaults(val model: String = "", val effort: String = "", val sandbox: String = "workspace-write")

internal class CodexChannels(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("codex_workspace", Context.MODE_PRIVATE)
    private val credentials = EncryptedProviderCredentialStorage(context)

    fun list(): List<CodexChannel> {
        val data = JSONArray(preferences.getString("channels", "[]") ?: "[]")
        return (0 until data.length()).map { index ->
            val row = data.getJSONObject(index)
            val alternate = row.optJSONObject("alternateAddresses")
            val model = row.getString("model")
            val models = row.optJSONArray("models")
            CodexChannel(
                id = row.getString("id"),
                name = row.getString("name"),
                endpoint = row.getString("endpoint"),
                model = model,
                note = row.optString("note"),
                modelCatalogUrl = row.optString("modelCatalogUrl"),
                authMode = row.optString("authMode", CodexChannelAuthModes.API_KEY)
                    .takeIf { it in CodexChannelAuthModes.values } ?: CodexChannelAuthModes.API_KEY,
                authHeaderName = row.optString("authHeaderName", "x-api-key").ifBlank { "x-api-key" },
                alternateAddresses = CodexChannelProtocol.entries
                    .filter { it != CodexChannelProtocol.RESPONSES && alternate?.has(it.name) == true }
                    .associateWith { requireNotNull(alternate).getString(it.name) },
                models = (models?.let { array -> List(array.length()) { array.getString(it) } }.orEmpty() + model)
                    .distinct(),
            )
        }
    }

    fun activeId(): String? = preferences.getString("active_channel", null)
    fun active(): CodexChannel? = activeId()?.let { id ->
        checkNotNull(list().find { it.id == id }) { "所选渠道已不存在，请到模型渠道重新选择。" }
    }

    fun select(id: String?) = synchronized(channelLock) {
        require(id == null || list().any { it.id == id && it.supportsCodex }) {
            "先添加支持 Codex 的 OpenAI Responses 地址。"
        }
        check(preferences.edit().putString("active_channel", id).commit()) { "无法保存渠道选择" }
    }

    fun selectModel(id: String, model: String) = synchronized(channelLock) {
        val all = list()
        val channel = requireNotNull(all.find { it.id == id }) { "渠道已删除。" }
        require(channel.supportsCodex && model in channel.models) { "该模型已不可用。" }
        write(all.map { if (it.id == id) it.copy(model = model) else it }, id)
    }

    fun save(
        id: String?,
        name: String,
        addresses: Map<CodexChannelProtocol, String>,
        models: List<String>,
        note: String,
        key: String,
        modelCatalogUrl: String = "",
        authMode: String = CodexChannelAuthModes.API_KEY,
        authHeaderName: String = "x-api-key",
        headers: Map<String, String>? = null,
    ) = synchronized(channelLock) {
        val normalizedModels = models.map { it.trim() }.distinct()
        require(name.trim().length in 1..100 && note.length <= 200 &&
            normalizedModels.isNotEmpty() && normalizedModels.all { it.length in 1..200 }) {
            "请填写名称和至少一个模型 ID，名称最多 100 字，每个模型 ID 和备注最多 200 字。"
        }
        require(addresses.isNotEmpty() && addresses.values.all { it.isNotBlank() }) { "请填写接口地址。" }
        require(authMode in CodexChannelAuthModes.values) { "认证方式不受支持。" }
        val normalizedCatalog = modelCatalogUrl.trim()
        if (normalizedCatalog.isNotBlank()) {
            CodexChannel.validateCatalogUrl(normalizedCatalog, addresses[CodexChannelProtocol.RESPONSES].orEmpty())
        }
        val normalizedAuthHeaderName = authHeaderName.trim()
        if (authMode == CodexChannelAuthModes.API_KEY_HEADER) {
            require(normalizedAuthHeaderName.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) &&
                normalizedAuthHeaderName.lowercase() !in setOf(
                    "host", "content-length", "connection", "transfer-encoding", "content-encoding",
                    "accept-encoding", "expect", "keep-alive", "proxy-connection", "upgrade",
                )) { "API Key 请求头名称不受支持。" }
        }
        val all = list()
        val existing = id?.let { channelId ->
            checkNotNull(all.find { it.id == channelId }) { "渠道已删除。" }
        }
        val normalized = addresses.mapValues { (protocol, address) -> CodexChannel.validateUrl(address, protocol) }
        val channel = CodexChannel(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = name.trim(),
            endpoint = normalized[CodexChannelProtocol.RESPONSES].orEmpty(),
            model = existing?.model?.takeIf { it in normalizedModels } ?: normalizedModels.first(),
            note = note.trim(),
            modelCatalogUrl = normalizedCatalog,
            authMode = authMode,
            authHeaderName = normalizedAuthHeaderName,
            alternateAddresses = normalized - CodexChannelProtocol.RESPONSES,
            models = normalizedModels,
        )
        val previousKeyId = existing?.let(::keyId)
        val credentialId = keyId(channel)
        val previousCredential = existing?.let { runCatching { credentials.read(previousKeyId ?: keyId(it)) }.getOrNull() }
        val rawHeaders = headers ?: previousCredential?.customHeaders.orEmpty()
        require(rawHeaders.keys.map(String::trim).map(String::lowercase).distinct().size == rawHeaders.size) {
            "自定义请求头名称不能重复。"
        }
        val configuredHeaders = rawHeaders
            .mapKeys { it.key.trim() }
            .toSortedMap(String.CASE_INSENSITIVE_ORDER)
            .also { pairs ->
                require(pairs.size <= 32) { "自定义请求头最多 32 个。" }
                val values = pairs.map { (name, value) -> CustomHeader(name, value) }
                CustomHeaderFilter.validationError(values)?.let { message -> throw IllegalArgumentException(message) }
                require(values.all { it.value.length <= 4096 }) { "自定义请求头值最多 4096 个字符。" }
            }
        val secret = if (authMode == CodexChannelAuthModes.NONE) {
            ""
        } else if (key.isBlank()) {
                require(previousKeyId == credentialId && previousCredential?.accessToken?.isNotBlank() == true) {
                    "新增渠道或更改接口地址时，请输入该渠道的 API Key。"
                }
                requireNotNull(previousCredential).accessToken
        } else validateKey(key)
        // 先记下旧凭据：渠道配置落盘失败时把 Key 一并回滚，
        // 避免「Key 已换、渠道还是旧地址」的半成功状态。
        val shouldWriteCredential = key.isNotBlank() || configuredHeaders.isNotEmpty() || authMode == CodexChannelAuthModes.NONE
        val oldCredentialAtNewId = runCatching { credentials.read(credentialId) }.getOrNull()
        if (shouldWriteCredential) {
            credentials.write(credentialId, ProviderCredential(
                "codex_channel", "eta", accessToken = secret, customHeaders = configuredHeaders,
            ))
        }
        val active = activeId().takeUnless { it == channel.id && !channel.supportsCodex }
        try {
            write(if (existing == null) all + channel else all.map { if (it.id == channel.id) channel else it }, active)
        } catch (failure: Exception) {
            if (shouldWriteCredential) {
                runCatching {
                    if (oldCredentialAtNewId != null) {
                        credentials.write(credentialId, oldCredentialAtNewId)
                    } else {
                        credentials.delete(credentialId)
                    }
                }
            }
            throw failure
        }
        if (previousKeyId != null && previousKeyId != credentialId) credentials.delete(previousKeyId)
    }

    /**
     * 通道共享：把一个供应商的地址/Key/模型同步进 Codex 渠道配置。
     * 同协议同地址的已有渠道原地更新（保留其名称、备注、其他协议地址与模型），
     * 否则新建。Key 经 [save] 写入本机加密凭据存储，不落明文配置。
     * 返回 true 表示新建，false 表示更新已有渠道。
     */
    fun syncFromProvider(
        name: String,
        protocol: CodexChannelProtocol,
        address: String,
        models: List<String>,
        key: String,
    ): Boolean = synchronized(channelLock) {
        // 同步必须带明确的 Key：草稿里清空了 Key 就报错，
        // 不能悄悄复用渠道里存的旧 Key 还报同步成功。
        require(key.isNotBlank()) { "请先填写 API Key 再同步。" }
        val normalized = CodexChannel.validateUrl(address, protocol)
        val existing = list().firstOrNull { it.addresses[protocol] == normalized }
        save(
            id = existing?.id,
            name = existing?.name ?: name.trim().take(100),
            addresses = (existing?.addresses ?: emptyMap()) + (protocol to normalized),
            models = ((existing?.models ?: emptyList()) + models).distinct(),
            note = existing?.note.orEmpty(),
            key = key,
            modelCatalogUrl = existing?.modelCatalogUrl.orEmpty(),
            authMode = existing?.authMode ?: CodexChannelAuthModes.API_KEY,
            authHeaderName = existing?.authHeaderName ?: "x-api-key",
            headers = existing?.let { headers(it) },
        )
        existing == null
    }

    fun catalogKey(existing: CodexChannel?, protocol: CodexChannelProtocol, address: String, entered: String): String {
        if (entered.isNotBlank()) return validateKey(entered)
        if (existing?.authMode == CodexChannelAuthModes.NONE && existing.addresses[protocol] == address) return ""
        require(existing != null && existing.addresses[protocol] == address) {
            "请先填写这个接口的 API Key。"
        }
        return secret(existing)
    }

    private fun validateKey(key: String): String = key.trim().also {
        require(it.length in 1..4096 && it.all { character -> character in '!'..'~' }) { "API Key 格式不正确。" }
    }

    fun delete(id: String) = synchronized(channelLock) {
        val all = list()
        val channel = all.find { it.id == id } ?: return@synchronized
        write(all.filterNot { it.id == id }, activeId().takeUnless { it == id })
        credentials.delete(keyId(channel))
    }

    fun secret(channel: CodexChannel): String =
        credentials.read(keyId(channel))?.accessToken?.takeIf { it.isNotBlank() }
            ?: error("请重新填写所选渠道的 API Key。")

    fun headers(channel: CodexChannel): Map<String, String> =
        credentials.read(keyId(channel))?.customHeaders.orEmpty()

    fun defaults(): CodexDefaults = CodexDefaults(
        preferences.getString("model", "").orEmpty(),
        preferences.getString("effort", "").orEmpty(),
        preferences.getString("sandbox", "workspace-write").takeIf { it in setOf("read-only", "workspace-write") }
            ?: "workspace-write",
    )

    fun saveDefaults(defaults: CodexDefaults) {
        check(preferences.edit().putString("model", defaults.model.trim().take(200))
            .putString("effort", defaults.effort).putString("sandbox", defaults.sandbox).commit()) { "无法保存默认值" }
    }

    private fun write(channels: List<CodexChannel>, active: String?) {
        val rows = JSONArray()
        channels.forEach {
            rows.put(JSONObject().put("id", it.id).put("name", it.name).put("endpoint", it.endpoint)
                .put("model", it.model).put("models", JSONArray(it.models)).put("note", it.note)
                .put("modelCatalogUrl", it.modelCatalogUrl).put("authMode", it.authMode)
                .put("authHeaderName", it.authHeaderName)
                .put("alternateAddresses", JSONObject().apply {
                    it.alternateAddresses.forEach { (protocol, address) -> put(protocol.name, address) }
                }))
        }
        check(preferences.edit().putString("channels", rows.toString()).putString("active_channel", active).commit()) {
            "无法保存模型渠道"
        }
    }

    private companion object {
        val channelLock = Any()
    }

    private fun keyId(channel: CodexChannel): String {
        val prefix = "codex-workspace-channel:${channel.id}:"
        if (channel.alternateAddresses.isEmpty()) return prefix + channel.endpoint
        val addresses = JSONArray()
        CodexChannelProtocol.entries.forEach { protocol ->
            channel.addresses[protocol]?.let { addresses.put(JSONArray().put(protocol.name).put(it)) }
        }
        return prefix + addresses.toString()
    }
}
