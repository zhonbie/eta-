package io.github.mangi.eta.ui.pet

import android.content.Context
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.runtime.GuiControlCoordinator
import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import io.github.mangi.eta.agent.runtime.ipc.AgentRuntimeWire
import io.github.mangi.eta.ui.screens.settings.CodexSessions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Both pet surfaces consume one projection. Conversation identifiers always retain their engine. */
internal data class PetRuntimeSnapshot(
    val mood: PetMood = PetMood.Idle,
    val running: Boolean = false,
    val bubble: String? = null,
    val engine: String = "eta",
    val conversationId: String? = null,
    val automationBusy: Boolean = false,
    val appForeground: Boolean = true,
    val runningCount: Int = 0,
    val subagentCount: Int = 0,
    val updatedAt: Long = 0L,
)

internal object PetRuntimeState {
    private data class Run(
        val conversationId: String,
        val startedAt: Long = System.currentTimeMillis(),
        val tools: MutableSet<String> = mutableSetOf(),
        val children: MutableSet<String> = mutableSetOf(),
        var compacting: Boolean = false,
        var waiting: Boolean = false,
        var speaking: Boolean = false,
    )

    private val lock = Any()
    private val runs = linkedMapOf<String, Run>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(PetRuntimeSnapshot())
    val state: StateFlow<PetRuntimeSnapshot> = mutableState.asStateFlow()
    private var app: Context? = null
    private var codex: CodexSessions.Run? = null
    private var foreground = true
    private var automation = false
    private var notice: PetRuntimeSnapshot? = null
    private var noticeVersion = 0L

    fun initialize(context: Context) {
        synchronized(lock) {
            if (app != null) return
            app = context.applicationContext
        }
        scope.launch {
            GuiControlCoordinator.shared.state.collect { gui ->
                synchronized(lock) {
                    automation = gui.ownerRunId != null && !gui.userPaused
                    publish()
                }
            }
        }
        scope.launch {
            var previous: CodexSessions.Run? = null
            CodexSessions.latestRun.collect { current ->
                synchronized(lock) {
                    codex = current
                    val old = previous
                    if (current?.running == true && old?.running != true) clearNotice("codex", current.thread?.id ?: current.draftId)
                    if (old?.running == true && current != null && !current.running) {
                        if (current.error != "已停止。") {
                            showNotice(PetRuntimeSnapshot(
                                mood = if (current.error == null) PetMood.Done else PetMood.Failed,
                                engine = "codex", conversationId = current.thread?.id ?: current.draftId,
                                bubble = current.error ?: current.items.lastOrNull { it.isReply }?.text?.take(600)
                                    ?.takeIf(String::isNotBlank) ?: text(R.string.pet_runtime_done),
                                updatedAt = System.currentTimeMillis(),
                            ))
                        }
                    }
                    previous = current
                    publish()
                }
            }
        }
    }

    fun setForeground(value: Boolean) = synchronized(lock) {
        foreground = value
        publish()
    }

    fun startEta(runId: String, conversationId: String) = synchronized(lock) {
        runs[runId] = Run(conversationId)
        clearNotice("eta", conversationId)
        publish()
    }

    fun etaEvent(runId: String, event: AgentEvent) = synchronized(lock) {
        val run = runs[runId] ?: return@synchronized
        when (event) {
            is AgentEvent.ToolStarted -> {
                run.tools += event.toolCallId
                if (event.name in setOf("ask_user", "ask_user_question", "request_user_input")) run.waiting = true
            }
            is AgentEvent.ToolFinished -> { run.tools -= event.toolCallId; run.waiting = false }
            is AgentEvent.HostedToolStarted -> run.tools += event.toolCallId
            is AgentEvent.HostedToolFinished -> run.tools -= event.toolCallId
            is AgentEvent.SubagentProgress -> {
                val status = runCatching { JSONObject(event.snapshotJson).optString("status") }.getOrDefault("")
                if (status in setOf("completed", "failed", "cancelled", "interrupted", "stopped")) run.children -= event.subagentId
                else run.children += event.subagentId
            }
            is AgentEvent.ContextCompaction -> run.compacting = event.phase == AgentEvent.ContextCompaction.PHASE_STARTED
            is AgentEvent.AssistantBlockStart -> run.speaking = event.kind == AgentEvent.AssistantBlockKind.TEXT
            is AgentEvent.RoundStarted -> { run.speaking = false; run.waiting = false }
            else -> Unit
        }
        publish()
    }

    fun finishEta(runId: String, result: AgentRuntimeWire.RunResult, stopped: Boolean = false) = synchronized(lock) {
        val run = runs.remove(runId) ?: return@synchronized
        if (!stopped && runs.values.none { it.conversationId == run.conversationId }) {
            showNotice(PetRuntimeSnapshot(
                mood = if (result.ok) PetMood.Done else PetMood.Failed,
                bubble = (if (result.ok) result.content else result.error)?.take(600)?.takeIf(String::isNotBlank)
                    ?: text(if (result.ok) R.string.pet_runtime_done else R.string.pet_runtime_failed),
                conversationId = run.conversationId, updatedAt = System.currentTimeMillis(),
            ))
        }
        publish()
    }

    fun dismissBubble() = synchronized(lock) {
        notice = null
        noticeVersion++
        publish()
    }

    private fun clearNotice(engine: String, conversation: String) {
        if (notice?.engine == engine && notice?.conversationId == conversation) {
            notice = null
            noticeVersion++
        }
    }

    private fun showNotice(value: PetRuntimeSnapshot) {
        notice = value
        val version = ++noticeVersion
        scope.launch {
            delay(30_000)
            synchronized(lock) {
                if (noticeVersion == version) { notice = null; publish() }
            }
        }
    }

    private fun publish() {
        val code = codex?.takeIf { it.running }
        val eta = runs.values.maxWithOrNull(compareBy<Run> { if (it.waiting) 2 else if (it.compacting) 1 else 0 }.thenBy { it.startedAt })
        val children = runs.values.sumOf { it.children.size }
        val count = runs.size + if (code != null) 1 else 0
        val current = when {
            code?.approval != null -> PetRuntimeSnapshot(PetMood.Notification, true, text(R.string.pet_runtime_approval), "codex", code.thread?.id ?: code.draftId)
            eta?.waiting == true -> PetRuntimeSnapshot(PetMood.Notification, true, text(R.string.pet_runtime_question), conversationId = eta.conversationId)
            notice != null -> notice!!.copy(running = count > 0)
            eta != null -> PetRuntimeSnapshot(
                mood = when { eta.compacting -> PetMood.Sweeping; children > 0 -> PetMood.Juggling
                    eta.tools.isNotEmpty() || eta.speaking -> PetMood.Tool; else -> PetMood.Thinking },
                running = true, conversationId = eta.conversationId, updatedAt = eta.startedAt,
            )
            code != null -> PetRuntimeSnapshot(
                mood = if (code.items.isEmpty()) PetMood.Thinking else PetMood.Tool,
                running = true, engine = "codex", conversationId = code.thread?.id ?: code.draftId,
            )
            else -> PetRuntimeSnapshot(conversationId = mutableState.value.conversationId, engine = mutableState.value.engine)
        }
        mutableState.value = current.copy(
            automationBusy = automation, appForeground = foreground,
            runningCount = count, subagentCount = children,
        )
    }

    private fun text(id: Int): String? = app?.getString(id)
}
