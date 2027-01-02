package io.github.mangi.eta.agent.ssh

import org.junit.Assert.assertEquals
import org.junit.Test

class SshExecLinesTest {
    @Test fun splitUtf8AndUnterminatedLastLineArePreserved() {
        val received = mutableListOf<String>()
        val lines = SshExecLines(received::add)
        "动作\r\nreply".toByteArray().forEach { lines.append(byteArrayOf(it), 1) }
        lines.finish()
        assertEquals(listOf("动作", "reply"), received)
    }

    @Test fun oversizeLineDoesNotDiscardFollowingFinalReply() {
        val received = mutableListOf<String>()
        val lines = SshExecLines(received::add, limit = 16)
        val bytes = ("x".repeat(300_000) + "\ndone\nusage").toByteArray()
        lines.append(bytes, bytes.size)
        lines.finish()
        assertEquals(listOf("done", "usage"), received)
    }
}
