package io.github.mangi.eta.ui.components.chat

import io.github.mangi.eta.agent.subagent.SubagentActivitySnapshot
import io.github.mangi.eta.agent.subagent.SubagentRun
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import org.junit.Assert.assertEquals
import org.junit.Test

class SubagentCardUiTest {
    private fun message(status: ToolActivityStatusUi) = ToolActivityMessageUi(
        id = "m1",
        toolName = "subagent",
        status = status,
        argumentsSummary = "任务",
    )

    @Test
    fun queuedAndRunningPhasesFollowParentMessage() {
        val queued = SubagentRun(
            SubagentActivitySnapshot(
                description = "查资料",
                status = SubagentActivitySnapshot.STATUS_QUEUED,
            ),
        ).toCardUi(message(ToolActivityStatusUi.Running))
        assertEquals(SubagentCardUi.Phase.Queued, queued.phase)
        assertEquals(SubagentCardUi.Subtitle.Queued, queued.subtitle)

        val running = SubagentRun(
            SubagentActivitySnapshot(
                description = "查资料",
                status = SubagentActivitySnapshot.STATUS_RUNNING,
                rounds = 3,
            ),
        ).toCardUi(message(ToolActivityStatusUi.Running))
        assertEquals(SubagentCardUi.Phase.Running, running.phase)
        assertEquals(SubagentCardUi.Subtitle.ThinkingRound(3), running.subtitle)
    }

    @Test
    fun unknownParentWithUnfinishedSnapshotIsCancelled() {
        val card = SubagentRun(
            SubagentActivitySnapshot(
                description = "查资料",
                status = SubagentActivitySnapshot.STATUS_RUNNING,
                totalToolSteps = 2,
            ),
        ).toCardUi(message(ToolActivityStatusUi.Unknown))
        assertEquals(SubagentCardUi.Phase.Cancelled, card.phase)
        assertEquals(SubagentCardUi.Subtitle.StoppedWithTools(2), card.subtitle)
    }
}
