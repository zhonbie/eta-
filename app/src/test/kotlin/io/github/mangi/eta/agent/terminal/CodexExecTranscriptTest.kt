package io.github.mangi.eta.agent.terminal

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CodexExecTranscriptTest {
    @Test fun remoteStepsAndLastReplySurviveLargeOutput() {
        val items = mutableListOf<CodexItem>()
        val transcript = CodexExecTranscript(onItem = items::add)
        transcript.accept("not json")
        transcript.accept("""{"type":"thread.started","thread_id":"session"}""")
        transcript.accept("""{"type":"item.started","item":{"id":"cmd","type":"command_execution","command":"git status","status":"in_progress"}}""")
        transcript.accept(JSONObject().put("type", "item.completed").put("item", JSONObject()
            .put("id", "cmd").put("type", "command_execution").put("command", "git status")
            .put("exit_code", 1).put("aggregated_output", "x".repeat(300_000))).toString())
        transcript.accept("""{"type":"item.completed","item":{"id":"think","type":"reasoning","text":"checking"}}""")
        transcript.accept("""{"type":"item.completed","item":{"id":"a","type":"agent_message","text":"progress"}}""")
        transcript.accept("""{"type":"item.completed","item":{"id":"b","type":"agent_message","text":"done"}}""")
        transcript.accept("""{"type":"turn.completed","usage":{"input_tokens":20,"cached_input_tokens":4,"output_tokens":8}}""")
        assertEquals("session", transcript.sessionId)
        assertEquals("done", transcript.reply)
        assertEquals(CodexTokenUsage(20, 8, 4, 0, 0), transcript.usage)
        assertEquals(CodexItemState.Running, items[0].state)
        assertEquals(CodexItemState.Failed, items[1].state)
        assertEquals("terminal_exec", items[1].toolName)
        assertEquals("git status", items[1].command)
        assertTrue(items[2].isThinking)
        assertEquals(listOf("progress", "done"), items.filter { it.isReply }.map { it.text })
    }

    @Test fun failureAfterAnIntermediateReplyIsNotSuccess() {
        val transcript = CodexExecTranscript()
        transcript.accept("""{"type":"item.completed","item":{"id":"a","type":"agent_message","text":"trying"}}""")
        transcript.accept("""{"type":"turn.failed","error":{"message":"denied"}}""")
        assertEquals("denied", transcript.failure)
        assertEquals("trying", transcript.reply)
    }

    @Test fun reasoningAndToolStatesUseTheAppServerSchema() {
        val reasoning = CodexItem.parse(JSONObject("""{"id":"r","type":"reasoning","summary":["first",{"text":"second"}]}"""), "t")!!
        assertTrue(reasoning.isThinking)
        assertEquals("first\n\nsecond", reasoning.text)
        val deltas = emptyList<CodexItem>().withCodexDelta("t:r", "first", thinking = true)
            .withCodexDelta("t:r", " second", thinking = true)
        assertEquals("first second", deltas.single().text)
        assertTrue(deltas.single().isThinking)
        assertEquals(CodexItemState.Running, deltas.single().state)
        val failed = CodexItem.parse(JSONObject("""{"id":"c","type":"commandExecution","exitCode":2}"""), "t", running = true)!!
        assertEquals(CodexItemState.Failed, failed.state)
    }
}
