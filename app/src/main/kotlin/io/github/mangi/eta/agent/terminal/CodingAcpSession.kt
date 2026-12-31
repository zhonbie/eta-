package io.github.mangi.eta.agent.terminal

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** ACP exchanges one JSON-RPC message per line over the agent's stdin and stdout. */
internal class CodingAcpSession(
    context: Context,
    process: Process,
    private val agent: CodingAgentBackend,
    conversationId: String,
    private val cwd: String,
    private val rootfs: String?,
    private val model: String,
    private val onText: (String) -> Unit,
    private val onTool: (String, String, String) -> Unit,
) {
    private val input = process.inputStream.bufferedReader()
    private val output = process.outputStream.bufferedWriter()
    private val preferences = context.getSharedPreferences("coding_acp_sessions", Context.MODE_PRIVATE)
    private val key = "${agent.id}:$rootfs:$cwd:$conversationId"
    private var nextId = 0
    private var streaming = false
    private var activeSession: String? = null
    private var modelSelection: CodingAcpModelSelection? = null
    private val text = StringBuilder()

    fun prompt(current: String, withHistory: String): String {
        val init = request("initialize", JSONObject().put("protocolVersion", 1)
            .put("clientCapabilities", JSONObject()).put("clientInfo", JSONObject().put("name", "Eta").put("version", "1")))
        val capabilities = init.optJSONObject("agentCapabilities")
        val params = JSONObject().put("cwd", cwd).put("mcpServers", JSONArray())
        val previousId = preferences.getString(key, null)
        val loaded = if (previousId != null && capabilities?.optBoolean("loadSession") == true) {
            activeSession = previousId
            runCatching { request("session/load", JSONObject(params.toString()).put("sessionId", previousId)) }.getOrNull()
                .also { if (it == null) modelSelection = null }
        } else null
        val resumed = loaded != null
        val state = loaded ?: request("session/new", params)
        val sessionId = if (resumed) checkNotNull(previousId) else state.getString("sessionId")
        activeSession = sessionId
        updateModels(state)
        if (modelSelection == null) CodingAgentModels.rememberOptions(agent, rootfs, emptyList())
        if (model.isNotBlank() && model != modelSelection?.current) {
            val selection = modelSelection ?: CodingAcpModelSelection(null, "", emptyList())
            val updated = request(selection.method(), selection.parameters(sessionId, model))
            updateModels(updated)
        }
        streaming = true
        val content = JSONObject().put("type", "text").put("text", if (resumed) current else withHistory)
        request("session/prompt", JSONObject().put("sessionId", sessionId).put("prompt", JSONArray().put(content)))
        if (text.isNotBlank()) preferences.edit().putString(key, sessionId).apply()
        return text.toString()
    }

    private fun updateModels(state: JSONObject) {
        val selection = acpModelSelection(state) ?: return
        modelSelection = selection
        CodingAgentModels.rememberOptions(agent, rootfs, selection.options)
    }

    private fun request(method: String, params: JSONObject): JSONObject {
        val id = ++nextId
        send(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params))
        while (true) {
            val line = checkNotNull(input.readLine()) { "ACP 连接已关闭（$method）" }
            val message = runCatching { JSONObject(line) }.getOrNull() ?: continue
            if (!message.has("method") && message.optInt("id", -1) == id) {
                message.optJSONObject("error")?.let { error("$method · ${it.optString("message").take(600)}") }
                return message.optJSONObject("result") ?: JSONObject()
            }
            if (message.has("method")) handle(message)
        }
    }

    private fun send(message: JSONObject) {
        output.write(message.toString())
        output.newLine()
        output.flush()
    }

    private fun handle(message: JSONObject) {
        val method = message.optString("method")
        if (message.has("id")) {
            val response = JSONObject().put("jsonrpc", "2.0").put("id", message.get("id"))
            if (method == "session/request_permission") {
                response.put("result", JSONObject().put("outcome", JSONObject().put("outcome", "cancelled")))
            } else {
                response.put("error", JSONObject().put("code", -32601).put("message", "Client method unavailable"))
            }
            send(response)
            return
        }
        if (method != "session/update") return
        val params = message.optJSONObject("params") ?: return
        if (params.optString("sessionId") != activeSession) return
        val update = params.optJSONObject("update") ?: return
        if (update.optString("sessionUpdate") == "config_option_update") updateModels(update)
        if (!streaming) return
        when (update.optString("sessionUpdate")) {
            "agent_message_chunk" -> {
                val delta = update.optJSONObject("content")?.optString("text").orEmpty()
                check(text.length + delta.length <= 512 * 1024) { "代理回复过长" }
                text.append(delta)
                if (delta.isNotEmpty()) onText(delta)
            }
            "tool_call", "tool_call_update" -> onTool(
                update.optString("toolCallId"), update.optString("title"),
                update.optString("status", "in_progress"),
            )
        }
    }
}
