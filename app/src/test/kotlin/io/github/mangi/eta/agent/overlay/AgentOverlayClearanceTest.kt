package io.github.mangi.eta.agent.overlay

import android.graphics.Rect
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
class AgentOverlayClearanceTest {
    @Test
    fun overlappingHostsYieldTogetherAndDetachedHostsArePreserved() {
        val first = FakeHost()
        val second = FakeHost()
        val unrelated = FakeHost(Rect(300, 300, 400, 400))
        AgentOverlayClearance.attach(first)
        AgentOverlayClearance.attach(first)
        AgentOverlayClearance.attach(second)
        AgentOverlayClearance.attach(unrelated)
        try {
            runGesture { assertEquals(1, first.yields); assertEquals(1, second.yields) }
            assertEquals(1, first.restores)
            assertEquals(1, second.restores)
            assertEquals(0, unrelated.yields)
            AgentOverlayClearance.detach(first)
            runGesture { assertEquals(2, second.yields) }
            assertEquals(1, first.yields)
            assertEquals(2, second.restores)
        } finally {
            listOf(first, second, unrelated).forEach(AgentOverlayClearance::detach)
        }
    }

    @Test
    fun failingHostAndThrowingGestureStillRestoreOtherHosts() {
        val broken = FakeHost().apply { failBounds = true }
        val good = FakeHost()
        AgentOverlayClearance.attach(broken)
        AgentOverlayClearance.attach(good)
        try {
            val error = runGesture(expectFailure = true) { throw IllegalStateException("gesture failed") }
            assertTrue(error is IllegalStateException)
            assertEquals(1, good.yields)
            assertEquals(1, good.restores)
            assertFalse(good.hidden)
        } finally {
            AgentOverlayClearance.detach(broken)
            AgentOverlayClearance.detach(good)
        }
    }

    private fun runGesture(expectFailure: Boolean = false, gesture: () -> Unit): Throwable? {
        val done = AtomicBoolean(false)
        val failure = AtomicReference<Throwable?>()
        val thread = Thread {
            try { AgentOverlayClearance.around(Rect(1, 1, 20, 20), gesture) }
            catch (error: Throwable) { failure.set(error) }
            finally { done.set(true) }
        }
        thread.start()
        val deadline = System.nanoTime() + 3_000_000_000L
        while (!done.get() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        thread.join(500)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("gesture completed", thread.isAlive)
        if (!expectFailure) failure.get()?.let { throw AssertionError(it) }
        return failure.get()
    }

    private class FakeHost(private val bounds: Rect = Rect(0, 0, 100, 100)) : AgentOverlayClearance.Host {
        @Volatile var yields = 0
        var restores = 0
        var hidden = false
        var failBounds = false
        override fun capsuleTouchBounds(): Rect {
            check(!failBounds) { "detached window" }
            return bounds
        }
        override fun yieldCapsule() { yields++; hidden = true }
        override fun scheduleCapsuleRestore(delayMs: Long) { restores++; hidden = false }
        override fun cancelRestore() = Unit
    }
}
