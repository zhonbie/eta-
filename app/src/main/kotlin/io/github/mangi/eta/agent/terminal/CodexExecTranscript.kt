package io.github.mangi.eta.agent.terminal

import org.json.JSONObject

/** `codex exec --json` 与 app-server 的字段不同，在协议边界转换为同一条目。 */
internal class CodexExecTranscript(
    private val prefix: String = "exec",
    private val onItem: (CodexItem) -> Unit = {},
) {
    var sessionId: String? = null
        private set
    var reply: String? = null
        private set
    var failure: String? = null
        private set
    var usage: CodexTokenUsage? = null
        private set

    @Synchronized
    fun accept(line: String) {
        val event = runCatching { JSONObject(line) }.getOrNull() ?: return
        when (event.string("type")) {
            "thread.started" -> event.string("thread_id").takeIf(String::isNotBlank)?.let { sessionId = it }
            "turn.failed", "error" -> failure = event.optJSONObject("error")?.string("message")
                ?.takeIf(String::isNotBlank) ?: event.string("message").ifBlank { "远程 Codex 执行失败" }
            "turn.completed" -> event.optJSONObject("usage")?.let { value ->
                usage = CodexTokenUsage.parse(JSONObject()
                    .put("inputTokens", value.opt("input_tokens"))
                    .put("outputTokens", value.opt("output_tokens"))
                    .put("cachedInputTokens", value.opt("cached_input_tokens")))
            }
            "item.started", "item.updated", "item.completed" -> {
                val source = event.optJSONObject("item") ?: return
                if (source.string("id").isBlank()) return
                val completed = event.string("type") == "item.completed"
                val normalized = JSONObject(source.toString())
                when (source.string("type")) {
                    "agent_message" -> {
                        normalized.put("type", "agentMessage")
                        if (completed) source.string("text").takeIf(String::isNotBlank)?.let { reply = it }
                    }
                    "reasoning" -> normalized.put("type", "plan")
                    "command_execution" -> normalized.put("type", "commandExecution")
                        .put("aggregatedOutput", source.string("aggregated_output"))
                        .put("exitCode", source.opt("exit_code"))
                    "file_change" -> normalized.put("type", "fileChange")
                    "mcp_tool_call" -> normalized.put("type", "mcpToolCall")
                    "web_search" -> normalized.put("type", "webSearch")
                    else -> return
                }
                CodexItem.parse(normalized, prefix, running = !completed)?.let(onItem)
            }
        }
    }
}
