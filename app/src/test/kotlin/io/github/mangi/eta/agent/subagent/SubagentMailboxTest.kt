package io.github.mangi.eta.agent.subagent

import io.github.mangi.eta.agent.runtime.AgentRunController
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentMailboxTest {
    @Test(timeout = 5_000)
    fun activationSteeringDeliveryAndResume() {
        SubagentMailbox(AgentRunController()).use { box ->
            val release = CountDownLatch(1)
            val start = box.start("worker") { child ->
                release.await()
                JSONObject().put("ok", true).put("summary", child.pollSteeringMessage()).toString()
            }
            assertEquals("activation", JSONObject(start).getString("kind"))
            assertEquals("SUBAGENT_ALREADY_RUNNING", JSONObject(box.start("worker", true) { "{}" }).getString("code"))
            assertNull(box.drain(false))
            assertEquals(1, JSONObject(box.control("list_agents", JSONObject())).getInt("running"))
            val args = JSONObject().put("agent", "worker").put("message", "focus on settings")
            assertTrue(JSONObject(box.control("send_message", args)).getBoolean("accepted"))
            release.countDown()
            val report = JSONObject(box.control("wait_agent", JSONObject())).getJSONArray("results")
            assertEquals("focus on settings", report.getJSONObject(0).getJSONObject("result").getString("summary"))
            assertNull(box.drain(true))
            assertEquals("AGENT_IDLE", JSONObject(box.control("send_message", args)).getString("code"))
            assertEquals("DUPLICATE_SUBAGENT_NAME", JSONObject(box.start("worker") { "{}" }).getString("code"))
            assertTrue(JSONObject(box.start("worker", resume = true) { "{}" }).getBoolean("ok"))
            assertEquals(1, JSONObject(box.drain(true)!!).getJSONArray("results").length())
        }
    }

    @Test(timeout = 5_000)
    fun interruptOnlyStopsTargetAndWaitTimesOut() {
        val parent = AgentRunController()
        SubagentMailbox(parent).use { box ->
            val ready = CountDownLatch(1)
            val release = CountDownLatch(1)
            box.start("one") { child ->
                ready.countDown()
                child.awaitRetryDelay(30_000)
                "{}"
            }
            box.start("two") { release.await(); """{"ok":true}""" }
            assertTrue(ready.await(2, TimeUnit.SECONDS))
            val timeout = JSONObject(box.control("wait_agent", JSONObject().put("timeout_ms", 1)))
            assertTrue(timeout.getBoolean("timedOut"))
            val interrupt = JSONObject(box.control("interrupt_agent", JSONObject().put("agent", "one")))
            assertTrue(interrupt.getBoolean("accepted"))
            val response = JSONObject(box.control("wait_agent", JSONObject()))
            assertEquals(1, response.getInt("running"))
            val stopped = response.getJSONArray("results").getJSONObject(0)
            assertEquals("one", stopped.getString("name"))
            assertEquals("SUBAGENT_CANCELLED", stopped.getJSONObject("result").getString("code"))
            assertFalse(parent.isCancelled)
            release.countDown()
            assertEquals("two", JSONObject(box.drain(true)!!).getJSONArray("results").getJSONObject(0).getString("name"))
        }
    }

    @Test(timeout = 5_000)
    fun interruptQueuedTaskDoesNotWaitForAWorker() {
        SubagentMailbox(AgentRunController()).use { box ->
            val release = CountDownLatch(1)
            repeat(8) { i -> box.start("busy-$i") { release.await(); "{}" } }
            val acknowledged = CountDownLatch(1)
            box.start("queued") { child ->
                acknowledged.countDown()
                child.throwIfCancelled()
                error("interrupted task must stop before running")
            }
            box.control("interrupt_agent", JSONObject().put("agent", "queued"))
            assertTrue(acknowledged.await(1, TimeUnit.SECONDS))
            val reply = JSONObject(box.drain(false)!!).getJSONArray("results").getJSONObject(0)
            assertEquals("queued", reply.getString("name"))
            assertEquals("SUBAGENT_CANCELLED", reply.getJSONObject("result").getString("code"))
            release.countDown()
            assertEquals(8, JSONObject(box.drain(true)!!).getJSONArray("results").length())
        }
    }

    @Test(timeout = 5_000)
    fun waitingForAllDoesNotBlockUserSteering() {
        val parent = AgentRunController()
        SubagentMailbox(parent).use { box ->
            val release = CountDownLatch(1)
            box.start("worker") { release.await(); "{}" }
            parent.steer("change scope")
            assertNull(box.drain(true))
            assertFalse(JSONObject(box.control("wait_agent", JSONObject())).getBoolean("timedOut"))
            assertEquals("change scope", parent.pollSteeringMessage())
            release.countDown()
            assertEquals(1, JSONObject(box.drain(true)!!).getJSONArray("results").length())
        }
    }

    @Test(timeout = 5_000)
    fun parentCancellationUnblocksWaitAndClosesAllChildren() {
        val parent = AgentRunController()
        val waits = Executors.newSingleThreadExecutor()
        try {
            SubagentMailbox(parent).use { box ->
                val ready = CountDownLatch(2)
                val cancelled = CountDownLatch(2)
                repeat(2) { i ->
                    box.start("child-$i") { child ->
                        child.register { cancelled.countDown() }
                        ready.countDown()
                        child.awaitRetryDelay(30_000)
                        "{}"
                    }
                }
                assertTrue(ready.await(2, TimeUnit.SECONDS))
                val waiting = waits.submit<String?> { box.drain(true) }
                parent.cancel()
                assertTrue(cancelled.await(2, TimeUnit.SECONDS))
                assertNull(waiting.get(2, TimeUnit.SECONDS))
                assertEquals("AGENT_CLOSED", JSONObject(box.start("other") { "{}" }).getString("code"))
            }
            SubagentMailbox(parent).use { box ->
                assertEquals("AGENT_CLOSED", JSONObject(box.control("list_agents", JSONObject())).getString("code"))
            }
        } finally {
            waits.shutdownNow()
        }
    }

    @Test(timeout = 5_000)
    fun queueAndUnreadReportsShareOneLimitAndResultsAreBounded() {
        SubagentMailbox(AgentRunController()).use { box ->
            val release = CountDownLatch(1)
            val capacity = JSONObject(box.control("list_agents", JSONObject())).getInt("limit")
            repeat(capacity) { i ->
                box.start("child-$i") {
                    release.await()
                    JSONObject().put("ok", true).put("summary", (if (i % 2 == 0) "大" else "\u0001").repeat(10_000)).toString()
                }
            }
            assertEquals("AGENT_CAPACITY", JSONObject(box.start("extra") { "{}" }).getString("code"))
            release.countDown()
            val data = box.drain(true)!!
            assertTrue(data.length < 100_000)
            val reports = JSONObject(data).getJSONArray("results")
            assertEquals(capacity, reports.length())
            assertTrue(reports.getJSONObject(0).getJSONObject("result").getBoolean("truncated"))
            assertNull(box.drain(false))
            assertTrue(JSONObject(box.start("extra") { error("no raw exception text") }).getBoolean("ok"))
            val failed = JSONObject(box.drain(true)!!).getJSONArray("results").getJSONObject(0).getJSONObject("result")
            assertEquals("SUBAGENT_FAILED", failed.getString("code"))
        }
    }
}
