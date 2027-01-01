package io.github.mangi.eta.agent.ssh

/**
 * 远程执行位置的系统提示词段落：当前对话归属某台 SSH 主机时注入，
 * 让模型默认在远程执行 shell/文件/代码/Git，而不是误用手机本地 terminal。
 *
 * 段落只含主机公开元数据（名称、目标、连接方式、工作目录、host_id），
 * 绝不含凭据；也不塞延迟、连接状态等瞬时信息，保持段落稳定，
 * 避免每轮变化打碎 Provider 前缀缓存。
 */
internal fun buildSshRemoteSystemContext(host: SshHost, fullAccess: Boolean): String {
    val modeLabel = when (host.connectionMode) {
        SshConnectionMode.TERMINAL_ONLY -> "仅 Agent（只建 SSH 连接，不启动远程进程）"
        SshConnectionMode.STARTUP_COMMAND -> "托管实例（连接时确保启动命令在远程后台运行）"
        SshConnectionMode.EXISTING_SESSION -> "已有实例（远程服务已在运行，连接时建立本地端口转发隧道）"
        SshConnectionMode.CODEX_AGENT -> "Codex Agent（远程 Codex CLI 执行，同一对话复用 Codex 会话）"
    }
    val workDir = host.workingDirectory.trim().ifBlank { "（未设置，远程登录默认目录）" }
    val header = """
        [远程执行位置]
        当前对话归属远程主机「${host.name}」（${host.target}），连接方式：$modeLabel，工作目录：$workDir。
    """.trimIndent()
    if (!fullAccess) {
        return header + "\n" +
            "远程执行在当前权限档位不可用（ssh_exec / ssh_hosts / ssh_codex 仅完全访问档开放）。" +
            "不要改用手机本地 terminal 冒充远程执行；涉及这台主机的操作请用户先把权限档位切到「完全访问」再继续。"
    }
    if (host.connectionMode == SshConnectionMode.CODEX_AGENT) {
        return header + "\n" + """
            这台主机是 Codex Agent：编码、改文件、跑测试等开发任务默认交远程 Codex 执行，用 ssh_codex 并显式传 host_id="${host.id}"，prompt 写清目标、范围与验收；同一对话自动复用 Codex 会话上下文，不要每轮把全部背景重述一遍。
            简单只读查看（ls、cat、git status 等）可用 ssh_exec 直接查，不必惊动 Codex；不要改用手机本地 terminal 冒充远程执行，汇报时说清结果来自远程 Codex 还是 ssh_exec。
            ssh_codex 返回 CODEX_NOT_INSTALLED / CODEX_WORKDIR_MISSING 时如实告诉用户远程还没装好 Codex 或工作目录不存在，不要假装已执行、不要改用本地执行绕过；请用户在远程装好 Codex（或改工作目录）后重连复检。
            若 ssh_codex 返回主机指纹未信任（HOST_KEY_UNTRUSTED），不要重试；请用户先去远程主机页连接一次并确认指纹，再继续。
        """.trimIndent()
    }
    return header + "\n" + """
        shell、文件、代码、Git 等操作默认在这台远程主机上执行：用 ssh_exec，并显式传 host_id="${host.id}"，不要省略 host_id 依赖当前选中主机（用户中途切换主机会串机）。
        手机本地 terminal 只在用户明确说手机/本机、或需要在本机与远程之间搬运文件时使用；本地执行的结果不要冒充远程结果，汇报时说清是在哪台机器上执行的。
        每条 ssh_exec 是独立的非交互 exec 通道：不保留 cwd 与环境变量（需要时在命令里 cd 到目标目录，或传 cwd 参数），超时上限 180 秒；长任务用 nohup/tmux 放到后台，再用后续 ssh_exec 轮询日志与进程状态，不要一条命令等到底。
        若 ssh_exec 返回主机指纹未信任（HOST_KEY_UNTRUSTED），不要重试、不要改用本地执行绕过；请用户先去远程主机页连接一次并确认指纹，再继续。
    """.trimIndent()
}
