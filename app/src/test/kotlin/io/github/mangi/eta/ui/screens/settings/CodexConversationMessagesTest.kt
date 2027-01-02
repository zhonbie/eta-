package io.github.mangi.eta.ui.screens.settings

import io.github.mangi.eta.agent.terminal.*
import io.github.mangi.eta.ui.model.*
import org.junit.Assert.*
import org.junit.Test

class CodexConversationMessagesTest {
    @Test fun repeatedRepliesInDifferentTurnsAreBothKept() {
        val rows = listOf(CodexItem("t1:u", "你", "test", true), CodexItem("t1:a", "Codex", "done", true),
            CodexItem("t2:u", "你", "test", true), CodexItem("t2:a", "Codex", "done", true))
            .toConversationMessages(running = false)
        assertEquals(listOf("t1:a", "t2:a"), rows.filterIsInstance<AgentMessageUi>().map { it.id })
    }

    @Test fun sharedRowsKeepReasoningToolFailureFilePayloadImagesAndUsage() {
        val usage = CodexTokenUsage(20, 8, 4, 2, 0)
        val rows = listOf(
            CodexItem("u", "你", "look", true, images = listOf("data:image/png;base64,a")),
            CodexItem("r", "思考", "checking", isThinking = true, state = CodexItemState.Running),
            CodexItem("c", "终端命令", "denied", toolName = "terminal_exec", state = CodexItemState.Failed, command = "pwd"),
            CodexItem("f", "文件", "", filePayload = "payload"),
            CodexItem("a", "Codex", "done", true, reply = CodexReplyStats("recorded-model", usage)),
        ).toConversationMessages(running = true)
        assertEquals(1, (rows[0] as UserMessageUi).images.size)
        assertTrue((rows[1] as ThinkingMessageUi).isStreaming)
        assertEquals(ToolActivityStatusUi.Failed, (rows[2] as ToolActivityMessageUi).status)
        assertEquals("pwd", (rows[2] as ToolActivityMessageUi).command)
        assertEquals("present_file", (rows[3] as ToolActivityMessageUi).toolName)
        assertEquals("payload", (rows[3] as ToolActivityMessageUi).command)
        assertEquals(8, (rows[4] as AgentMessageUi).usage?.outputTokens)
    }

    @Test fun stoppedToolIsNotLeftRunning() {
        val item = CodexItem("c", "终端命令", "pwd", state = CodexItemState.Running)
        val row = listOf(item).toConversationMessages(running = false).single() as ToolActivityMessageUi
        assertEquals(ToolActivityStatusUi.Unknown, row.status)
    }
}
