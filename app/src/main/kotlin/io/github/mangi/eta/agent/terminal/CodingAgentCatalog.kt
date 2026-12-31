package io.github.mangi.eta.agent.terminal

// Catalog IDs and ACP launch commands follow dsh-Go's agent-backends manifest.
internal enum class CodingAgentBackend(
    val id: String,
    val label: String,
    val executable: String,
    val packages: List<String>,
    val acpArguments: String? = null,
) {
    CODEX("Codex", "Codex", "codex", listOf("@openai/codex@${CodexCliInstaller.VERSION}")),
    CLAUDE("claude", "Claude Code", "claude", listOf("@anthropic-ai/claude-code@2.1.358")),
    PI("acp:pi", "Pi", "pi-acp", listOf("@earendil-works/pi-coding-agent@1.10.0", "pi-acp@0.0.36"), ""),
    OPEN_CODE("acp:opencode", "OpenCode", "opencode", listOf("opencode-ai@1.19.6"), "acp"),
    GEMINI("acp:gemini", "Gemini CLI", "gemini", listOf("@google/gemini-cli@0.74.1"), "--experimental-acp"),
    QWEN("acp:qwen", "Qwen Code", "qwen", listOf("@qwen-code/qwen-code@0.35.1"), "--experimental-acp"),
    DSH("acp:dsh", "DSH", "dsh", listOf("@deepseek-ai/dsh@0.4.0-rc.2"), "--profile acp"),
    AGY("acp:agy", "Antigravity", "agy", emptyList(), "acp");

    val versionCommand: String
        get() = if (this == PI) "command -v pi-acp >/dev/null && pi --version" else "$executable --version"

    companion object {
        fun fromId(id: String?): CodingAgentBackend? = entries.firstOrNull { it.id == id }
    }
}
