package io.github.mangi.eta.agent.subagent

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import io.github.mangi.eta.data.model.SubagentSettings
import org.json.JSONArray
import org.json.JSONObject

/**
 * 声明给主 Agent 的同构 `subagent` 委派工具 Schema。
 *
 * 不预设硬编码职业角色，通过 `readonly` 与 `fork` 两个正交原语控制副作用边界与上下文继承，
 * 使主会话与子分身共享一致的系统提示与工具前缀缓存。
 */
internal object AgentSubagentToolCatalog {
    const val TOOL_NAME = "subagent"
    /** 保留历史工具名常量仅用于旧会话日志摘要兼容渲染，不再向模型发布该工具。 */
    const val LEGACY_PROFILE_TOOL_NAME = "subagent_profile"

    const val LIST_MODELS = "list_subagent_models"
    val controls = setOf("list_agents", "wait_agent", "send_message", "interrupt_agent")
    val names = controls + setOf(TOOL_NAME, LIST_MODELS)

    private fun field(text: String, type: String = "string") =
        JSONObject().put("type", type).put("description", text)

    fun appendSchemas(tools: JSONArray, settings: SubagentSettings = SubagentSettings()) {
        tools.put(schema(settings))
        fun add(name: String, description: String, props: JSONObject = JSONObject(), vararg required: String) {
            tools.put(AgentToolSchema.function(name, description, JSONObject().put("type", "object")
                .put("properties", props).put("required", JSONArray(required.toList())).put("additionalProperties", false)))
        }
        if (settings.allowModelSelection) {
            add(LIST_MODELS, "列出授权路由。无参数查服务商，传 provider 查模型，再传 model 查推理强度。",
                JSONObject().put("provider", field("服务商 ID")).put("model", field("接口模型名")))
        }
        add("list_agents", "查看本轮主会话派发的后台子任务及状态。")
        add("wait_agent", "等待后台子任务完成并领取结果，有其他工作时先继续处理。",
            JSONObject().put("timeout_ms", field("最长等待毫秒数，默认 30000", "integer")))
        add("send_message", "给本轮后台子任务补充指令。已结束的任务可用 subagent 的 resume 续接。",
            JSONObject().put("agent", field("子任务名称")).put("message", field("补充指令")), "agent", "message")
        add("interrupt_agent", "停止本轮指定后台子任务及其下级。",
            JSONObject().put("agent", field("子任务名称")), "agent")
    }

    fun schema(settings: SubagentSettings = SubagentSettings()): JSONObject {
        val description = "派发独立子智能体执行聚焦子任务并返回汇总结果，将冗长的中间工具输出隔离在子上下文之外。" +
            "互不依赖的多个子任务可在同一轮并行调用。readonly=true 启用只读沙箱，适合多源检索与取证；" +
            "fork=true 继承当前会话已完成轮次并复用前缀缓存，fork=false 以干净上下文启动。"
        val properties = JSONObject()
            .put(
                "description",
                JSONObject()
                    .put("type", "string")
                    .put("minLength", 1)
                    .put("maxLength", 120)
                    .put("description", "展示在时间线上的简短任务标题（3–8 字，使用用户语言）。"),
            )
            .put(
                "name",
                JSONObject()
                    .put("type", "string")
                    .put("maxLength", 32)
                    .put(
                        "description",
                        "可选的语义化短名，在当前会话内唯一：1–32 位小写字母、数字或连字符，以小写字母开头（如 \"crash-log\"、\"ui-fixer\"），不能为 \"lead\"；省略时默认 \"agent-1\"、\"agent-2\"。",
                    ),
            )
            .put(
                "prompt",
                JSONObject()
                    .put("type", "string")
                    .put("minLength", 1)
                    .put("maxLength", 24_000)
                    .put("description", "交给子智能体的任务指令：fork=false 时写清目标、路径、范围与验收标准；fork=true 或使用 resume 时只写增量指令。"),
            )
            .put(
                "readonly",
                JSONObject()
                    .put("type", "boolean")
                    .put(
                        "description",
                        "可选（默认 false）。设为 true 启用执行器级只读沙箱，阻止文件写入、终端执行、设备修改与屏幕手势，适合纯调研与取证。",
                    ),
            )
            .put(
                "fork",
                JSONObject()
                    .put("type", "boolean")
                    .put(
                        "description",
                        "可选（默认 false）。设为 true 时继承当前会话截至本轮前已完成的全部轮次并复用缓存；不可与 resume 同时使用。",
                    ),
            )
            .put(
                "resume",
                JSONObject()
                    .put("type", "string")
                    .put("maxLength", 64)
                    .put(
                        "description",
                        "可选，传入当前会话先前返回的 subagent_id（如 \"crash-log\" 或 \"agent-1\"）以续接其上下文。",
                    ),
            )
        properties.put("background", field("仅主会话可用。true 立即返回名称，结果自动送回，可用 wait_agent 等待。默认 false 同步返回。", "boolean"))
        if (settings.autoSteps) {
            properties.put("max_steps", field("按任务复杂度选择轮数，含最后汇报。查证 8–12，排错 16–24，复杂实现 32–64。最多 ${settings.effectiveMaxSteps}。", "integer")
                .put("minimum", 8).put("maximum", settings.effectiveMaxSteps))
        }
        if (settings.allowModelSelection) {
            properties.put("provider", field("list_subagent_models 列出的服务商 ID，仅用于新建独立任务"))
                .put("model", field("该服务商授权的接口模型名，必须与 provider 成对使用"))
                .put("reasoning_effort", field("所选模型支持的推理强度，可省略"))
        }
        val parameters = JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("required", JSONArray(listOf("description", "prompt")))
            .put("additionalProperties", false)
        return AgentToolSchema.function(
            name = TOOL_NAME,
            description = description,
            parameters = parameters,
        )
    }
}
