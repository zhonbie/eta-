package io.github.mangi.eta.agent.terminal

// Catalog IDs and ACP launch commands follow dsh-Go's agent-backends manifest.
internal enum class CodingAgentBackend(
    val id: String,
    val label: String,
    val executable: String,
    val packages: List<String>,
    val acpArguments: String? = null,
) {
    CODEX("Codex", "Codex", "codex", listOf("@openai/codex@0.177.4")),
    CLAUDE("claude", "Claude Code", "claude", listOf("@anthropic-ai/claude-code")),
    PI("acp:pi", "Pi", "pi-acp", listOf("@earendil-works/pi-coding-agent@1.10.0", "pi-acp@0.0.36"), ""),
    OPEN_CODE("acp:opencode", "OpenCode", "opencode", listOf("opencode-ai"), "acp"),
    GEMINI("acp:gemini", "Gemini CLI", "gemini", listOf("@google/gemini-cli"), "--experimental-acp"),
    QWEN("acp:qwen", "Qwen Code", "qwen", listOf("@qwen-code/qwen-code"), "--experimental-acp"),
    DSH("acp:dsh", "DSH", "dsh", listOf("@deepseek-ai/dsh"), "--profile acp"),
    AGY("acp:agy", "Antigravity", "agy", emptyList(), "acp");

    val versionCommand: String
        get() = if (this == PI) "command -v pi-acp >/dev/null && pi --version" else "$executable --version"

    companion object {
        fun fromId(id: String?): CodingAgentBackend? = entries.firstOrNull { it.id == id }
    }
}
