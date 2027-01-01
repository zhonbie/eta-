package io.github.mangi.eta.agent.subagent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentSnapshotBudgetTest {
    @Test
    fun minimumWireBudgetPreservesLargeUsageAndEscapedMetadata() {
        val usage = SubagentUsageSnapshot(
            inputTokens = Int.MAX_VALUE, cachedTokens = Int.MAX_VALUE, cacheWriteTokens = Int.MAX_VALUE,
            outputTokens = Int.MAX_VALUE, reasoningTokens = Int.MAX_VALUE, llmMs = Long.MAX_VALUE,
        )
        val original = SubagentActivitySnapshot(
            subagentId = "\u0001".repeat(200), subagentType = "\u0002".repeat(80),
            description = "🚀\"\\".repeat(2_000), modelId = "long-model".repeat(100),
            status = SubagentActivitySnapshot.STATUS_COMPLETED, stopReason = "\u0003".repeat(80),
            output = "very long output".repeat(2_000), usage = usage, totalToolSteps = Int.MAX_VALUE,
            omittedSteps = Int.MAX_VALUE,
        )
        for (budget in listOf(512, 768, 1_024, 12_000)) {
            val encoded = original.encodeForWire(budget)
            assertTrue("length ${encoded.length} exceeds $budget", encoded.length <= budget)
            val decoded = SubagentActivitySnapshot.decode(encoded)
            assertNotNull(decoded)
            assertEquals(usage, decoded!!.usage)
            assertEquals(Int.MAX_VALUE, decoded.toolStepCount)
            assertEquals(SubagentActivitySnapshot.STATUS_COMPLETED, decoded.status)
        }
    }

    @Test
    fun descendantsAreBoundedWithoutLosingRootCancellationIdentity() {
        val children = (1..40).map { ordinal ->
            SubagentActivitySnapshot(
                subagentId = "worker-$ordinal", description = "Task $ordinal", depth = 2,
                sessionScopeKey = "conversation/child/lead", parentRunId = "run", parentToolCallId = "call-$ordinal",
                currentAction = "fetching ".repeat(100), output = "large output".repeat(2_000),
            )
        }
        val parent = SubagentActivitySnapshot(
            subagentId = "lead", parentRunId = "parent-run", parentToolCallId = "parent-call",
            sessionScopeKey = "conversation", children = children,
        )
        val encoded = parent.encodeForWire()
        assertTrue(encoded.length <= SubagentActivitySnapshot.WIRE_BUDGET_CHARS)
        val decoded = SubagentActivitySnapshot.decode(encoded)!!
        assertEquals("parent-run", decoded.parentRunId)
        assertEquals("parent-call", decoded.parentToolCallId)
        assertEquals("conversation", decoded.sessionScopeKey)
        assertTrue(decoded.children.isNotEmpty())
        assertTrue(decoded.children.all { it.output.isEmpty() && it.steps.isEmpty() })
    }
}
