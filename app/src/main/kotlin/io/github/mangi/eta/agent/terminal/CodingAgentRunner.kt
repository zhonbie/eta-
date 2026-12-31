package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.config.Prefs
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

internal object CodingAgentModels {
    fun get(agent: CodingAgentBackend): String =
        Prefs.localAgentPreferences()?.getString("coding_model_${agent.id}", "").orEmpty()

    fun options(agent: CodingAgentBackend, rootfs: String?): List<CodingAcpModel> {
        val saved = Prefs.localAgentPreferences()?.getString(optionsKey(agent, rootfs), null) ?: return emptyList()
        val data = runCatching { JSONArray(saved) }.getOrNull() ?: return emptyList()
        return (0 until data.length()).mapNotNull { index ->
            val row = data.optJSONObject(index) ?: return@mapNotNull null
            CodingAcpModel(row.optString("id"), row.optString("name"))
        }
    }

    fun rememberOptions(agent: CodingAgentBackend, rootfs: String?, options: List<CodingAcpModel>) {
        val data = JSONArray()
        options.forEach { data.put(JSONObject().put("id", it.id).put("name", it.name)) }
        Prefs.localAgentPreferences()?.edit()?.putString(optionsKey(agent, rootfs), data.toString())?.apply()
    }

    private fun optionsKey(agent: CodingAgentBackend, rootfs: String?): String =
        "coding_models_${agent.id}_${rootfs.orEmpty()}"

    fun save(agent: CodingAgentBackend, model: String) {
        Prefs.localAgentPreferences()?.edit()?.putString("coding_model_${agent.id}", model.trim())?.apply()
    }
}

