package io.github.mangi.eta.agent.plugin

/** A declaration-only Eta plugin. Plugins can expose existing MCP or local tools under a stable alias. */
internal data class EtaPlugin(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val tools: List<EtaPluginTool>,
    val enabled: Boolean = true,
)

internal data class EtaPluginTool(
    val pluginId: String,
    val name: String,
    val description: String,
    val parametersJson: String,
    val target: String,
    val kind: Kind,
    val mcpServerId: String? = null,
) {
    enum class Kind { MCP, LOCAL }

    val alias: String get() = "plugin_${pluginPart()}_${namePart()}"

    private fun pluginPart(): String = pluginId
        .lowercase()
        .replace(Regex("[^a-z0-9_-]"), "_")
        .trim('_')
        .take(24)
        .ifBlank { "custom" }
    private fun namePart(): String = name
        .lowercase()
        .replace(Regex("[^a-z0-9_-]"), "_")
        .trim('_')
        .take(30)
        .ifBlank { "tool" }

}
