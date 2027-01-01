package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderSseReaderTest {
    @Test
    fun framingHandlesCommentsMultilineDataAndFinalFrameWithoutBlankLine() {
        val source = ": keepalive\r\n\r\nevent: delta\r\ndata: 第一行\r\ndata: 第二行\r\n\r\n" +
            "event: done\ndata: 终态"
        val events = mutableListOf<Pair<String, String>>()
        readProviderSse(source.byteInputStream(), AgentRunController()) { name, data ->
            events += name to data
            true
        }
        assertEquals(listOf("delta" to "第一行\n第二行", "done" to "终态"), events)
    }

    @Test
    fun terminalEventClosesStreamWithoutReadingAgain() {
        val stream = TrackedStream("data: completed\n\n", rejectEofRead = true)
        readProviderSse(stream, AgentRunController()) { _, data ->
            assertEquals("completed", data)
            false
        }
        assertTrue(stream.closed)
    }

    @Test
    fun cancellationStopsBufferedEventsAndClosesStream() {
        val stream = TrackedStream("data: first\n\ndata: second\n\n")
        val controller = AgentRunController()
        val received = mutableListOf<String>()
        val failure = runCatching {
            readProviderSse(stream, controller) { _, data ->
                received += data
                controller.cancel()
                true
            }
        }.exceptionOrNull()
        assertTrue(failure is AgentRunCancelledException)
        assertEquals(listOf("first"), received)
        assertTrue(stream.closed)
    }

    @Test
    fun consumerFailurePropagatesAndClosesStream() {
        val stream = TrackedStream("data: invalid\n\n")
        val expected = IllegalArgumentException("Invalid fixture")
        val failure = runCatching {
            readProviderSse(stream, AgentRunController()) { _, _ -> throw expected }
        }.exceptionOrNull()
        assertSame(expected, failure)
        assertTrue(stream.closed)
    }

    @Test
    fun idleWatchdogCancelsSilentStream() {
        // 首行后长时间无数据：看门狗关闭流并报空闲超时，而不是等 readTimeout。
        val stream = BlockingAfterFirstLineStream("data: first\n\n")
        val received = mutableListOf<String>()
        val failure = runCatching {
            readProviderSse(stream, AgentRunController(), idleTimeoutMs = 200L) { _, data ->
                received += data
                true
            }
        }.exceptionOrNull()
        assertEquals(listOf("first"), received)
        assertTrue(failure is AgentModelFailure)
        assertEquals("MODEL_IDLE_TIMEOUT", (failure as AgentModelFailure).code)
        assertTrue(stream.closed)
    }

    /** 读完给定内容后阻塞，直到 close() 打断（模拟挂死的中转流）。 */
    private class BlockingAfterFirstLineStream(content: String) : java.io.InputStream() {
        private val bytes = content.toByteArray(Charsets.UTF_8)
        private var pos = 0
        @Volatile var closed = false
            private set
        private val latch = java.util.concurrent.CountDownLatch(1)

        override fun read(): Int {
            val buffer = ByteArray(1)
            val count = read(buffer, 0, 1)
            return if (count < 0) -1 else buffer[0].toInt() and 0xFF
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos < bytes.size) {
                val count = minOf(length, bytes.size - pos)
                System.arraycopy(bytes, pos, buffer, offset, count)
                pos += count
                return count
            }
            latch.await()
            return -1
        }

        override fun close() {
            closed = true
            latch.countDown()
        }
    }

    private class TrackedStream(
        content: String,
        private val rejectEofRead: Boolean = false,
    ) : ByteArrayInputStream(content.toByteArray(Charsets.UTF_8)) {
        var closed = false
            private set

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            check(!rejectEofRead || available() > 0) { "Reader waited beyond terminal event" }
            return super.read(buffer, offset, length)
        }

        override fun close() {
            closed = true
            super.close()
        }
    }
}
