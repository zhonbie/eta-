package io.github.mangi.eta.agent.model.catalog

import org.json.JSONObject

/** 声明会话历史检索工具：默认读取当前会话，传入 `conversation_id` 时可跨会话分页或按关键词检索历史原文。 */
internal object AgentConversationToolCatalog {
    const val READ_HISTORY = "conversation_history"

    fun schema(): JSONObject = AgentToolSchema.function(
        name = READ_HISTORY,
        description = "检索/展开会话持久历史（含压缩归档的早期消息）。省略 conversation_id 读当前会话；" +
            "传 query 按关键词检索命中片段，省略则按 message_index/offset 分页展开，沿 next_* 继续。" +
            "不要把分页片段当完整历史；瞬时图片与思考签名不在其中。",
        parameters = JSONObject().put("type", "object").put("properties", JSONObject()
            .put(
                "conversation_id",
                JSONObject()
                    .put("type", "string")
                    .put("maxLength", 128)
                    .put("description", "可选历史会话 ID，省略读当前会话。"),
            )
            .put("query", JSONObject().put("type", "string").put("maxLength", 500))
            .put("message_index", JSONObject().put("type", "integer").put("minimum", 0))
            .put("offset", JSONObject().put("type", "integer").put("minimum", 0))
            .put("max_chars", JSONObject().put("type", "integer").put("minimum", 256).put("maximum", 8000))),
    )
}
