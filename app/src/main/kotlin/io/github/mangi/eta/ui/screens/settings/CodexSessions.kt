package io.github.mangi.eta.ui.screens.settings

import android.content.Context
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.terminal.CodexAppServer
import io.github.mangi.eta.agent.terminal.CodexApproval
import io.github.mangi.eta.agent.terminal.CodexChannels
import io.github.mangi.eta.agent.terminal.CodexItem
import io.github.mangi.eta.agent.media.PresentedFilePayload
import io.github.mangi.eta.agent.terminal.withCodexDelta
import io.github.mangi.eta.agent.terminal.CodexReplyStats
import io.github.mangi.eta.agent.terminal.CodexTurnUsage
import io.github.mangi.eta.agent.terminal.withReplyStats
import io.github.mangi.eta.agent.terminal.CodexThread
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.tool.EtaSharedToolRegistry
import io.github.mangi.eta.agent.terminal.codexObjects
import io.github.mangi.eta.agent.terminal.string
import io.github.mangi.eta.ui.app.launchForegroundExecution
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal data class CodexPage<T>(val items: List<T>, val cursor: String?)

internal object CodexSessions {
    data class Run(
        val thread: CodexThread?,
        val draftId: String,
        val cwd: String,
        val prompt: String,
        val items: List<CodexItem> = emptyList(),
        val turnId: String? = null,
        val reply: CodexReplyStats? = null,
        val approval: CodexApproval? = null,
        val running: Boolean = true,
        val error: String? = null,
        val images: List<String> = emptyList(),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val latestRun = MutableStateFlow<Run?>(null)
    private var controller: AgentRunController? = null
    @Volatile private var pendingApproval: Pair<Any, CompletableFuture<Boolean>>? = null

    fun list(context: Context, cursor: String?, archived: Boolean): CodexPage<CodexThread> =
        CodexAppServer(TerminalExecutionContext.capture(context)).use { server ->
            val data = server.call("thread/list", CodexAppServer.threadListParams(cursor).put("archived", archived))
            CodexPage(data.optJSONArray("data").codexObjects().map(CodexThread::parse), data.string("nextCursor").ifBlank { null })
        }

    fun read(context: Context, id: String): CodexThread =
        CodexAppServer(TerminalExecutionContext.capture(context)).use { server ->
            CodexThread.parse(server.call("thread/read", JSONObject().put("threadId", id)).getJSONObject("thread"))
        }

    private fun replyPreferences(context: Context, threadId: String) =
        context.getSharedPreferences("codex_reply_stats_$threadId", Context.MODE_PRIVATE)

    fun history(context: Context, id: String, cursor: String?): CodexPage<CodexItem> =
        CodexAppServer(TerminalExecutionContext.capture(context)).use { server ->
            val page = server.call("thread/turns/list", JSONObject().put("threadId", id).put("limit", 25)
                .put("itemsView", "full").put("sortDirection", "desc").apply { cursor?.let { put("cursor", it) } })
            val stats = replyPreferences(context, id)
            val items = page.optJSONArray("data").codexObjects().asReversed().flatMap { turn ->
                val turnId = turn.getString("id")
                val reply = stats.getString(turnId, null)?.let { raw ->
                    runCatching { CodexReplyStats.parse(JSONObject(raw)) }.getOrNull()
                }
                turn.optJSONArray("items").codexObjects().mapNotNull { CodexItem.parse(it, turnId) }
                    .withReplyStats(reply)
            }
            CodexPage(items, page.string("nextCursor").ifBlank { null })
        }

    /**
     * 批量删除 Codex 历史会话：优先 thread/delete 真删除；旧版 Codex 不支持时
     * 退回 thread/archive 归档（至少从历史列表消失）。返回成功条数，
     * 全部失败时抛错由调用方提示。运行中的会话由调用方排除。
     */
    fun delete(context: Context, ids: Collection<String>): Int {
        val targets = ids.distinct().filter { it.isNotBlank() }
        if (targets.isEmpty()) return 0
        var deleted = 0
        var lastFailure: Exception? = null
        CodexAppServer(TerminalExecutionContext.capture(context)).use { server ->
            for (id in targets) {
                val done = runCatching {
                    server.call("thread/delete", JSONObject().put("threadId", id))
                }.recoverCatching {
                    server.call("thread/archive", JSONObject().put("threadId", id))
                }
                done.onSuccess {
                    deleted++
                    runCatching {
                        replyPreferences(context, id).edit().clear().apply()
                    }
                }.onFailure { failure ->
                    lastFailure = failure as? Exception ?: Exception(failure.message)
                }
            }
        }
        if (deleted == 0 && lastFailure != null) throw lastFailure!!
        return deleted
    }

    fun archive(context: Context, id: String, archived: Boolean) {
        CodexAppServer(TerminalExecutionContext.capture(context)).use { server ->
            server.call(if (archived) "thread/archive" else "thread/unarchive", JSONObject().put("threadId", id))
        }
    }

    fun send(context: Context, draftId: String, thread: CodexThread?, cwd: String, prompt: String, images: List<String> = emptyList()) {
        if (latestRun.value?.running == true) return
        val app = context.applicationContext
        val runController = AgentRunController()
        controller = runController
        latestRun.value = Run(thread, draftId, cwd, prompt, images = images)
        val block: suspend () -> Unit = {
            runInterruptible(Dispatchers.IO) {
                try {
                    val terminal = TerminalExecutionContext.capture(app)
                    val channels = CodexChannels(app)
                    val channel = channels.active()
                    val defaults = channels.defaults()
                    val needsSecret = channel != null && channel.authMode != io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.NONE
                    val secret = channel?.takeIf { needsSecret }?.let(channels::secret)
                    val customHeaders = channel?.let(channels::headers).orEmpty()
                    CodexAppServer(
                        terminal, channel, secret, customHeaders,
                        channel?.authMode ?: io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.API_KEY,
                        channel?.authHeaderName ?: "x-api-key", runController,
                    ).use { server ->
                        var activeThread: String? = null
                        var activeTurn: String? = null
                        var model = ""
                        val usage = CodexTurnUsage()
                        fun publishStats() {
                            latestRun.update { it?.copy(reply = CodexReplyStats(model, usage.usage)) }
                        }
                        server.onDynamicTool = { name, arguments ->
                            val result = EtaSharedToolRegistry.execute(app, name, arguments)
                            result.command?.takeIf { PresentedFilePayload.decode(it) != null }?.let { payload ->
                                record(CodexItem(
                                    "file-${System.nanoTime()}", "文件", "", false,
                                    filePayload = payload,
                                ))
                            }
                            val failed = runCatching {
                                JSONObject(result.content).optBoolean("ok", true) == false
                            }.getOrDefault(false)
                            result.content to failed
                        }
                        server.onApproval = { approval ->
                            if (activeThread == null || runController.isCancelled) false else approve(approval)
                        }
                        server.onEvent = { message ->
                            val params = message.optJSONObject("params")
                            if (activeThread != null && params?.string("threadId") == activeThread) {
                                when (message.string("method")) {
                                    "thread/tokenUsage/updated" -> if (activeTurn == null || params.string("turnId") == activeTurn) {
                                        params.optJSONObject("tokenUsage")?.let(usage::update)
                                        publishStats()
                                    }
                                    "model/rerouted" -> if (activeTurn == null || params.string("turnId") == activeTurn) {
                                        params.string("toModel").takeIf { it.isNotBlank() }?.let {
                                            model = it
                                            publishStats()
                                        }
                                    }
                                    "item/agentMessage/delta" -> {
                                        val id = "${params.string("turnId")}:${params.string("itemId")}"
                                        val delta = server.redact(params.string("delta"))
                                        latestRun.update { run -> run?.copy(items = run.items.withCodexDelta(id, delta)) }
                                    }
                                    "item/reasoning/summaryTextDelta" -> {
                                        val id = "${params.string("turnId")}:${params.string("itemId")}"
                                        val delta = server.redact(params.string("delta"))
                                        latestRun.update { run -> run?.copy(items = run.items.withCodexDelta(id, delta, thinking = true)) }
                                    }
                                    "item/started", "item/completed" -> {
                                        val item = params.optJSONObject("item")?.let { CodexItem.parse(it, params.string("turnId"), running = message.string("method") == "item/started") }
                                        if (item != null && item.title != "你" && (item.text.isNotEmpty() || !item.isMessage)) {
                                            record(item.copy(text = server.redact(item.text), command = item.command?.let(server::redact)))
                                        }
                                    }
                                }
                            }
                        }
                        val instructions = server.projectInstructions(cwd)
                        val open = server.call(if (thread == null) "thread/start" else "thread/resume",
                            CodexAppServer.threadParams(cwd, defaults, thread, channel, instructions,
                                EtaSharedToolRegistry.codexDynamicTools(app)))
                        val native = CodexThread.parse(open.getJSONObject("thread"))
                        activeThread = native.id
                        model = open.string("model").ifBlank { native.model }
                        val input = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
                        images.take(4).forEach { image ->
                            require(image.startsWith("data:image/") && image.length <= 16_000_000) { "图片格式或大小不支持" }
                            input.put(JSONObject().put("type", "image").put("url", image))
                        }
                        val start = server.call("turn/start", JSONObject().put("threadId", native.id).put("input", input)
                            .apply { if (defaults.effort.isNotBlank()) put("effort", defaults.effort) })
                        // Codex materializes the thread when the first input is accepted.
                        val turnId = start.getJSONObject("turn").getString("id")
                        activeTurn = turnId
                        latestRun.update { it?.copy(thread = native, turnId = turnId) }
                        publishStats()
                        val turn = try {
                            server.runTurn(native.id, turnId)
                        } finally {
                            val reply = latestRun.value?.reply
                            if (reply != null && (reply.model.isNotBlank() || reply.usage != null)) {
                                replyPreferences(app, native.id).edit().putString(turnId, reply.toJson().toString()).apply()
                            }
                        }
                        val finalItems = turn.optJSONArray("items").codexObjects().mapNotNull { CodexItem.parse(it, turnId) }
                        // 协议 id 是消息身份；相同正文也可能属于两个合法条目。
                        finalItems.filter { it.title != "你" }.forEach { item ->
                            record(item.copy(text = server.redact(item.text), command = item.command?.let(server::redact)))
                        }
                        // 文件交付兜底：用户明确要文件但没发文件卡时，
                        // 把本轮改动文件直接发成文件卡（与 Eta 同规则，最多 5 个）。
                        val wantsFile = listOf("发我", "文件", "html", "下载")
                            .any { prompt.contains(it, ignoreCase = true) }
                        val hasFileCard = latestRun.value?.items
                            ?.any { it.filePayload != null } == true
                        if (wantsFile && !hasFileCard) {
                            finalItems.filter { it.title == "文件改动" }
                                .flatMap { it.text.lineSequence() }
                                .map { it.trim() }
                                .filter { it.startsWith("/") && !it.startsWith("@@") }
                                .distinct().take(5).forEach { path ->
                                    runCatching {
                                        val result = EtaSharedToolRegistry.execute(
                                            app, "present_file",
                                            JSONObject().put("path", path),
                                        )
                                        result.command?.takeIf { PresentedFilePayload.decode(it) != null }
                                            ?.let { payload ->
                                                record(CodexItem(
                                                    "file-${System.nanoTime()}", "文件", "",
                                                    false, filePayload = payload,
                                                ))
                                            }
                                    }
                                }
                        }
                        check(turn.string("status") == "completed") {
                            server.redact(turn.optJSONObject("error")?.string("message").orEmpty()).take(1200).ifBlank {
                                if (turn.string("status") == "interrupted") "已停止。" else "Codex 执行失败。"
                            }
                        }
                    }
                } catch (error: Exception) {
                    latestRun.update { it?.copy(error = if (runController.isCancelled) "已停止。" else
                        error.message?.take(1200) ?: "Codex 无法执行此任务。") }
                } finally {
                    latestRun.update { it?.copy(running = false, approval = null) }
                }
            }
        }
        scope.launchForegroundExecution(app, onUnavailable = {}, block = block) ?: scope.launch { block() }
    }

    private fun record(item: CodexItem) = latestRun.update { run ->
        val previous = run?.items?.find { it.id == item.id }
        val merged = if (item.isThinking && item.text.isBlank() && previous != null) item.copy(text = previous.text) else item
        run?.copy(items = run.items.upsert(merged))
    }

    fun answer(id: Any, allow: Boolean) {
        pendingApproval?.takeIf { it.first == id }?.second?.complete(allow)
    }

    private fun approve(request: CodexApproval): Boolean {
        val answer = CompletableFuture<Boolean>()
        pendingApproval = request.id to answer
        latestRun.update { it?.copy(approval = request) }
        return try {
            answer.get(5, TimeUnit.MINUTES)
        } catch (_: Exception) {
            false
        } finally {
            pendingApproval = null
            latestRun.update { it?.copy(approval = null) }
        }
    }

    fun stop() {
        val current = controller ?: return
        val answer = pendingApproval?.second
        scope.launch(Dispatchers.IO) {
            current.cancel()
            answer?.complete(false)
        }
    }

    private fun List<CodexItem>.upsert(item: CodexItem): List<CodexItem> =
        if (any { it.id == item.id }) map { if (it.id == item.id) item else it } else this + item
}
