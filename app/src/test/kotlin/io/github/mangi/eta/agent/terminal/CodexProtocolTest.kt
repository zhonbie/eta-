package io.github.mangi.eta.agent.terminal

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexProtocolTest {
    @Test fun nativeHistoryUsesNamedThreadsAndRendersToolResults() {
        val row = JSONObject("""{"id":"session-1","cwd":"/workspace/site","name":null,"preview":"Fix it\nNext line","model":"fixture","modelProvider":"openai"}""")
        assertEquals(CodexThread("session-1", "Fix it", "/workspace/site", "fixture", "openai"), CodexThread.parse(row))
        val item = JSONObject("""{"type":"commandExecution","id":"item-1","command":"git status","aggregatedOutput":"clean","exitCode":0}""")
        assertEquals(CodexItem("turn-1:item-1", "终端命令 · 退出码 0", "git status\n\nclean",
            toolName = "terminal", command = "git status", state = CodexItemState.Completed), CodexItem.parse(item, "turn-1"))
    }

    @Test fun textHistoryAndApprovalEventsUseTheNativeSchema() {
        val item = JSONObject().put("id", "m").put("type", "userMessage")
            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "hello")))
        assertEquals(CodexItem("t:m", "你", "hello", true, state = CodexItemState.Completed), CodexItem.parse(item, "t"))
        val request = JSONObject().put("command", "git diff").put("cwd", "/workspace/site")
        assertEquals("git diff\n/workspace/site", codexApproval("item/commandExecution/requestApproval", 42, request)?.detail)
        assertNull(codexApproval("item/permissions/requestApproval", 42, request))
    }

    @Test fun threadDefaultsKeepAnExistingOfficialModelAndPickTheCustomModelWhenSelected() {
        val thread = CodexThread("thread-id", "A", "/workspace", "older-model", "openai")
        val defaults = CodexDefaults(model = "new-model", sandbox = "read-only")
        val restored = CodexAppServer.threadParams(thread.cwd, defaults, thread, null, "Keep project instructions")
        assertEquals("older-model", restored.getString("model"))
        assertEquals("thread-id", restored.getString("threadId"))
        assertEquals("read-only", restored.getString("sandbox"))
        assertEquals("user", restored.getString("approvalsReviewer"))
        assertEquals("on-request", restored.getString("approvalPolicy"))
        val instructions = restored.getString("developerInstructions")
        assertTrue(instructions.startsWith("Keep project instructions\n\n"))
        assertTrue(instructions.contains("require_escalated"))
        val channel = CodexChannel("test", "Test", "https://example.org/v1", "custom-model")
        val custom = CodexAppServer.threadParams(thread.cwd, defaults, thread, channel)
        assertEquals("custom-model", custom.getString("model"))
        assertEquals("eta-channel-test", custom.getString("modelProvider"))
        val fresh = CodexAppServer.threadParams(thread.cwd, defaults, null, null)
        assertFalse(fresh.has("threadId"))
        assertEquals("new-model", fresh.getString("model"))
    }

    @Test fun tokenUsageCountsOnlyTheCurrentTurnAndIgnoresDuplicateTotals() {
        val turn = CodexTurnUsage()
        val first = CodexTokenUsage(20, 5, 4, 2, 1)
        val prior = CodexTokenUsage(100, 28, 12, 10, 0)
        val next = CodexTokenUsage(30, 8, 16, 3, 0)
        fun event(last: CodexTokenUsage, total: CodexTokenUsage) =
            JSONObject().put("last", last.toJson()).put("total", total.toJson())

        turn.update(event(first, prior + first))
        val second = event(next, prior + first + next)
        turn.update(second)
        turn.update(second)
        val stats = CodexReplyStats("recorded-model", turn.usage)
        assertEquals(first + next, turn.usage)
        assertEquals(stats, CodexReplyStats.parse(stats.toJson()))
        val items = listOf(CodexItem("turn:first", "Codex", "progress", true),
            CodexItem("turn:last", "Codex", "reply", true), CodexItem("turn:tool", "工具", "result"))
            .withReplyStats(stats)
        assertNull(items.first().reply)
        assertEquals(stats, items[1].reply)
        assertNull(items.last().reply)
    }

    @Test fun channelsRequireHttpsAndNeverPutKeysIntoCommandArguments() {
        assertEquals("https://example.org/v1", CodexChannel.validateUrl("https://example.org/v1/responses/"))
        listOf("http://example.org", "https://key@example.org/v1", "https://example.org/v1?key=secret")
            .forEach { assertTrue(runCatching { CodexChannel.validateUrl(it) }.isFailure) }
        val args = CodexAppServer.launchCommand(CodexChannel("test", "Name", "https://example.org/v1", "fixture"))
        assertTrue(args.indexOf("mkdir -p -m 700") in 0 until args.indexOf("exec codex"))
        assertTrue(args.contains("read -r ETA_CODEX_CHANNEL_KEY"))
        assertTrue(args.contains("shell_environment_policy.inherit"))
        assertTrue(args.contains("wire_api"))
        assertFalse(CodexAppServer.launchCommand(null).contains("read -r"))
    }

    @Test fun relayConfigKeepsCatalogAndHeaderValuesOutOfCommandArguments() {
        val channel = CodexChannel(
            "relay", "Relay", "https://relay.example/v1", "fixture",
            modelCatalogUrl = "https://relay.example/v1/models",
            authMode = CodexChannelAuthModes.API_KEY_HEADER,
            authHeaderName = "x-api-key",
        )
        val command = CodexAppServer.launchCommand(
            channel,
            customHeaders = mapOf("x-openai-actor-authorization" to "secret-header"),
            authMode = CodexChannelAuthModes.API_KEY_HEADER,
            authHeaderName = "x-api-key",
        )
        assertTrue(command.contains("model_catalog_url"))
        assertTrue(command.contains("env_http_headers"))
        assertTrue(command.contains("ETA_CODEX_CHANNEL_HEADER_0"))
        assertFalse(command.contains("secret-header"))
        assertTrue(CodexAppServer.launchCommand(channel, authMode = CodexChannelAuthModes.NONE)
            .contains("model_catalog_url"))
        assertFalse(CodexAppServer.launchCommand(channel, authMode = CodexChannelAuthModes.NONE)
            .contains("read -r ETA_CODEX_CHANNEL_KEY"))
        assertEquals("https://relay.example/v1/models", CodexChannel.validateCatalogUrl(
            "https://relay.example/v1/models", channel.endpoint,
        ))
        assertTrue(runCatching {
            CodexChannel.validateCatalogUrl("https://other.example/models", channel.endpoint)
        }.isFailure)
    }
}
