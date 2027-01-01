package io.github.mangi.eta.agent.model.catalog

import io.github.mangi.eta.agent.spaces.SpaceToolCatalog
import io.github.mangi.eta.agent.tool.AgentConsolidatedTools
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import io.github.mangi.eta.config.Prefs
import org.json.JSONArray

/** 声明模型可见的工具及其 JSON Schema；不包含任何执行逻辑。 */
internal object AgentToolCatalog {
    fun build(
        terminalTools: Boolean,
        browserTools: Boolean,
        deviceDirectTools: Boolean = true,
        deviceSensitiveReadTools: Boolean = false,
        deviceSensitiveActionTools: Boolean = false,
        skillGitHubDiscovery: Boolean = false,
        skillGitHubInstall: Boolean = false,
        memoryTools: Boolean = false,
        memoryWritable: Boolean = true,
        capabilities: AgentToolCapabilities = AgentToolCapabilities(rootAvailable = true),
        localWebSearch: Boolean = true,
        githubConnectorTools: Boolean = false,
        disabledTools: Set<String> = emptySet(),
    ): JSONArray =
        capabilities.project(JSONArray().also { tools ->
            AgentContextAppToolCatalog.appendTo(tools)
            AgentContextAppToolCatalog.appendAppFunctions(
                tools = tools,
                allowList = deviceDirectTools,
                allowExecute = deviceSensitiveActionTools,
            )
            AgentGestureToolCatalog.appendTo(tools)
            AgentTextSystemToolCatalog.appendTo(tools)
            AgentDeviceToolCatalog.appendTo(
                tools,
                directTools = deviceDirectTools,
                sensitiveReadTools = deviceSensitiveReadTools,
                sensitiveActionTools = deviceSensitiveActionTools,
            )
            if (browserTools) {
                AgentWebToolCatalog.appendTo(tools, includeSearch = localWebSearch)
                AgentBrowserToolCatalog.appendTo(tools)
            }
            AgentSkillToolCatalog.appendTo(
                tools,
                githubDiscovery = skillGitHubDiscovery,
                githubInstall = skillGitHubInstall,
            )
            if (memoryTools) {
                AgentMemoryToolCatalog.appendTo(tools, writable = memoryWritable)
                AgentMindToolCatalog.appendTo(tools, writable = memoryWritable)
            }
            if (githubConnectorTools) {
                AgentGitHubToolCatalog.appendTo(tools)
            }
            // 空间：本地 HTML 小应用，权限档位在目录过滤与执行入口统一拦截。
            SpaceToolCatalog.appendTo(tools)
            // SSH 远程主机：ssh_hosts 只读列主机、ssh_exec 远程执行（仅完全访问档）。
            AgentSshToolCatalog.appendTo(tools)
            if (terminalTools) {
                AgentFileVisionToolCatalog.appendTo(tools)
                AgentTerminalToolCatalog.appendTo(tools)
                AgentFileToolCatalog.appendTo(tools)
            }
        }).let { projected ->
            if (disabledTools.isEmpty()) {
                projected
            } else {
                JSONArray().also { filtered ->
                    for (index in 0 until projected.length()) {
                        val tool = projected.getJSONObject(index)
                        val name = tool.getJSONObject("function").getString("name")
                        if (!Prefs.isToolEnabledInSet(name, disabledTools)) continue
                        if (AgentConsolidatedTools.find(name) != null) {
                            AgentConsolidatedTools.filterTool(tool) { member ->
                                Prefs.isToolEnabledInSet(member.legacyName, disabledTools)
                            }?.let(filtered::put)
                        } else {
                            filtered.put(tool)
                        }
                    }
                }
            }
        }
}
