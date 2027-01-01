package io.github.mangi.eta.agent.subagent

import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * One parent run owns its direct background agents. Session history stays in
 * SubagentSessionStore; this mailbox only retains activations and unread replies.
 * A name becomes idle only after the executor has returned and released its session.
 */
internal class SubagentMailbox(private val parent: AgentRunController) : AutoCloseable {
    private class Activation(val controller: AgentRunController = AgentRunController()) {
        var messages = 0
        lateinit var work: Runnable
    }

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val agents = linkedMapOf<String, Activation?>()
    private val replies = mutableListOf<JSONObject>()
    private val workers = ThreadPoolExecutor(8, 8, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(MAX_PENDING)) { runnable ->
        Thread(runnable, "eta-subagent").apply { isDaemon = true }
    }
    private var closed = false
    // register() can call us inline if cancellation won the race with construction.
    private val binding = parent.register(::shutdown)

    /** The task checks cancellation on entry so even a queued interruption can emit terminal UI state. */
    fun start(name: String, task: (AgentRunController) -> String): String =
        start(name, resume = false, task = task)

    fun start(
        name: String,
        resume: Boolean,
        onAdmitted: (AgentRunController) -> Unit = {},
        task: (AgentRunController) -> String,
    ): String = lock.withLock {
        if (closed || parent.isCancelled) return error("AGENT_CLOSED")
        if (!SubagentSessionStore.isValidSubagentName(name)) return error("INVALID_SUBAGENT_NAME")
        if (agents[name] != null) return error("SUBAGENT_ALREADY_RUNNING")
        if (!resume && name in agents) return error("DUPLICATE_SUBAGENT_NAME")
        if (name !in agents && agents.size >= MAX_AGENTS) return error("AGENT_LIMIT")
        // Include unread replies in admission. A caller cannot pile up work or
        // evict an earlier result by repeatedly resuming a fast agent.
        if (running() + replies.size >= MAX_PENDING) return error("AGENT_CAPACITY")
        val activation = Activation()
        onAdmitted(activation.controller)
        agents[name] = activation
        activation.work = Runnable {
            val child = activation.controller
            var result = JSONObject().put("ok", false).put("code", "SUBAGENT_FAILED")
            try {
                result = boundedResult(task(child))
            } catch (_: AgentRunCancelledException) {
                result = cancelled()
            } catch (_: Exception) {
                if (child.isCancelled) result = cancelled()
            } finally {
                lock.withLock { settle(name, result) }
            }
        }
        workers.execute(activation.work)
        JSONObject().put("ok", true).put("kind", "activation").put("name", name).toString()
    }

    private fun settle(name: String, result: JSONObject) {
        if (closed) return
        agents[name] = null
        replies += JSONObject().put("name", name).put("result", result)
        changed.signalAll()
    }

    fun control(tool: String, args: JSONObject): String {
        val name = args.optString("agent").ifBlank { args.optString("name") }.trim()
        val (interrupt, queuedWork) = lock.withLock {
            if (closed || parent.isCancelled) return error("AGENT_CLOSED")
            when (tool) {
                "list_agents" -> {
                    val rows = JSONArray()
                    agents.forEach { (id, active) ->
                        rows.put(JSONObject().put("name", id).put("status", if (active == null) "inactive" else "running"))
                    }
                    return JSONObject().put("ok", true).put("agents", rows)
                        .put("running", running()).put("unread", replies.size).put("limit", MAX_PENDING).toString()
                }
                "wait_agent" -> {
                    val timeout = args.optLong("timeout_ms", if (args.has("timeout_ms")) -1L else 30_000L)
                    if (timeout !in 1L..3_600_000L) return error("WAIT_INVALID_TIMEOUT")
                    return awaitReplies(timeout)
                }
                "send_message" -> {
                    val message = (args.opt("message") as? String)?.trim().orEmpty()
                    if (message.isEmpty() || message.length > 8_000) return error("INVALID_ARGUMENTS")
                    if (name !in agents) return error("SUBAGENT_NOT_FOUND")
                    val active = agents[name] ?: return error("AGENT_IDLE")
                    if (active.messages >= 32) return error("MESSAGE_LIMIT")
                    if (!active.controller.steer(message)) return error("AGENT_STOPPING")
                    active.messages++
                    return JSONObject().put("ok", true).put("agent", name).put("accepted", true).toString()
                }
                "interrupt_agent" -> {
                    if (name !in agents) return error("SUBAGENT_NOT_FOUND")
                    val active = agents[name] ?: return error("AGENT_IDLE")
                    // Don't wait behind unrelated long-running work to acknowledge a queued cancellation.
                    active.controller to active.work.takeIf { workers.remove(it) }
                }
                else -> return error("UNKNOWN_TOOL")
            }
        }
        // Resource cancellation can run arbitrary callbacks. Never hold the mailbox lock here.
        interrupt.cancel()
        queuedWork?.run()
        return JSONObject().put("ok", true).put("agent", name).put("accepted", true).toString()
    }

