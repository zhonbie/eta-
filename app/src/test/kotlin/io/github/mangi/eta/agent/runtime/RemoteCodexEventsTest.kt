package io.github.mangi.eta.agent.runtime

import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import io.github.mangi.eta.agent.terminal.CodexItem
import io.github.mangi.eta.agent.terminal.CodexItemState
import org.junit.Assert.*
import org.junit.Test

class RemoteCodexEventsTest {
    @Test fun stepsUseStableToolsDistinctTextBlocksAndRedactedCommands() {
        val events = mutableListOf<AgentEvent>()
        val projector = RemoteCodexEvents(events::add) { it.replace("secret", "hidden") }
        val command = CodexItem("c", "终端命令", "secret output", toolName = "terminal_exec",
            command = "echo secret", state = CodexItemState.Running)
        projector.accept(command)
        projector.accept(command)
        projector.accept(command.copy(state = CodexItemState.Failed))
        projector.accept(command.copy(state = CodexItemState.Failed))
        projector.accept(CodexItem("r", "思考", "checking", isThinking = true, state = CodexItemState.Completed))
        projector.accept(CodexItem("a", "Codex", "done", true, state = CodexItemState.Completed))
        projector.accept(CodexItem("b", "Codex", "done", true, state = CodexItemState.Completed))
        assertEquals(1, events.filterIsInstance<AgentEvent.ToolStarted>().size)
        val finished = events.filterIsInstance<AgentEvent.ToolFinished>().single()
        assertEquals(false, finished.success)
        assertEquals("echo hidden", finished.command)
        assertEquals("hidden output", finished.resultSummary)
        val blocks = events.filterIsInstance<AgentEvent.AssistantBlockStart>()
        assertEquals(3, blocks.size)
        assertEquals(3, blocks.map { it.index }.distinct().size)
        assertEquals(AgentEvent.AssistantBlockKind.THINKING, blocks.first().kind)
        assertEquals(listOf("checking", "done", "done"), events.filterIsInstance<AgentEvent.AssistantBlockDelta>().map { it.delta })
    }
}
