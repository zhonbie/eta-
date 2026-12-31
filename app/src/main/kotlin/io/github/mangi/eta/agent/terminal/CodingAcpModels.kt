package io.github.mangi.eta.agent.terminal

import org.json.JSONArray
import org.json.JSONObject

internal data class CodingAcpModel(val id: String, val name: String)

internal data class CodingAcpModelSelection(
    val configId: String?,
    val current: String,
    val options: List<CodingAcpModel>,
) {
    fun method(): String = if (configId == null) "session/set_model" else "session/set_config_option"

    fun parameters(sessionId: String, model: String): JSONObject = JSONObject().put("sessionId", sessionId).apply {
        if (configId == null) put("modelId", model)
        else put("configId", configId).put("value", model)
    }
}

internal fun acpModelSelection(state: JSONObject): CodingAcpModelSelection? {
    val config = state.optJSONArray("configOptions").objects().firstOrNull {
        it.optString("category") == "model" && it.optString("type") == "select" && it.optString("id").isNotBlank()
    }
    if (config != null) {
        val options = config.optJSONArray("options").objects().flatMap { option ->
            option.optJSONArray("options")?.objects() ?: sequenceOf(option)
        }.mapNotNull { it.model("value") }.distinctBy(CodingAcpModel::id).take(100).toList()
        return CodingAcpModelSelection(config.optString("id"), config.optString("currentValue"), options)
    }
    val legacy = state.optJSONObject("models") ?: return null
    val options = legacy.optJSONArray("availableModels").objects().mapNotNull { it.model("modelId") }
        .distinctBy(CodingAcpModel::id).take(100).toList()
    return CodingAcpModelSelection(null, legacy.optString("currentModelId"), options)
}

private fun JSONArray?.objects(): Sequence<JSONObject> = if (this == null) emptySequence()
else (0 until length()).asSequence().mapNotNull(::optJSONObject)

private fun JSONObject.model(idField: String): CodingAcpModel? {
    val id = optString(idField)
    if (id.isBlank() || id.length > 300) return null
    return CodingAcpModel(id, optString("name", id).take(180))
}