    /** Atomically deliver each reply once, either to wait_agent or to the parent's next turn. */
    fun drain(waitForAll: Boolean): String? = lock.withLock {
        while (waitForAll && !closed && running() > 0 && !parent.hasPendingSteering) {
            awaitChange(TimeUnit.MILLISECONDS.toNanos(200))
        }
        if (replies.isEmpty()) null else takeReplies(timedOut = false)
    }

    private fun awaitReplies(timeout: Long): String {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout)
        while (!closed && replies.isEmpty() && running() > 0 && !parent.hasPendingSteering) {
            val left = deadline - System.nanoTime()
            if (left <= 0L) return takeReplies(timedOut = true)
            // User steering uses a separate controller queue; notice it before a long timeout.
            awaitChange(minOf(left, TimeUnit.MILLISECONDS.toNanos(200)))
        }
        return if (closed) error("AGENT_CLOSED") else takeReplies(timedOut = false)
    }

    private fun awaitChange(nanos: Long) {
        try {
            changed.awaitNanos(nanos)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw AgentRunCancelledException()
        }
    }

    private fun running() = agents.values.count { it != null }

    private fun takeReplies(timedOut: Boolean): String {
        val data = JSONObject().put("ok", true).put("timedOut", timedOut)
            .put("running", running()).put("results", JSONArray(replies)).toString()
        replies.clear()
        return data
    }

    private fun boundedResult(raw: String): JSONObject {
        val result = JSONObject(raw)
        if (raw.length <= MAX_REPLY_CHARS && result.toString().length <= MAX_REPLY_CHARS) return result
        // Keep the same shape as the normal executor response, including the
        // user's explicit stop indication. Full output remains in the session.
        val compact = JSONObject().put("ok", result.optBoolean("ok")).put("truncated", true)
        for (key in listOf("code", "subagent_id", "status", "stop_reason", "summary", "message", "partial_output", "notice")) {
            val text = (result.opt(key) as? String) ?: continue
            val maxLength = if (key == "summary" || key == "partial_output") 4_000 else 240
            var value = text.truncateWithEllipsis(maxLength)
            // Escapes can expand one input character to six JSON characters.
            while (compact.put(key, value).toString().length > MAX_REPLY_CHARS) {
                if (value.length <= 1) {
                    compact.remove(key)
                    break
                }
                value = value.truncateWithEllipsis(value.length / 2)
            }
        }
        return compact
    }

    private fun cancelled() = JSONObject().put("ok", false).put("code", "SUBAGENT_CANCELLED")

    private fun error(code: String) = JSONObject().put("ok", false).put("code", code).toString()

    private fun shutdown() {
        val children = lock.withLock {
            if (closed) return
            closed = true
            val active = agents.values.filterNotNull()
            agents.clear()
            replies.clear()
            changed.signalAll()
            active
        }
        children.forEach { it.controller.cancel() }
        workers.shutdownNow()
    }

    override fun close() {
        binding.close()
        shutdown()
    }

    private companion object {
        const val MAX_AGENTS = 64
        const val MAX_PENDING = 16
        const val MAX_REPLY_CHARS = 6_000
    }
}
