package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.agent.terminal.linux.AlpineEnvironmentInstaller
import io.github.mangi.eta.agent.terminal.linux.DebianEnvironmentInstaller
import io.github.mangi.eta.agent.terminal.linux.InstallerCommandResult
import io.github.mangi.eta.agent.terminal.linux.InstallerShellRunner
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfileInstaller
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfiles
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class CodingInstallProgress(
    val stage: String,
    val bytes: Long = 0,
    val total: Long = 0,
)

internal object CodingAgentInstaller {
    private val mutex = Mutex()
    private val escapeSequence = Regex("\\u001B\\[[0-?]*[ -/]*[@-~]")

    fun cleanLine(value: String): String =
        escapeSequence.replace(value, "").replace(Regex("[\\u0000-\\u001F]"), " ").trim()

    suspend fun execute(
        terminal: TerminalExecutionContext,
        command: String,
        seconds: Long,
        onInputReady: ((OutputStream) -> Unit)? = null,
        onOutput: (String) -> Unit = {},
    ): InstallerCommandResult = InstallerShellRunner.run(
        command, seconds, terminal.linuxEnvironment, terminal.linuxRootfsPath,
        identity = "user", onInputReady = onInputReady, onOutput = onOutput,
    )

    suspend fun installed(terminal: TerminalExecutionContext): Map<CodingAgentBackend, String> {
        if (!terminal.linuxReady || terminal.linuxIdentity != "user") return emptyMap()
        val probes = CodingAgentBackend.entries.joinToString("\n") { agent ->
            """if version=$( (${agent.versionCommand}) 2>/dev/null); then printf '%s\t%s\n' ${shellQuote(agent.id)} "${'$'}version"; fi"""
        }
        return execute(terminal, probes, 40).output.lineSequence().mapNotNull { line ->
            val agent = CodingAgentBackend.fromId(line.substringBefore('\t')) ?: return@mapNotNull null
            agent to cleanLine(line.substringAfter('\t', "")).ifBlank { "已安装" }
        }.toMap()
    }

    suspend fun available(terminal: TerminalExecutionContext, agent: CodingAgentBackend): Boolean =
        terminal.linuxReady && terminal.linuxIdentity == "user" &&
            execute(terminal, agent.versionCommand, 15).exitCode == 0

    suspend fun prepareLinux(
        context: Context,
        terminal: TerminalExecutionContext,
        agent: CodingAgentBackend,
        progress: (CodingInstallProgress) -> Unit,
        log: (String) -> Unit,
    ) {
        check(terminal.linuxIdentity == "user") { "请在 Linux 工具环境设置中为当前发行版选择 PRoot。" }
        val distribution = checkNotNull(terminal.linuxEnvironment.linuxDistribution)
        if (!terminal.linuxReady) {
            progress(CodingInstallProgress("准备 Linux 基础环境"))
            val result = when (distribution) {
                LinuxDistribution.ALPINE -> AlpineEnvironmentInstaller(context).installBase {
                    progress(CodingInstallProgress("Alpine · ${it.stage.name}", it.downloadedBytes, it.totalBytes))
                }
                LinuxDistribution.DEBIAN -> DebianEnvironmentInstaller(context).installBase {
                    progress(CodingInstallProgress("Debian · ${it.stage.name}", it.downloadedBytes, it.totalBytes))
                }
            }
            check(terminal.linuxReady) { "安装 Linux 基础环境失败 · $result" }
        }
        if (!terminal.linuxCommonToolsReady) {
            progress(CodingInstallProgress("正在安装 Linux 常用工具"))
            val result = when (distribution) {
                LinuxDistribution.ALPINE -> AlpineEnvironmentInstaller(context).installTools(onOutput = log)
                LinuxDistribution.DEBIAN -> DebianEnvironmentInstaller(context).installTools(onOutput = log)
            }
            check(terminal.linuxCommonToolsReady) { "安装 Linux 常用工具失败 · $result" }
        }
        if (agent == CodingAgentBackend.CODEX) return
        // DSH's current package needs Node 24.22.3 LTS or Node 26.13.1 and later.
        val compatibleNode = when (agent) {
            CodingAgentBackend.DSH -> "(m===24&&(n>22||n===22&&p>=3))||m>26||m===26&&(n>13||n===13&&p>=1)"
            CodingAgentBackend.PI -> "m>22||m===22&&n>=19"
            CodingAgentBackend.QWEN -> "m>=22"
            CodingAgentBackend.GEMINI -> "m>=20"
            CodingAgentBackend.CLAUDE, CodingAgentBackend.AGY -> "m>=18"
            else -> "m>=20"
        }
        val nodeCheck = """node -e 'const [m,n,p]=process.versions.node.split(".").map(Number);process.exit(($compatibleNode)?0:1)'"""
        val probe = "$nodeCheck && npm --version"
        if (execute(terminal, probe, 15).exitCode == 0) return
        progress(CodingInstallProgress("正在安装 Node.js 和 npm"))
        val node = LinuxPackageProfileInstaller(context, distribution, LinuxPackageProfiles.NODE)
        val result = node.install(onOutput = log) {
            progress(CodingInstallProgress("Node.js · ${it.stage.name}", it.downloadedBytes, it.totalBytes))
        }
        check(node.isReady() && execute(terminal, "npm --version", 15).exitCode == 0) {
            "安装 Node.js 和 npm 失败 · $result"
        }
        check(execute(terminal, nodeCheck, 15).exitCode == 0) {
            "当前 Node.js 版本不满足 ${agent.label} 要求，请在 Linux 工具环境中选择 Debian 并重试。"
        }
    }

