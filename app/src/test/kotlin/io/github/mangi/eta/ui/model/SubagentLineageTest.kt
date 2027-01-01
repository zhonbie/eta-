package io.github.mangi.eta.ui.model

import io.github.mangi.eta.agent.subagent.SubagentActivitySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentLineageTest {
    private fun node(scope: String, name: String, vararg children: SubagentActivitySnapshot) =
        SubagentActivitySnapshot(
            sessionScopeKey = scope,
            subagentId = name,
            children = children.toList(),
        )

    @Test
    fun childrenWithSameNameInDifferentBranchesRetainTheirOwnIdentity() {
        val a = node("chat", "a", node("chat/a", "agent-1", node("chat/a/nested", "x")))
        val b = node("chat", "b", node("chat/b", "agent-1"))
        val rows = subagentLineage(listOf(a, b))
        assertEquals(listOf(0, 1, 2, 0, 1), rows.map { it.indent })
        assertEquals(5, rows.distinctBy { it.id }.size)
        assertTrue(rows.all { it.snapshot.isActive })
    }

    @Test
    fun resumingUpdatesOneNodeAndPreservesOlderChildrenInCreationOrder() {
        val a = node("chat", "a", node("chat/a", "one")).copy(status = SubagentActivitySnapshot.STATUS_COMPLETED)
        val resumed = node("chat", "a", node("chat/a", "two")).copy(resumed = true, maxSteps = 16, rounds = 3)
        val rows = subagentLineage(listOf(a, node("chat", "b"), resumed))
        assertEquals(listOf("a", "one", "two", "b"), rows.map { it.snapshot.subagentId })
        assertEquals(resumed, rows.first().snapshot)
        assertFalse(rows[1].snapshot.isActive)
        assertTrue(rows[2].snapshot.isActive)
    }

    @Test
    fun interruptedHistoryNeverExposesLiveControlsForDescendants() {
        val root = node("chat", "a", node("branch", "child"))
        val interrupted = root.withMessageStatus(ToolActivityStatusUi.Unknown)
        val rows = subagentLineage(listOf(interrupted, node("chat", "")))
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.snapshot.status == SubagentActivitySnapshot.STATUS_CANCELLED })
        assertEquals(root, root.withMessageStatus(ToolActivityStatusUi.Running))
        assertEquals(SubagentActivitySnapshot.STATUS_FAILED, root.withMessageStatus(ToolActivityStatusUi.Failed).status)
    }
}
