package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.agent.auth.EncryptedProviderCredentialStorage
import io.github.mangi.eta.agent.auth.ProviderCredential
import java.net.URI
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal data class CodexChannel(
    val id: String,
    val name: String,
    val endpoint: String,
    val model: String,
    val note: String = "",
) {
    val host: String get() = URI(endpoint).host

    companion object {
        fun validateUrl(raw: String): String {
            val uri = runCatching { URI(raw.trim()) }.getOrNull()
            require(uri?.scheme == "https" && uri.host != null && uri.rawUserInfo == null &&
                uri.rawQuery == null && uri.fragment == null) { "请输入 HTTPS API 地址，地址中不要包含凭据、查询参数或片段。" }
            return uri.toASCIIString().trimEnd('/').removeSuffix("/responses")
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
            CodexChannel(row.getString("id"), row.getString("name"), row.getString("endpoint"),
                row.getString("model"), row.optString("note"))
        }
    }

    fun activeId(): String? = preferences.getString("active_channel", null)
    fun active(): CodexChannel? = activeId()?.let { id ->
        checkNotNull(list().find { it.id == id }) { "所选渠道已不存在，请到模型渠道重新选择。" }
    }

    fun select(id: String?) {
        require(id == null || list().any { it.id == id })
        check(preferences.edit().putString("active_channel", id).commit()) { "无法保存渠道选择" }
    }

    fun save(existing: CodexChannel?, name: String, url: String, model: String, note: String, key: String) {
        require(name.trim().length in 1..100 && model.trim().length in 1..200 && note.length <= 200) {
            "请填写名称和模型 ID，名称最多 100 字，模型 ID 和备注最多 200 字。"
        }
        val endpoint = CodexChannel.validateUrl(url)
        val channel = CodexChannel(existing?.id ?: UUID.randomUUID().toString(), name.trim(), endpoint, model.trim(), note.trim())
        require(key.isNotBlank() || (existing != null && endpoint == existing.endpoint)) {
            "新增渠道或更改 API 地址时，请输入该地址的 API Key。"
        }
        if (key.isNotBlank()) {
            val trimmed = key.trim()
            require(trimmed.length <= 4096 && trimmed.all { it in '!'..'~' }) { "API Key 格式不正确。" }
            credentials.write(keyId(channel), ProviderCredential("codex_channel", "eta", accessToken = trimmed))
        }
        val all = list()
        write(if (existing == null) all + channel else all.map { if (it.id == channel.id) channel else it }, activeId())
        if (existing != null && existing.endpoint != channel.endpoint) credentials.delete(keyId(existing))
    }

    fun delete(id: String) {
        val all = list()
        val channel = all.find { it.id == id } ?: return
        write(all.filterNot { it.id == id }, activeId().takeUnless { it == id })
        credentials.delete(keyId(channel))
    }

    fun secret(channel: CodexChannel): String =
        credentials.read(keyId(channel))?.accessToken?.takeIf { it.isNotBlank() }
            ?: error("请重新填写所选渠道的 API Key。")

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
                .put("model", it.model).put("note", it.note))
        }
        check(preferences.edit().putString("channels", rows.toString()).putString("active_channel", active).commit()) {
            "无法保存模型渠道"
        }
    }

    private fun keyId(channel: CodexChannel) = "codex-workspace-channel:${channel.id}:${channel.endpoint}"
}
