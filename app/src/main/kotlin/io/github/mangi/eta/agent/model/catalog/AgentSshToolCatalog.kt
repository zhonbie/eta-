package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * SSH 远程工具目录：ssh_hosts 只读列主机、ssh_exec 在已保存主机上执行命令、
 * ssh_codex 在远程主机上跑 Codex CLI（连接方式为 Codex Agent 的主机默认走它）。
 * 两者都只对用户已在界面添加、且主机指纹已被信任的主机工作；
 * 工具调用不弹指纹确认，未信任直接报错。凭据不经过模型。
 */
internal object AgentSshToolCatalog {
    val names = setOf("ssh_hosts", "ssh_exec", "ssh_codex")

    fun appendTo(tools: JSONArray) {
        tools.put(
            AgentToolSchema.function(
                name = "ssh_hosts",
                description = "列出用户已保存的 SSH 主机（id、名称、目标、认证与连接方式、是否当前选中、指纹是否已信任）。" +
                    "不含任何凭据。执行远程命令前先用它确认 host_id；没有主机时请用户在远程主机页添加。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put("properties", JSONObject())
                    .put("required", JSONArray())
                    .put("additionalProperties", false),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "ssh_exec",
                description = "在用户已保存的 SSH 主机上经 exec 通道执行一条远程命令，返回 stdout、stderr 与退出码。" +
                    "host_id 省略时用当前选中的远程主机；主机指纹未被用户信任时直接报错、不弹窗。" +
                    "输出截断 16000 字符，超时上限 180 秒。托管实例主机会先确保其启动命令在远程运行。" +
                    "这是远程服务器上的真实执行，破坏性命令先向用户确认。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put("command", text("要在远程主机执行的完整命令（sh 语法）。"))
                            .put("host_id", text("可选。ssh_hosts 返回的主机 id（或主机名称）；省略用当前选中主机。"))
                            .put("cwd", text("可选。远程工作目录；省略用该主机保存的工作目录。"))
                            .put(
                                "timeout_seconds",
                                JSONObject().put("type", "integer")
                                    .put("description", "可选。超时秒数，默认 60，最多 180；超时会断开该命令通道。"),
                            ),
                    )
                    .put("required", JSONArray(listOf("command")))
                    .put("additionalProperties", false),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "ssh_codex",
                description = "在已保存的 SSH 主机上经 exec 通道运行远程 Codex CLI（codex exec）执行开发任务，" +
                    "工作目录为该主机保存的工作目录，同一主机自动复用 Codex 会话上下文。" +
                    "连接方式为 Codex Agent 的主机，编码/改文件/跑测试默认用它；简单只读查看用 ssh_exec。" +
                    "远程未装 Codex 或工作目录不存在时如实返回 CODEX_NOT_INSTALLED / CODEX_WORKDIR_MISSING，不假装执行。" +
                    "超时默认 600 秒、最多 1800 秒。返回 Codex 最终回复、会话 id 与状态。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put("prompt", text("交给远程 Codex 的完整任务说明：目标、范围、验收标准写清。"))
                            .put("host_id", text("可选。ssh_hosts 返回的主机 id（或主机名称）；省略用当前选中主机。"))
                            .put(
                                "fresh_session",
                                JSONObject().put("type", "boolean")
                                    .put("description", "可选。true 时不复用旧 Codex 会话、新开会话；默认复用。"),
                            )
                            .put(
                                "timeout_seconds",
                                JSONObject().put("type", "integer")
                                    .put("description", "可选。超时秒数，默认 600，最多 1800。"),
                            ),
                    )
                    .put("required", JSONArray(listOf("prompt")))
                    .put("additionalProperties", false),
            ),
        )
    }

    private fun text(description: String) =
        JSONObject().put("type", "string").put("description", description)
}
