package io.github.mangi.eta.agent.terminal

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentRunController
import org.json.JSONArray
import org.json.JSONObject

internal fun runCodingAgent(
    context: TerminalExecutionContext?,
    history: List<AgentModelClient.ConversationMessage>,
    prompt: String,
    controller: AgentRunController,
): String {
    require(context != null && context.linuxReady && context.linuxIdentity == "user") { "请启动 PRoot Linux 环境，再安装并登录 Codex CLI" }
    val supervisor = ShellProcessSupervisor()
    val binding = controller.register {
        supervisor.beginClosing()
        supervisor.takeRemainingProcesses().forEach(supervisor::terminateAndReap)
    }
    try {
        controller.throwIfCancelled()
        val turns = JSONArray()
        for (entry in history) {
            if (entry.role in setOf("assistant", "user") && entry.content.isNotBlank()) {
                turns.put(JSONObject().put("role", entry.role).put("content", entry.content))
            }
        }
        turns.put(JSONObject().put("role", "user").put("content", prompt))
        val result = runOneShotShell(
            processSupervisor = supervisor,
            identity = "user",
            command = "cd ${shellQuote(context.effectiveLinuxCwd)} && exec codex exec --sandbox read-only --skip-git-repo-check --color never -",
            stdin = turns.toString().encodeToByteArray(),
            timeoutSeconds = 300L,
            environment = context.linuxEnvironment,
            linuxRootfsPath = context.linuxRootfsPath,
            linuxSharedMounts = context.sharedMounts,
            maxOutputBytes = 512 * 1024,
        )
        controller.throwIfCancelled()
        check(result.exitCode == 0) { "Codex CLI 执行失败（${result.exitCode}）。请在同一 Linux 终端检查安装、登录和沙箱支持。" }
        check(!result.outputTruncated) { "Codex 回复过长，请缩小请求范围。" }
        return result.output.decodeToString().trim().also { check(it.isNotEmpty()) { "Codex 未返回文本" } }
    } finally {
        binding.close()
        supervisor.beginClosing()
    }
}
