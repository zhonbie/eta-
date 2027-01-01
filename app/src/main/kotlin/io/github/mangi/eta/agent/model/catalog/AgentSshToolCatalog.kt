package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * SSH 远程工具目录：ssh_hosts 只读列主机、ssh_exec 在已保存主机上执行命令。
 * 两者都只对用户已在界面添加、且主机指纹已被信任的主机工作；
 * 工具调用不弹指纹确认，未信任直接报错。凭据不经过模型。
 */
internal object AgentSshToolCatalog {
    val names = setOf("ssh_hosts", "ssh_exec")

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
    }

    private fun text(description: String) =
        JSONObject().put("type", "string").put("description", description)
}
