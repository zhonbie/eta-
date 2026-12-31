package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.agent.terminal.linux.AlpineEnvironmentInstaller
import io.github.mangi.eta.agent.terminal.linux.DebianEnvironmentInstaller
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfileInstaller
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object CodexCli {
    private val installMutex = Mutex()
    // Same official npm package and release as the dsh-Go phone backend.
    private const val PACKAGE = "@openai/codex@0.177.4"

    private fun run(terminal: TerminalExecutionContext, command: String, seconds: Long): OneShotShellResult {
        val supervisor = ShellProcessSupervisor()
        try {
            return runOneShotShell(
                supervisor, "user", command, timeoutSeconds = seconds,
                environment = terminal.linuxEnvironment, linuxRootfsPath = terminal.linuxRootfsPath,
                linuxSharedMounts = terminal.sharedMounts, maxOutputBytes = 8192,
            )
        } finally {
            supervisor.beginClosing()
            supervisor.takeRemainingProcesses().forEach(supervisor::terminateAndReap)
        }
    }

    suspend fun available(context: Context): Boolean = runInterruptible(Dispatchers.IO) {
        val terminal = TerminalExecutionContext.capture(context)
        terminal.linuxReady && terminal.linuxIdentity == "user" &&
            run(terminal, "codex --version", 15).exitCode == 0
    }

    suspend fun install(context: Context) = installMutex.withLock {
        withContext(Dispatchers.IO) {
            val terminal = TerminalExecutionContext.capture(context)
            check(terminal.linuxIdentity == "user") { "请在 Linux 环境设置中选择 PRoot，再点 Codex。" }
            val distribution = checkNotNull(terminal.linuxEnvironment.linuxDistribution)
            if (!terminal.linuxReady) {
                val result = when (distribution) {
                    LinuxDistribution.ALPINE -> AlpineEnvironmentInstaller(context).installBase()
                    LinuxDistribution.DEBIAN -> DebianEnvironmentInstaller(context).installBase()
                }
                check(terminal.linuxReady) { "安装 Linux 基础环境失败：$result" }
            }
            if (available(context)) return@withContext
            if (runInterruptible { run(terminal, "npm --version", 15) }.exitCode != 0) {
                if (!terminal.linuxCommonToolsReady) {
                    val result = when (distribution) {
                        LinuxDistribution.ALPINE -> AlpineEnvironmentInstaller(context).installTools()
                        LinuxDistribution.DEBIAN -> DebianEnvironmentInstaller(context).installTools()
                    }
                    check(terminal.linuxCommonToolsReady) { "安装 Linux 基础工具失败：$result" }
                }
                val node = LinuxPackageProfileInstaller(context, distribution, LinuxPackageProfiles.NODE)
                val result = node.install()
                check(node.isReady()) { "安装 Node.js 和 npm 失败：$result" }
            }
            val result = runInterruptible {
                run(terminal, "npm install --global --prefix /usr/local --include=optional $PACKAGE", 600)
            }
            check(result.exitCode == 0) {
                "下载 Codex CLI 失败（${result.exitCode}）：${result.stderr.decodeToString().trim().takeLast(400)}"
            }
            check(available(context)) { "Codex 已下载，但在当前 PRoot 环境运行 codex --version 失败。" }
        }
    }
}
