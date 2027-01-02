package io.github.mangi.eta.agent.plugin

import android.content.Context
import io.github.mangi.eta.agent.mcp.McpToolExecutor
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.config.Prefs
import org.json.JSONArray
import org.json.JSONObject

/** Converts enabled plugin declarations into regular function schemas. */
internal object PluginCatalog {
    fun schemas(context: Context): JSONArray = JSONArray().also { destination ->
        PluginStore.list(context).filter { it.enabled }.forEach { plugin ->
            plugin.tools.forEach { tool ->
                val targetHint = if (tool.kind == EtaPluginTool.Kind.MCP) "MCP 工具" else "内置工具 ${tool.target}"
                destination.put(
                    JSONObject().put("type", "function").put(
                        "function", JSONObject()
                            .put("name", tool.alias)
                            .put("description", "插件「${plugin.name}」提供的 $targetHint。 ${tool.description}".trim())
                            .put("parameters", JSONObject(tool.parametersJson)),
                    ),
                )
            }
        }
    }

    fun resolve(context: Context, alias: String): EtaPluginTool? =
        PluginStore.list(context).asSequence().filter { it.enabled }.flatMap { it.tools.asSequence() }
            .firstOrNull { it.alias == alias }
}

/** Executes plugin aliases through the same MCP/local executor and preference gates as native tools. */
internal class PluginToolExecutor(
    private val context: Context,
    private val local: AgentModelClient.ToolExecutor,
    private val mcp: McpToolExecutor,
) : AgentModelClient.ToolExecutor {
    fun contains(name: String): Boolean = PluginCatalog.resolve(context, name) != null

    override fun execute(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        val plugin = PluginCatalog.resolve(context, toolCall.name)
            ?: return failure("UNKNOWN_PLUGIN_TOOL", "插件工具未启用")
        val target = plugin.target
        if (!Prefs.isToolEnabled(target)) {
            return failure("TOOL_DISABLED", "插件所依赖的工具 $target 已关闭")
        }
        return when (plugin.kind) {
            EtaPluginTool.Kind.LOCAL -> local.execute(toolCall.copy(name = target))
            EtaPluginTool.Kind.MCP -> {
                val mapped = mcp.resolveRaw(plugin.mcpServerId, target)
                if (mapped == null) {
                    failure("MCP_TOOL_UNAVAILABLE", "插件依赖的 MCP 工具 $target 当前未启用")
                } else {
                    mcp.executeMapped(mapped, toolCall.argumentsJson)
                }
            }
        }
    }

    private fun failure(code: String, message: String) = AgentModelClient.ToolResult(
        JSONObject().put("ok", false).put("code", code).put("message", message).toString(),
    )
}
