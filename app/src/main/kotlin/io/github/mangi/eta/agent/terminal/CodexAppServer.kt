package io.github.mangi.eta.agent.terminal

import io.github.mangi.eta.agent.runtime.AgentRunController
import java.io.BufferedReader
import java.io.Closeable
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/** The workspace has its own native Codex history and login, outside the ordinary chat runtime. */
internal object CodexWorkspace {
    const val PREPARE_HOME = """export CODEX_HOME="${'$'}HOME/.eta-codex"; mkdir -p -m 700 "${'$'}CODEX_HOME" || exit 1;"""
    const val CLIENT = "eta_codex"
    const val API_KEY_ENV = "ETA_CODEX_CHANNEL_KEY"
}

internal class CodexAppServer(
    terminal: TerminalExecutionContext,
    channel: CodexChannel? = null,
    private val secret: String? = null,
    private val customHeaders: Map<String, String> = emptyMap(),
    private val authMode: String = channel?.authMode ?: CodexChannelAuthModes.API_KEY,
    private val authHeaderName: String = channel?.authHeaderName ?: "x-api-key",
    controller: AgentRunController = AgentRunController(),
) : Closeable {
    private val supervisor = ShellProcessSupervisor()
    private val binding = controller.register(::closeProcesses)
    private val responses = ArrayBlockingQueue<JSONObject>(128)
    private val stderr = ByteArrayOutputCollector()
    private val process: Process
    private val input: java.io.BufferedWriter
    private var readerThread: Thread? = null
    private var counter = 0
    var onEvent: (JSONObject) -> Unit = {}
    var onApproval: (CodexApproval) -> Boolean = { false }
    /** Eta 共享工具执行回调（dynamicTools）：返回结果文本与是否失败。 */
    var onDynamicTool: ((name: String, arguments: JSONObject) -> Pair<String, Boolean>)? = null

    init {
        try {
            require(terminal.linuxReady && terminal.linuxIdentity == "user") { "请先安装 PRoot Linux 与 Codex CLI。" }
            val cwd = terminal.linuxWorkspacePath
            process = checkNotNull(supervisor.startShellProcess(
                identity = "user",
                command = "cd ${shellQuote(cwd)} && ${launchCommand(channel, customHeaders, authMode, authHeaderName)}",
                mergeStderr = false,
                environment = terminal.linuxEnvironment,
                linuxRootfsPath = terminal.linuxRootfsPath,
                linuxSharedMounts = terminal.sharedMounts,
            )) { "无法启动 Codex，请检查 Linux 工具环境。" }
            input = process.outputStream.bufferedWriter(Charsets.UTF_8)
            if (channel != null && authMode != CodexChannelAuthModes.NONE) {
                check(!secret.isNullOrBlank() && secret.all { it in '!'..'~' })
                // Send credentials over the private process pipe, without placing them in a shell command or config file.
                input.write(secret)
                input.newLine()
            }
            customHeaders.toSortedMap(String.CASE_INSENSITIVE_ORDER).values.forEach { value ->
                check(value.all { it == '\\t' || it in ' '..'~' })
                input.write(value)
                input.newLine()
            }
            if ((channel != null && authMode != CodexChannelAuthModes.NONE) || customHeaders.isNotEmpty()) {
                input.flush()
            }
            thread(name = "codex-stderr", isDaemon = true) {
                runCatching { process.errorStream.use { stderr.readFrom(it, 8192) } }
            }
            readerThread = thread(name = "codex-jsonrpc", isDaemon = true) {
                try {
                    process.inputStream.bufferedReader().use { readOutput(it) }
                } catch (_: Exception) {
                    responses.offer(JSONObject().put("etaTransportError", true))
                } finally {
                    responses.offer(JSONObject().put("etaClosed", true))
                }
            }
            call("initialize", JSONObject()
                .put("clientInfo", JSONObject().put("name", CodexWorkspace.CLIENT).put("title", "Eta Codex").put("version", "1"))
                .put("capabilities", JSONObject().put("experimentalApi", true)))
            write(JSONObject().put("method", "initialized"))
        } catch (failure: Exception) {
            binding.close()
            closeProcesses()
            controller.throwIfCancelled()
            throw failure
        }
    }

    private fun readOutput(reader: BufferedReader) {
        val line = StringBuilder()
        val chunk = CharArray(8192)
        while (true) {
            val count = reader.read(chunk)
            if (count < 0) break
            for (i in 0 until count) {
                if (chunk[i] == '\n') {
                    if (line.isNotBlank()) responses.put(JSONObject(line.toString()))
                    line.setLength(0)
                } else {
                    check(line.length < 8 * 1024 * 1024)
                    line.append(chunk[i])
                }
            }
        }
        if (line.isNotBlank()) responses.put(JSONObject(line.toString()))
    }

    @Synchronized
    private fun write(message: JSONObject) {
        input.write(message.toString())
        input.newLine()
        input.flush()
    }

    fun call(method: String, params: JSONObject = JSONObject(), timeoutSeconds: Long = 30): JSONObject {
        val id = ++counter
        write(codexRequest(id, method, params))
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (true) {
            val message = next(deadline)
            if (!message.has("method") && message.optInt("id", -1) == id) {
                message.optJSONObject("error")?.let { error(redact(it.string("message")).take(1200)) }
                return message.optJSONObject("result") ?: JSONObject()
            }
            dispatch(message)
        }
    }

    fun runTurn(threadId: String, turnId: String): JSONObject {
        val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(30)
        while (true) {
            val message = next(deadline)
            val params = message.optJSONObject("params")
            if (message.string("method") == "turn/completed" && params?.string("threadId") == threadId) {
                val turn = params.optJSONObject("turn")
                if (turn != null && turn.string("id") == turnId) return turn
            }
            dispatch(message)
        }
    }

    private fun next(deadline: Long): JSONObject {
        val remaining = deadline - System.nanoTime()
        val event = if (remaining > 0) responses.poll(remaining, TimeUnit.NANOSECONDS) else null
        checkNotNull(event) { "等待 Codex 响应超时。" }
        check(!event.optBoolean("etaTransportError")) { "Codex 返回了无法读取的消息。" }
        check(!event.optBoolean("etaClosed")) {
            val detail = redact(stderr.bytes().decodeToString()).trim().takeLast(1200)
            listOf("Codex 已退出。请检查 CLI 版本、登录状态和 Linux 环境。", detail).filter { it.isNotEmpty() }.joinToString("\n")
        }
        return event
    }

    private fun dispatch(message: JSONObject) {
        val method = message.string("method")
        if (method.isEmpty()) return
        if (!message.has("id")) {
            onEvent(message)
            return
        }
        val id = message.get("id")
        val params = message.optJSONObject("params") ?: JSONObject()
        val approval = codexApproval(method, id, params)
        val output = when {
            approval != null -> JSONObject().put("decision",
                if (approval.detail.isNotBlank() && onApproval(approval.copy(detail = redact(approval.detail)))) "accept" else "decline")
            method == "item/permissions/requestApproval" -> JSONObject().put("permissions", JSONObject()).put("scope", "turn")
            method == "item/tool/requestUserInput" -> JSONObject().put("answers", JSONObject())
            method == "item/tool/call" -> {
                val handler = onDynamicTool
                if (handler == null) {
                    JSONObject().put("success", false).put("contentItems", JSONArray().put(
                        JSONObject().put("type", "inputText").put("text", "Eta 工具未接入")))
                } else {
                    val (text, failed) = runCatching {
                        handler(params.string("tool"), params.optJSONObject("arguments") ?: JSONObject())
                    }.getOrElse { (it.message ?: "工具执行失败") to true }
                    JSONObject().put("success", !failed).put("contentItems", JSONArray().put(
                        JSONObject().put("type", "inputText").put("text", redact(text).take(60000))))
                }
            }
            method == "mcpServer/elicitation/request" -> JSONObject().put("action", "decline")
            else -> null
        }
        write(JSONObject().put("id", id).apply {
            if (output != null) put("result", output)
            else put("error", JSONObject().put("code", -32601).put("message", "Unsupported client request"))
        })
    }

    fun redact(value: String): String = (listOfNotNull(secret) + customHeaders.values)
        .filter { it.isNotEmpty() }
        .fold(value) { result, sensitive -> result.replace(sensitive, "••••") }

    private fun closeProcesses() {
        supervisor.beginClosing()
        supervisor.takeRemainingProcesses().forEach(supervisor::terminateAndReap)
        readerThread?.interrupt()
        responses.offer(JSONObject().put("etaClosed", true))
    }

    override fun close() {
        binding.close()
        try {
            // EOF lets the native server flush its rollout and SQLite state before it exits.
            runCatching { input.close() }
            runCatching { process.waitFor(3, TimeUnit.SECONDS) }
        } finally {
            closeProcesses()
        }
    }

    fun projectInstructions(cwd: String): String = call("config/read", JSONObject().put("cwd", cwd))
        .getJSONObject("config").string("developer_instructions")

    companion object {
        private val etaSyncInstructions = """
            You share Eta's full tool registry as dynamic tools (ssh_hosts, ssh_exec,
            ssh_codex, present_file, GitHub, memory, spaces, browser, device and more).
            Use them instead of saying a capability is missing. When the user asks for a
            file, deliver it with present_file; do not only paste code or a path. Do not
            repeat the same code block twice. If a terminal command exits non-zero, read
            the output, fix the cause and retry; use require_escalated when the sandbox
            blocks it, instead of stopping at exit code 1.
        """.trimIndent()

        private val prootInstructions = """
            This Codex session runs inside Android PRoot. If a shell tool reports that it cannot start
            bubblewrap, mount the sandbox, or create a user namespace, explain the failure and use the
            shell tool's require_escalated option for the specific project command that needs to run.
            Include the command's purpose in the approval request. The user decides whether to allow it
            outside the Codex sandbox. If the user declines, respect that decision.
        """.trimIndent()

        fun launchCommand(
            channel: CodexChannel?,
            customHeaders: Map<String, String> = emptyMap(),
            authMode: String = channel?.authMode ?: CodexChannelAuthModes.API_KEY,
            authHeaderName: String = channel?.authHeaderName ?: "x-api-key",
        ): String = buildString {
            val orderedHeaders = customHeaders.toSortedMap(String.CASE_INSENSITIVE_ORDER)
            append(CodexWorkspace.PREPARE_HOME).append(" ")
            if (channel != null && authMode != CodexChannelAuthModes.NONE) {
                append("IFS= read -r ${CodexWorkspace.API_KEY_ENV} || exit 1; export ${CodexWorkspace.API_KEY_ENV}; ")
            }
            orderedHeaders.keys.forEachIndexed { index, _ ->
                val variable = headerEnvironmentName(index)
                append("IFS= read -r $variable || exit 1; export $variable; ")
            }
            append("exec codex app-server --listen stdio://")
            val excludedSecrets = (listOf(CodexWorkspace.API_KEY_ENV, "OPENAI_API_KEY", "CODEX_API_KEY") +
                orderedHeaders.keys.mapIndexed { index, _ -> headerEnvironmentName(index) })
                .joinToString(",") { tomlString(it) }
            val config = mutableListOf(
                "shell_environment_policy.inherit=\"none\"",
                "shell_environment_policy.exclude=[$excludedSecrets]",
            )
            if (channel != null) {
                config += "model_provider=\"eta-channel-${channel.id}\""
                val provider = "model_providers.eta-channel-${channel.id}"
                config += "$provider.name=\"Eta custom Responses\""
                config += "$provider.base_url=${JSONObject.quote(channel.endpoint).replace("\\/", "/")}"
                config += "$provider.wire_api=\"responses\""
                config += "$provider.requires_openai_auth=false"
                if (channel.modelCatalogUrl.isNotBlank()) {
                    config += "$provider.model_catalog_url=${JSONObject.quote(channel.modelCatalogUrl).replace("\\/", "/")}"
                }
                customHeaders.forEach { (name, value) ->
                    require(name.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")))
                    require(value.all { it == '\\t' || it in ' '..'~' })
                }
                val headerBindings = orderedHeaders.keys.mapIndexed { index, name ->
                    "${tomlString(name)}=${tomlString(headerEnvironmentName(index))}"
                }
                if (authMode != CodexChannelAuthModes.NONE) {
                    if (authMode == CodexChannelAuthModes.API_KEY_HEADER) {
                        val authBinding = "${tomlString(authHeaderName)}=${tomlString(CodexWorkspace.API_KEY_ENV)}"
                        config += "$provider.env_http_headers={${(headerBindings + authBinding).joinToString(",")}}"
                    } else {
                        config += "$provider.env_key=\"${CodexWorkspace.API_KEY_ENV}\""
                    }
                } else if (headerBindings.isNotEmpty()) {
                    config += "$provider.env_http_headers={${headerBindings.joinToString(",")}}"
                }
            }
            config.forEach { append(" -c ").append(shellQuote(it)) }
        }

        private fun tomlString(value: String): String =
            JSONObject.quote(value).replace("\\/", "/")

        private fun headerEnvironmentName(index: Int): String = "ETA_CODEX_CHANNEL_HEADER_$index"

        fun threadListParams(cursor: String?): JSONObject = JSONObject()
            .put("modelProviders", JSONArray())
            .put("sourceKinds", JSONArray(listOf("vscode", "appServer")))
            .put("limit", 40).apply { cursor?.let { put("cursor", it) } }

        fun threadParams(
            cwd: String,
            defaults: CodexDefaults,
            thread: CodexThread?,
            channel: CodexChannel?,
            projectInstructions: String = "",
            dynamicTools: JSONArray? = null,
        ): JSONObject =
            JSONObject().put("cwd", cwd).put("sandbox", defaults.sandbox).put("approvalPolicy", "on-request")
                .put("approvalsReviewer", "user").apply {
                    if (thread == null) put("threadSource", CodexWorkspace.CLIENT)
                    else put("threadId", thread.id).put("excludeTurns", true)
                    put("developerInstructions", listOf(projectInstructions, prootInstructions, etaSyncInstructions)
                        .filter { it.isNotBlank() }.joinToString("\n\n"))
                    put("modelProvider", channel?.let { "eta-channel-${it.id}" } ?: "openai")
                    val model = channel?.model ?: thread?.takeIf { it.provider == "openai" }?.model.orEmpty()
                        .ifBlank { defaults.model }
                    if (model.isNotBlank()) put("model", model)
                    // Eta 全部工具同步给 Codex（共享注册表生成，Eta 新增自动跟随）。
                    if (dynamicTools != null && dynamicTools.length() > 0) {
                        put("dynamicTools", dynamicTools)
                    }
                }
    }
}
