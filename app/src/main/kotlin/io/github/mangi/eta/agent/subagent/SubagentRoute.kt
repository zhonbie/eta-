package io.github.mangi.eta.agent.subagent

import org.json.JSONArray
import org.json.JSONObject

/** 仅向模型暴露已授权的服务商和模型名，内部 id 用于在本机精确恢复路由。 */
internal data class SubagentRoute(
    val provider: String,
    val providerName: String,
    val model: String,
    val id: String,
    val efforts: List<String>,
) {
    companion object {
        fun list(routes: List<SubagentRoute>, args: JSONObject): String {
            val provider = args.optString("provider").trim()
            val model = args.optString("model").trim()
            require(provider.isNotEmpty() || model.isEmpty()) { "查询模型需要同时提供 provider" }
            val result = JSONObject().put("ok", true)
            if (provider.isEmpty()) {
                val groups = routes.distinctBy { it.provider }.map {
                    JSONObject().put("provider", it.provider).put("name", it.providerName)
                }
                return result.put("providers", JSONArray(groups)).toString()
            }
            val models = routes.filter { it.provider == provider && (model.isEmpty() || it.model == model) }
            require(models.isNotEmpty()) { "该服务商或模型未授权或不可用" }
            return result.put("models", JSONArray(models.map {
                JSONObject().put("provider", it.provider).put("model", it.model)
                    .put("reasoning_efforts", JSONArray(it.efforts))
            })).toString()
        }

        fun select(routes: List<SubagentRoute>, args: JSONObject): SubagentRoute? {
            val provider = args.optString("provider").trim()
            val model = args.optString("model").trim()
            val effort = args.optString("reasoning_effort").trim()
            if (provider.isEmpty() && model.isEmpty() && effort.isEmpty()) return null
            require(provider.isNotEmpty() && model.isNotEmpty()) { "provider 与 model 必须成对指定" }
            require(!args.optBoolean("fork") && args.optString("resume").isBlank()) {
                "fork 和 resume 使用原会话模型，请省略显式路由"
            }
            val route = routes.singleOrNull { it.provider == provider && it.model == model }
                ?: error("模型未授权、不可用或路由不唯一，请用 list_subagent_models 查询")
            require(effort.isEmpty() || effort in route.efforts) { "模型不支持该推理强度" }
            return route
        }
    }
}
