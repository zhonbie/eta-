package io.github.mangi.eta.agent.tool

import android.content.Context
import io.github.mangi.eta.agent.mcp.McpRunSnapshot
import io.github.mangi.eta.agent.mcp.McpToolExecutor
import io.github.mangi.eta.agent.model.catalog.AgentToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.plugin.PluginCatalog
import io.github.mangi.eta.agent.runtime.AgentRuntimePolicy
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.core.AndroidAgentLogger
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.runBlocking

/**
 * Eta 与 Codex 共用的工具注册表：目录只从 [AgentToolCatalog] 一处生成，
 * 执行只走 [AgentLocalTools] 一处。Eta 新增工具后 Codex 自动同步，
 * 不再出现「Eta 更新了 Codex 没有」。含 ssh_hosts/ssh_exec/ssh_codex、
 * present_file、GitHub、记忆、空间、浏览器、设备等全部 Eta 工具。
 */
internal object EtaSharedToolRegistry {
    /** 全部 Eta 工具的 function 定义（与 Eta 对话同源，受工具开关与权限档位约束）。 */
    fun functions(context: Context): List<JSONObject> {
        val capabilities = AgentToolCapabilities.capture(context)
            .copy(accessibilityAvailable = true)
        val permissions = AgentRuntimePolicy.permissions(Prefs.localAgentPreferences())
        val catalog = AgentToolCatalog.build(
            terminalTools = true,
            browserTools = permissions.browserTools,
            deviceDirectTools = permissions.deviceDirectTools,
            deviceSensitiveReadTools = permissions.deviceSensitiveReadTools,
            deviceSensitiveActionTools = permissions.deviceSensitiveActionTools,
            skillGitHubDiscovery = true,
            skillGitHubInstall = true,
            memoryTools = true,
            memoryWritable = true,
            capabilities = capabilities,
            githubConnectorTools =
                Prefs.isEnabled(Prefs.Keys.AGENT_GITHUB_CONNECTOR_ENABLED),
            disabledTools = Prefs.effectiveDisabledTools(),
        )
        val native = (0 until catalog.length()).map {
            catalog.getJSONObject(it).getJSONObject("function")
        }.distinctBy { it.getString("name") }.sortedBy { it.getString("name") }
        if (Prefs.chatPermissionMode() == io.github.mangi.eta.config.ChatPermissionMode.READ_ONLY) {
            return native
        }
        val plugins = PluginCatalog.schemas(context)
        return native + (0 until plugins.length()).mapNotNull { index ->
            plugins.optJSONObject(index)?.optJSONObject("function")
        }.distinctBy { it.getString("name") }.sortedBy { it.getString("name") }
    }

    /** Codex app-server dynamicTools 格式：name/description/inputSchema。 */
    fun codexDynamicTools(context: Context): JSONArray = JSONArray().also { tools ->
        functions(context).forEach { function ->
            tools.put(
                JSONObject()
                    .put("name", function.getString("name"))
                    .put("description", function.optString("description"))
                    .put(
                        "inputSchema",
                        function.optJSONObject("parameters")
                            ?: JSONObject().put("type", "object"),
                    ),
            )
        }
    }

    /** 执行一个 Eta 工具，结果含文件卡载荷（present_file 时 command 为文件卡）。 */
    fun execute(
        context: Context,
        name: String,
        arguments: JSONObject,
    ): AgentModelClient.ToolResult =
        AgentLocalTools(
            context = context.applicationContext,
            logger = AndroidAgentLogger,
            browserRunId = "codex-shared-${UUID.randomUUID()}",
        ).use { tools ->
            val call = AgentModelClient.ToolCall(
                id = "codex-${UUID.randomUUID()}",
                name = name,
                argumentsJson = arguments.toString(),
            )
            val plugin = PluginCatalog.resolve(context, name)
            if (plugin == null || plugin.kind == io.github.mangi.eta.agent.plugin.EtaPluginTool.Kind.LOCAL) {
                tools.execute(if (plugin == null) call else call.copy(name = plugin.target))
            } else {
                val snapshot = runBlocking { McpRunSnapshot.load() }
                McpToolExecutor(snapshot, context).use { mcp ->
                    val mapped = mcp.resolveRaw(plugin.mcpServerId, plugin.target)
                    if (mapped == null) {
                        AgentModelClient.ToolResult(JSONObject().put("ok", false)
                            .put("code", "MCP_TOOL_UNAVAILABLE")
                            .put("message", "插件依赖的 MCP 工具当前未启用").toString())
                    } else mcp.executeMapped(mapped, call.argumentsJson)
                }
            }
        }
}
