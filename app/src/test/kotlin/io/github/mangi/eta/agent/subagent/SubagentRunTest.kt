package io.github.mangi.eta.agent.subagent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentRunTest {
    @Test
    fun wireStatusProjectsToSealedAndKeepsUnknown() {
        assertEquals(SubagentRunStatus.Queued, SubagentRunStatus.fromWire("queued"))
        assertEquals(SubagentRunStatus.Running, SubagentRunStatus.fromWire("running"))
        assertEquals(SubagentRunStatus.Completed, SubagentRunStatus.fromWire("completed"))
        assertEquals(SubagentRunStatus.Failed, SubagentRunStatus.fromWire("failed"))
        assertEquals(SubagentRunStatus.Cancelled, SubagentRunStatus.fromWire("cancelled"))
        assertEquals(SubagentRunStatus.Unknown("paused"), SubagentRunStatus.fromWire("paused"))
        assertTrue(SubagentRunStatus.Queued.isActive)
        assertTrue(SubagentRunStatus.Running.isActive)
        assertFalse(SubagentRunStatus.Completed.isActive)
        assertFalse(SubagentRunStatus.Unknown("paused").isActive)
    }

    @Test
    fun runExposesSealedStepsModeAndStopReason() {
        val run = SubagentRun(
            SubagentActivitySnapshot(
                subagentType = "fork·ro",
                status = SubagentActivitySnapshot.STATUS_COMPLETED,
                stopReason = SubagentActivitySnapshot.STOP_MAX_STEPS,
                steps = listOf(
                    SubagentStepSnapshot(
                        id = "s1",
                        kind = SubagentStepSnapshot.KIND_THINKING,
                        status = SubagentStepSnapshot.STATUS_SUCCESS,
                    ),
                    SubagentStepSnapshot(id = "s2", kind = "custom", status = "weird"),
                ),
            ),
        )
        assertEquals(SubagentMode.ForkReadonly, run.mode)
        assertEquals(SubagentStopReason.MaxSteps, run.stopReason)
        assertEquals(SubagentStepKind.Thinking, run.steps[0].kind)
        assertEquals(SubagentStepStatus.Success, run.steps[0].status)
        assertEquals(SubagentStepKind.Unknown("custom"), run.steps[1].kind)
        assertEquals(SubagentStepStatus.Unknown("weird"), run.steps[1].status)
    }
}