    suspend fun install(
        context: Context,
        agent: CodingAgentBackend,
        progress: (CodingInstallProgress) -> Unit,
        log: (String) -> Unit,
    ) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val terminal = TerminalExecutionContext.capture(context)
            prepareLinux(context, terminal, agent, progress, log)
            if (agent == CodingAgentBackend.CODEX) {
                CodexCliInstaller.install(context, terminal, progress, log)
                return@withContext
            }
            val stage = "正在下载安装 ${agent.label}"
            progress(CodingInstallProgress(stage))
            val install = if (agent == CodingAgentBackend.AGY) {
                val root = File(checkNotNull(terminal.linuxRootfsPath))
                val script = File.createTempFile("eta-install-agy-", ".mjs", File(root, "tmp"))
                try {
                    context.assets.open("coding-agents/install-antigravity.mjs").use { source ->
                        script.outputStream().use { target -> source.copyTo(target) }
                    }
                    execute(terminal, "node ${shellQuote("/tmp/${script.name}")}", 600) { line ->
                        if (line.startsWith("ETA_DOWNLOAD ")) {
                            val counts = line.removePrefix("ETA_DOWNLOAD ").split(' ')
                            val received = counts.getOrNull(0)?.toLongOrNull() ?: 0
                            val total = counts.getOrNull(1)?.toLongOrNull() ?: 0
                            progress(CodingInstallProgress(stage, received, total))
                        } else log(line)
                    }
                } finally {
                    script.delete()
                }
            } else {
                val packages = agent.packages.joinToString(" ", transform = ::shellQuote)
                val command = "npm install --global --prefix /usr/local --include=optional --no-audit --no-fund " +
                    "--loglevel=http --fetch-retries=1 --fetch-timeout=45000"
                val official = execute(terminal, "$command --registry=https://registry.npmjs.org/ $packages", 300, onOutput = log)
                if (official.exitCode == 0) official else {
                    log("官方 npm 源安装失败，正在尝试镜像。")
                    progress(CodingInstallProgress("正在从 npm 镜像下载安装 ${agent.label}"))
                    execute(terminal, "$command --registry=https://registry.npmmirror.com/ $packages", 300, onOutput = log)
                }
            }
            check(install.exitCode == 0) {
                when {
                    agent == CodingAgentBackend.AGY && "ETA_AGY_DEBIAN_REQUIRED" in install.output ->
                        "Antigravity 暂未发布 Alpine 安装包。请在 Linux 工具环境切换到 Debian（PRoot）后重试。"
                    install.exitCode == -1 -> "无法启动安装命令，请检查 PRoot 的状态。"
                    install.exitCode == -2 -> "安装超时，请检查网络后重试。"
                    else -> "安装失败（退出码 ${install.exitCode}），请查看下方安装日志。"
                }
            }
            progress(CodingInstallProgress("正在验证 ${agent.label}"))
            val probe = execute(terminal, agent.versionCommand, 20, onOutput = log)
            check(probe.exitCode == 0) { "${agent.label} 在当前 Linux 环境启动失败（退出码 ${probe.exitCode}）" }
        }
    }

    suspend fun uninstall(context: Context, agent: CodingAgentBackend, log: (String) -> Unit) = mutex.withLock {
        val terminal = TerminalExecutionContext.capture(context)
        check(terminal.linuxReady && terminal.linuxIdentity == "user") { "当前 PRoot 环境不可用" }
        if (agent == CodingAgentBackend.CODEX) {
            withContext(Dispatchers.IO) { CodexCliInstaller.removeManaged(terminal) }
            val legacy = execute(terminal, "test -d /usr/local/lib/node_modules/@openai/codex", 15)
            if (legacy.exitCode == 1) return@withLock
            check(legacy.exitCode == 0) { "无法检查旧版 Codex 安装目录。" }
        }
        val packages = agent.packages.joinToString(" ") { shellQuote(it.substringBeforeLast('@').ifEmpty { it }) }
        val command = if (agent == CodingAgentBackend.AGY) "rm -f /usr/local/bin/agy"
        else "npm uninstall --global --prefix /usr/local $packages"
        val result = execute(terminal, command, 120, onOutput = log)
        check(result.exitCode == 0) { "卸载失败（退出码 ${result.exitCode}）" }
    }
}
