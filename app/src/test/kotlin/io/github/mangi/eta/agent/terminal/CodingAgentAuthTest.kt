package io.github.mangi.eta.agent.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodingAgentAuthTest {
    @Test
    fun acceptsOnlyExpectedAuthorizationHosts() {
        val claude = CodingAgentAuth.CLAUDE
        val agy = CodingAgentAuth.ANTIGRAVITY
        val codex = CodingAgentAuth.CODEX
        val claudeUrl = "https://claude.ai/oauth/authorize?state=abc"
        val googleUrl = "https://accounts.google.com/o/oauth2/auth?state=abc"
        assertEquals(claudeUrl, claude.authorizeUrl("Open ($claudeUrl)"))
        assertEquals(googleUrl, agy.authorizeUrl(googleUrl))
        assertEquals("https://auth.openai.com/codex/device", codex.authorizeUrl(
            "  https://auth.openai.com/codex/device",
        ))
        assertNull(claude.authorizeUrl("https://claude.ai.example.org/oauth"))
        assertNull(claude.authorizeUrl("https://example.org@claude.ai/oauth"))
        assertNull(claude.authorizeUrl("https://claude.ai:8080/oauth"))
        assertNull(agy.authorizeUrl(claudeUrl))
        assertNull(codex.authorizeUrl("https://auth.openai.com/codex/device?next=other"))
    }

    @Test
    fun acceptsOnlySinglePrintableLinesAsAuthorizationInput() {
        assertTrue(CodingAgentAuth.validCode("first-part#second-part"))
        assertTrue(CodingAgentAuth.validCode("http://localhost:8080/?code=abc"))
        assertFalse(CodingAgentAuth.validCode(""))
        assertFalse(CodingAgentAuth.validCode("code\nanother line"))
        assertFalse(CodingAgentAuth.validCode("a".repeat(4096)))
    }
}
