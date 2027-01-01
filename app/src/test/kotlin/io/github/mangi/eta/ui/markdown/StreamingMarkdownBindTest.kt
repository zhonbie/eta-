package io.github.mangi.eta.ui.markdown

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingMarkdownBindTest {
    private val frameClock = object : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(0L)
    }

    @Test
    fun bindDrivesParseAndRevealComplete() = runBlocking {
        withContext(frameClock) {
            val state = StreamingMarkdownState()
            val job = async { state.runBinding() }
            try {
                state.bind(
                    content = "你好，**白泽**",
                    isStreaming = true,
                    style = MarkdownInlineStyle.Default,
                    revealEnabled = false,
                )
                assertFalse(state.revealComplete)
                state.bind(
                    content = "你好，**白泽**",
                    isStreaming = false,
                    style = MarkdownInlineStyle.Default,
                    revealEnabled = false,
                )
                withTimeout(5_000) {
                    while (!state.revealComplete) delay(10)
                }
                assertTrue(state.snapshot?.isComplete == true)
            } finally {
                job.cancelAndJoin()
            }
        }
    }
}
