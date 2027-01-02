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

internal data class CodexItem(
    val id: String,
    val title: String,
    val text: String,
    val isMessage: Boolean = false,
    val reply: CodexReplyStats? = null,
    /** present_file 文件卡载荷（与 Eta 对话同一格式），非空时渲染文件卡。 */
    val filePayload: String? = null,
    val isThinking: Boolean = false,
    val toolName: String? = null,
    val state: CodexItemState = CodexItemState.Unknown,
    val command: String? = null,
    val images: List<String> = emptyList(),
) {
    val isReply: Boolean get() = isMessage && title == "Codex"

    companion object {
        fun parse(item: JSONObject, turnId: String, running: Boolean = false): CodexItem? {
            val id = "$turnId:${item.getString("id")}"
            val parsed = when (item.string("type")) {
                "userMessage" -> CodexItem(id, "你", item.optJSONArray("content").codexObjects()
                    .filter { it.string("type") == "text" }.joinToString("\n") { it.string("text") }, true,
                    images = item.optJSONArray("content").codexObjects().filter { it.string("type") == "image" }
                        .mapNotNull { it.string("url").takeIf(String::isNotBlank) })
                "agentMessage" -> CodexItem(id, "Codex", item.string("text"), true)
                "reasoning" -> CodexItem(id, "思考", item.optJSONArray("summary").codexText()
                    .ifBlank { item.optJSONArray("content").codexText() }, isThinking = true)
                "plan" -> CodexItem(id, "计划", item.string("text"), isThinking = true)
                "commandExecution" -> CodexItem(id, "终端命令" + item.exitCode(),
                    listOf(item.string("command"), item.string("aggregatedOutput").takeLast(12000))
                        .filter { it.isNotBlank() }.joinToString("\n\n"),
                    toolName = "terminal_exec", command = item.string("command").takeIf(String::isNotBlank))
                "fileChange" -> CodexItem(id, "文件改动", item.optJSONArray("changes").codexObjects()
                    .joinToString("\n\n") { change ->
                        val path = change.string("path")
                        val diff = change.string("diff").take(6000)
                        if (diff.isBlank()) path else "$path\n$diff"
                    }.take(20000), toolName = "edit_file")
                "mcpToolCall" -> CodexItem(id, "MCP 工具", listOf(item.string("server"), item.string("tool"))
                    .filter { it.isNotEmpty() }.joinToString(" / "), toolName = "mcp__" + item.string("tool"))
                "webSearch" -> CodexItem(id, "网页搜索", item.string("query"), toolName = "web_search")
                "dynamicToolCall" -> CodexItem(id, "Eta 工具 · " + item.string("tool"),
                    item.optJSONArray("contentItems").codexObjects()
                        .joinToString("\n") { it.string("text") }.take(12000), toolName = item.string("tool"))
                else -> null
            } ?: return null
            val failed = item.string("status") in setOf("failed", "declined") ||
                (!item.isNull("exitCode") && item.optInt("exitCode") != 0) ||
                (item.has("success") && !item.optBoolean("success"))
            return parsed.copy(state = when {
                failed -> CodexItemState.Failed
                running || item.string("status") == "inProgress" -> CodexItemState.Running
                else -> CodexItemState.Completed
            })
        }

        private fun JSONObject.exitCode() = if (isNull("exitCode")) "" else " · 退出码 ${optInt("exitCode")}"
    }
}

internal enum class CodexItemState { Unknown, Running, Completed, Failed }

private fun JSONArray?.codexText(): String = if (this == null) "" else
    (0 until length()).mapNotNull { index ->
        when (val value = opt(index)) {
            is String -> value
            is JSONObject -> value.string("text")
            else -> null
        }
    }.joinToString("\n\n")

internal fun List<CodexItem>.withCodexDelta(id: String, delta: String, thinking: Boolean = false): List<CodexItem> {
    val old = find { it.id == id }
    val updated = (old ?: CodexItem(id, if (thinking) "思考" else "Codex", "",
        isMessage = !thinking, isThinking = thinking)).copy(
        text = (old?.text.orEmpty() + delta).take(512 * 1024), state = CodexItemState.Running,
    )
    return if (old == null) this + updated else map { if (it.id == id) updated else it }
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


internal data class CodexReplyStats(val model: String, val usage: CodexTokenUsage?) {
    fun toJson(): JSONObject = JSONObject().put("model", model).put("usage", usage?.toJson())

    companion object {
        fun parse(value: JSONObject) = CodexReplyStats(
            value.string("model"),
            value.optJSONObject("usage")?.let(CodexTokenUsage::parse),
        )
    }
}

internal data class CodexTokenUsage(
    val input: Int,
    val output: Int,
    val cached: Int,
    val reasoning: Int,
    val cacheWrite: Int,
) {
    private fun counts() = listOf(input, output, cached, reasoning, cacheWrite)

    operator fun plus(other: CodexTokenUsage): CodexTokenUsage {
        val values = counts().zip(other.counts()) { a, b -> (a.toLong() + b).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }
        return CodexTokenUsage(values[0], values[1], values[2], values[3], values[4])
    }

    fun since(previous: CodexTokenUsage): CodexTokenUsage? {
        val values = counts().zip(previous.counts(), Int::minus)
        if (values.any { it < 0 }) return null
        return CodexTokenUsage(values[0], values[1], values[2], values[3], values[4])
    }

    fun toJson(): JSONObject = JSONObject()
        .put("inputTokens", input).put("outputTokens", output)
        .put("cachedInputTokens", cached).put("reasoningOutputTokens", reasoning)
        .put("cacheWriteInputTokens", cacheWrite)

    companion object {
        fun parse(value: JSONObject): CodexTokenUsage? {
            fun count(field: String): Int? = value.optLong(field, -1).takeIf { it >= 0 }
                ?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()
            return CodexTokenUsage(
                count("inputTokens") ?: return null,
                count("outputTokens") ?: return null,
                count("cachedInputTokens") ?: 0,
                count("reasoningOutputTokens") ?: 0,
                count("cacheWriteInputTokens") ?: 0,
            )
        }
    }
}

/** The first event's last request excludes previous turns. Subsequent events expose cumulative totals. */
internal class CodexTurnUsage {
    private var previousTotal: CodexTokenUsage? = null
    var usage: CodexTokenUsage? = null
        private set

    fun update(value: JSONObject) {
        val last = value.optJSONObject("last")?.let(CodexTokenUsage::parse) ?: return
        val total = value.optJSONObject("total")?.let(CodexTokenUsage::parse) ?: return
        val increment = previousTotal?.let(total::since) ?: last
        usage = usage?.plus(increment) ?: increment
        previousTotal = total
    }
}

internal fun List<CodexItem>.withReplyStats(stats: CodexReplyStats?): List<CodexItem> {
    if (stats == null) return this
    val index = indexOfLast { it.isReply && it.text.isNotBlank() }
    if (index < 0) return this
    return toMutableList().apply { this[index] = this[index].copy(reply = stats) }
}