internal fun runCodingAgent(
    context: Context,
    terminal: TerminalExecutionContext?,
    agent: CodingAgentBackend,
    conversationId: String,
    history: List<AgentModelClient.ConversationMessage>,
    prompt: String,
    controller: AgentRunController,
    onText: (String) -> Unit,
    onTool: (id: String, name: String, status: String) -> Unit,
): String {
    require(terminal != null && terminal.linuxReady && terminal.linuxIdentity == "user") {
        "请在设置中准备 PRoot Linux 环境并安装 ${agent.label}。"
    }
    val turns = JSONArray()
    for (entry in history) {
        if (entry.role in setOf("assistant", "user") && entry.content.isNotBlank()) {
            turns.put(JSONObject().put("role", entry.role).put("content", entry.content))
        }
    }
    val fullPrompt = if (turns.length() == 0) prompt else "Conversation history (JSON):\n$turns\n\nUser request:\n$prompt"
    val model = CodingAgentModels.get(agent)
    val modelOption = if (model.isBlank()) "" else " --model ${shellQuote(model)}"
    val nativeSessions = context.getSharedPreferences("coding_cli_sessions", Context.MODE_PRIVATE)
    val nativeKey = "${agent.id}:${terminal.linuxRootfsPath}:${terminal.effectiveLinuxCwd}:$conversationId"
    val savedSession = nativeSessions.getString(nativeKey, null)
    val session = savedSession?.takeIf { Regex("[0-9a-fA-F-]{36}").matches(it) }
    val command = when (agent) {
        CodingAgentBackend.CODEX -> if (session == null) {
            "codex exec --json --sandbox read-only --skip-git-repo-check --color never$modelOption -"
        } else {
            "codex -c 'sandbox_mode=\"read-only\"' exec resume --json --skip-git-repo-check$modelOption ${shellQuote(session)} -"
        }
        CodingAgentBackend.CLAUDE -> {
            val resume = session?.let { " --resume ${shellQuote(it)}" }.orEmpty()
            "claude --print --verbose --output-format stream-json --include-partial-messages --permission-mode plan$modelOption$resume"
        }
        else -> "${agent.executable} ${agent.acpArguments.orEmpty()}"
    }
    val supervisor = ShellProcessSupervisor()
    fun stop() {
        supervisor.beginClosing()
        supervisor.takeRemainingProcesses().forEach(supervisor::terminateAndReap)
    }
    val binding = controller.register(::stop)
    val worker = Executors.newSingleThreadExecutor()
    try {
        controller.throwIfCancelled()
        val process = checkNotNull(supervisor.startShellProcess(
            identity = "user",
            command = "cd ${shellQuote(terminal.effectiveLinuxCwd)} && exec $command",
            mergeStderr = false,
            environment = terminal.linuxEnvironment,
            linuxRootfsPath = terminal.linuxRootfsPath,
            linuxSharedMounts = terminal.sharedMounts,
        )) { "无法启动 ${agent.label}，请检查 Linux 环境与安装状态。" }
        val stderr = ByteArrayOutputCollector()
        val drain = thread(name = "coding-agent-stderr", isDaemon = true) {
            process.errorStream.use { stderr.readFrom(it, 8192) }
        }
        var nativeSessionId: String? = null
        val response = worker.submit<String> {
            if (agent.acpArguments != null) {
                CodingAcpSession(
                    context, process, agent, conversationId, terminal.effectiveLinuxCwd, terminal.linuxRootfsPath, model, onText, onTool,
                ).prompt(prompt, fullPrompt)
            } else {
                readCodingCli(process, agent, if (session == null) fullPrompt else prompt, onText, onTool) {
                    nativeSessionId = it
                }
            }
        }
        val text = try {
            response.get(300, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            error("${agent.label} 执行超时")
        } catch (error: java.util.concurrent.ExecutionException) {
            controller.throwIfCancelled()
            throw (error.cause ?: error)
        }
        controller.throwIfCancelled()
        if (agent.acpArguments == null) {
            check(process.waitFor(5, TimeUnit.SECONDS)) { "${agent.label} 未正常退出" }
            drain.join(500)
            if (process.exitValue() != 0) {
                val diagnostic = stderr.bytes().decodeToString().trim().takeLast(1000)
                if (session != null && listOf("session not found", "thread not found", "no rollout found").any {
                    diagnostic.contains(it, ignoreCase = true)
                }) {
                    nativeSessions.edit().remove(nativeKey).apply()
                    error("${agent.label} 的旧会话已失效。请重试，白泽会用聊天记录恢复上下文。")
                }
                error("${agent.label} 执行失败（${process.exitValue()}）\n$diagnostic")
            }
        }
        nativeSessionId?.takeIf { it.isNotBlank() && text.isNotBlank() }?.let {
            nativeSessions.edit().putString(nativeKey, it).apply()
        }
        return text.trim().also { check(it.isNotEmpty()) { "${agent.label} 未返回文本，请检查登录状态。" } }
    } finally {
        binding.close()
        stop()
        worker.shutdownNow()
    }
}

private fun readCodingCli(
    process: Process,
    agent: CodingAgentBackend,
    prompt: String,
    onText: (String) -> Unit,
    onTool: (String, String, String) -> Unit,
    onSession: (String) -> Unit,
): String {
    val input = thread(name = "coding-agent-stdin", isDaemon = true) {
        runCatching { process.outputStream.bufferedWriter().use { it.write(prompt) } }
    }
    val text = StringBuilder()
    var failure: String? = null
    fun append(chunk: String) {
        check(text.length + chunk.length <= 512 * 1024) { "代理回复过长" }
        text.append(chunk)
        if (chunk.isNotEmpty()) onText(chunk)
    }
    process.inputStream.bufferedReader().useLines { lines ->
        lines.forEach { line ->
            val event = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
            val type = event.optString("type")
            if (agent == CodingAgentBackend.CODEX) {
                if (type == "thread.started") onSession(event.optString("thread_id"))
                val item = event.optJSONObject("item")
                if (item != null && type.startsWith("item.")) {
                    val kind = item.optString("type")
                    if (kind == "agent_message" && type == "item.completed") {
                        if (text.isNotEmpty()) append("\n\n")
                        append(item.optString("text"))
                    } else if (kind in setOf("command_execution", "file_change", "mcp_tool_call", "web_search")) {
                        onTool(item.optString("id"), kind, if (type == "item.started") "in_progress" else item.optString("status", "completed"))
                    }
                }
                if (type == "turn.failed" || type == "error") {
                    failure = event.optJSONObject("error")?.optString("message") ?: event.optString("message")
                }
            } else {
                if (type == "system" && event.optString("subtype") == "init") onSession(event.optString("session_id"))
                when (type) {
                    "stream_event" -> {
                        val stream = event.optJSONObject("event") ?: return@forEach
                        val delta = stream.optJSONObject("delta")
                        if (delta?.optString("type") == "text_delta") append(delta.optString("text"))
                        val block = stream.optJSONObject("content_block")
                        if (block?.optString("type") == "tool_use") {
                            onTool(block.optString("id"), block.optString("name"), "in_progress")
                        }
                    }
                    "user" -> {
                        val blocks = event.optJSONObject("message")?.optJSONArray("content") ?: return@forEach
                        for (index in 0 until blocks.length()) {
                            val block = blocks.optJSONObject(index) ?: continue
                            if (block.optString("type") == "tool_result") {
                                onTool(block.optString("tool_use_id"), "", if (block.optBoolean("is_error")) "failed" else "completed")
                            }
                        }
                    }
                    "result" -> if (event.optBoolean("is_error")) {
                        failure = event.optString("result", "Claude Code 执行失败")
                    } else if (text.isEmpty()) append(event.optString("result"))
                }
            }
        }
    }
    input.join(500)
    failure?.takeIf { it.isNotBlank() }?.let { error(it.take(1000)) }
    return text.toString()
}
