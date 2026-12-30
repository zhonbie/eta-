package io.github.mangi.eta.agent.connector

import io.github.mangi.eta.agent.model.catalog.AgentGitHubToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentToolCatalog
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import io.github.mangi.eta.agent.tool.AgentToolRequirements
import io.github.mangi.eta.agent.tool.RootRequirement
import io.github.mangi.eta.config.Prefs
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubConnectorTest {

    @Test
    fun githubToolsOnlyAppearWhenConnectorEnabled() {
        val disabled = AgentToolCatalog.build(
            terminalTools = false,
            browserTools = false,
        ).toolNames()
        assertTrue(disabled.none { it in AgentGitHubToolCatalog.names })

        val enabled = AgentToolCatalog.build(
            terminalTools = false,
            browserTools = false,
            githubConnectorTools = true,
            capabilities = AgentToolCapabilities(rootAvailable = false),
        ).toolNames()
        assertTrue(enabled.containsAll(AgentGitHubToolCatalog.names))
        assertEquals(enabled.size, enabled.toSet().size)
    }

    @Test
    fun githubWriteToolsAreWorkspaceBlockedButReadToolsAreNot() {
        assertTrue(AgentGitHubToolCatalog.names.containsAll(AgentGitHubToolCatalog.writeNames))
        assertTrue(AgentGitHubToolCatalog.readNames.none { it in AgentGitHubToolCatalog.writeNames })
        AgentGitHubToolCatalog.writeNames.forEach { name ->
            assertTrue("$name must be blocked in workspace mode", Prefs.isWorkspaceBlockedTool(name))
        }
        AgentGitHubToolCatalog.readNames.forEach { name ->
            assertFalse("$name must stay available in workspace mode", Prefs.isWorkspaceBlockedTool(name))
        }
    }

    @Test
    fun githubToolsAreRegisteredReadOnlyWithoutRoot() {
        AgentGitHubToolCatalog.names.forEach { name ->
            val requirement = AgentToolRequirements.find(name)
            assertTrue("$name must be registered", requirement != null)
            assertEquals(RootRequirement.NONE, requirement!!.rootRequirement)
            assertFalse(requirement.gui)
        }
    }

    @Test
    fun fileContentDecodesBase64AndTruncates() {
        val text = "hello 世界\n".repeat(50)
        val payload = JSONObject()
            .put("path", "README.md")
            .put("type", "file")
            .put("size", text.toByteArray().size)
            .put("encoding", "base64")
            .put("content", Base64.getMimeEncoder().encodeToString(text.toByteArray()))
        val shaped = shapeFileContent("zhonbie", "eta-", payload, maxChars = 1_000)
        assertEquals(text.length, shaped.getInt("total_chars"))
        assertFalse(shaped.getBoolean("truncated"))
        assertEquals(text, shaped.getString("content"))

        val truncated = shapeFileContent("zhonbie", "eta-", payload, maxChars = 10)
        assertTrue(truncated.getBoolean("truncated"))
        assertEquals(10, truncated.getString("content").length)
    }

    @Test
    fun binaryAndOversizedFilesAreNotDumpedAsText() {
        val binary = JSONObject()
            .put("path", "a.bin")
            .put("type", "file")
            .put("size", 3)
            .put("encoding", "base64")
            .put("content", Base64.getEncoder().encodeToString(byteArrayOf(1, 0, 2)))
        val shapedBinary = shapeFileContent("o", "r", binary, maxChars = 1_000)
        assertFalse(shapedBinary.has("content"))
        assertTrue(shapedBinary.getString("content_note").contains("二进制"))

        val oversized = JSONObject()
            .put("path", "big.txt")
            .put("type", "file")
            .put("size", 5_000_000)
            .put("encoding", "none")
            .put("content", "")
        val shapedOversized = shapeFileContent("o", "r", oversized, maxChars = 1_000)
        assertFalse(shapedOversized.has("content"))
        assertTrue(shapedOversized.getString("content_note").contains("未返回"))
    }

    @Test
    fun issueSummaryMarksPullRequestsAndLabels() {
        val issue = JSONObject()
            .put("number", 7)
            .put("title", "修个 bug")
            .put("state", "open")
            .put("pull_request", JSONObject().put("url", "https://example.invalid"))
            .put("labels", JSONArray().put(JSONObject().put("name", "bug")))
            .put("user", JSONObject().put("login", "zhonbie"))
            .put("comments", 3)
        val shaped = shapeIssueSummary(issue)
        assertTrue(shaped.getBoolean("is_pull_request"))
        assertEquals("bug", shaped.getJSONArray("labels").getString(0))
        assertEquals("zhonbie", shaped.getString("user"))
    }

    private fun JSONArray.toolNames(): List<String> =
        (0 until length()).map { getJSONObject(it).getJSONObject("function").getString("name") }
}
