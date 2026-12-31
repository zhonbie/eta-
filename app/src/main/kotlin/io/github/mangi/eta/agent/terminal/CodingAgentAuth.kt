package io.github.mangi.eta.agent.terminal

import java.net.URI

internal enum class CodingAgentAuth(
    val backend: CodingAgentBackend,
    val loginCommand: String,
    val logoutCommand: String?,
    private val hosts: Set<String>,
) {
    CODEX(CodingAgentBackend.CODEX, "codex login --device-auth", "codex logout", setOf("auth.openai.com")),
    CLAUDE(CodingAgentBackend.CLAUDE, "claude auth login", "claude auth logout",
        setOf("claude.ai", "claude.com", "platform.claude.com")),
    ANTIGRAVITY(CodingAgentBackend.AGY, "agy login --no-browser", null, setOf("accounts.google.com"));

    val requiresInput: Boolean get() = this != CODEX

    fun authorizeUrl(line: String): String? = urls.findAll(line).map { match ->
        match.value.trimEnd(')', ']', ',', '.')
    }.firstOrNull { candidate ->
        if (this == CODEX) {
            candidate == "https://auth.openai.com/codex/device"
        } else {
            val uri = runCatching { URI(candidate) }.getOrNull()
            uri?.scheme == "https" && uri.host in hosts && uri.rawUserInfo == null &&
                (uri.port == -1 || uri.port == 443)
        }
    }

    companion object {
        private val urls = Regex("""https://[^\s<>"]+""")
        fun forBackend(backend: CodingAgentBackend): CodingAgentAuth? = entries.firstOrNull { it.backend == backend }
        fun validCode(value: String): Boolean = value.isNotEmpty() && value.length < 4096 &&
            value.all { it in ' '..'~' }
    }
}
