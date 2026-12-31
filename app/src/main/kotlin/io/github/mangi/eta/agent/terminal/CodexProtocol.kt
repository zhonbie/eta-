package io.github.mangi.eta.agent.terminal

import org.json.JSONArray
import org.json.JSONObject

internal data class CodexThread(val id: String, val title: String, val cwd: String, val model: String, val provider: String) {
    companion object {
        fun parse(row: JSONObject) = CodexThread(
            row.getString("id"),
            row.string("name").ifBlank { row.string("preview").lineSequence().firstOrNull().orEmpty().take(85) }
                .ifBlank { "新会话" },
            row.getString("cwd"),
            row.string("model"),
            row.string("modelProvider"),
        )
    }
}

internal data class CodexItem(val id: String, val title: String, val text: String, val isMessage: Boolean = false) {
    companion object {
        fun parse(item: JSONObject, turnId: String): CodexItem? {
            val id = "$turnId:${item.getString("id")}"
            return when (item.string("type")) {
                "userMessage" -> CodexItem(id, "你", item.optJSONArray("content").codexObjects()
                    .filter { it.string("type") == "text" }.joinToString("\n") { it.string("text") }, true)
                "agentMessage" -> CodexItem(id, "Codex", item.string("text"), true)
                "plan" -> CodexItem(id, "计划", item.string("text"))
                "commandExecution" -> CodexItem(id, "终端命令" + item.exitCode(),
                    listOf(item.string("command"), item.string("aggregatedOutput").takeLast(12000))
                        .filter { it.isNotBlank() }.joinToString("\n\n"))
                "fileChange" -> CodexItem(id, "文件改动", item.optJSONArray("changes").codexObjects()
                    .joinToString("\n\n") { change ->
                        val path = change.string("path")
                        val diff = change.string("diff").take(6000)
                        if (diff.isBlank()) path else "$path\n$diff"
                    }.take(20000))
                "mcpToolCall" -> CodexItem(id, "MCP 工具", listOf(item.string("server"), item.string("tool"))
                    .filter { it.isNotEmpty() }.joinToString(" / "))
                "webSearch" -> CodexItem(id, "网页搜索", item.string("query"))
                else -> null
            }
        }

        private fun JSONObject.exitCode() = if (isNull("exitCode")) "" else " · 退出码 ${optInt("exitCode")}"
    }
}

internal data class CodexApproval(val id: Any, val title: String, val detail: String)

internal fun codexApproval(method: String, id: Any, params: JSONObject): CodexApproval? = when (method) {
    "item/commandExecution/requestApproval" -> CodexApproval(
        id, "允许在 Codex 沙箱外执行这条命令？",
        listOf(params.string("command"), params.string("cwd"), params.string("reason"),
            params.optJSONObject("networkApprovalContext")?.string("host").orEmpty())
            .filter { it.isNotBlank() }.joinToString("\n"),
    )
    "item/fileChange/requestApproval" -> CodexApproval(id, "允许额外的文件写入？",
        listOf(params.string("grantRoot"), params.string("reason")).filter { it.isNotBlank() }.joinToString("\n"))
    else -> null
}

internal fun codexRequest(id: Int, method: String, params: JSONObject?) =
    JSONObject().put("id", id).put("method", method).apply { params?.let { put("params", it) } }

internal fun JSONObject.string(name: String): String = if (isNull(name)) "" else optString(name)
internal fun JSONArray?.codexObjects(): List<JSONObject> = if (this == null) emptyList() else
    (0 until length()).mapNotNull { optJSONObject(it) }
