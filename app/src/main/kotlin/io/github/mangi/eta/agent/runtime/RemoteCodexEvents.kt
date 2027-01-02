package io.github.mangi.eta.agent.runtime

import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import io.github.mangi.eta.agent.terminal.CodexItem
import io.github.mangi.eta.agent.terminal.CodexItemState

/** SSH Codex 的步骤进入标准运行事件，和本机 Eta 使用同一聊天投影。 */
internal class RemoteCodexEvents(
    private val publish: (AgentEvent) -> Unit,
    private val redact: (String) -> String,
) {
    private val tools = mutableSetOf<String>()
    private val completed = mutableSetOf<String>()
    private var nextBlock = 0

    fun accept(item: CodexItem) {
        if (item.id in completed) return
        if (item.isReply || item.isThinking) {
            if (item.state == CodexItemState.Running || item.text.isBlank()) return
            val kind = if (item.isThinking) AgentEvent.AssistantBlockKind.THINKING else AgentEvent.AssistantBlockKind.TEXT
            val index = nextBlock++
            publish(AgentEvent.AssistantBlockStart(1, kind, index))
            publish(AgentEvent.AssistantBlockDelta(1, kind, index, item.text.length, item.text))
            publish(AgentEvent.AssistantBlockEnd(1, kind, index, contentChars = item.text.length))
        } else {
            val name = item.toolName ?: item.title
            val command = item.command?.let(redact)
            if (tools.add(item.id)) publish(AgentEvent.ToolStarted(1, item.id, name, redact(item.title), command))
            if (item.state == CodexItemState.Running) return
            publish(AgentEvent.ToolFinished(1, item.id, name, redact(item.text), 0, 0,
                success = item.state != CodexItemState.Failed, command = command))
        }
        completed += item.id
    }
}
