package io.github.mangi.eta.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.eta.agent.terminal.CodingAgentBackend
import io.github.mangi.eta.agent.terminal.CodingAgentInstaller
import io.github.mangi.eta.agent.terminal.CodingAgentModels
import io.github.mangi.eta.agent.terminal.CodingInstallProgress
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.ui.app.launchForegroundExecution
import io.github.mangi.eta.ui.app.rememberExecutionNotificationRequest
import io.github.mangi.eta.ui.components.GlassCard
import top.yukonga.miuix.kmp.glass.GlassTextField
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.pane.CodingAgentSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class CodingAgentOperation(
    val agent: CodingAgentBackend,
    val title: String,
    val progress: CodingInstallProgress = CodingInstallProgress("准备"),
    val lines: List<String> = emptyList(),
    val running: Boolean = true,
    val message: String? = null,
)

private object CodingAgentOperations {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val state = MutableStateFlow<CodingAgentOperation?>(null)
    private var job: Job? = null

    fun start(context: Context, agent: CodingAgentBackend, remove: Boolean, login: Boolean = false) {
        if (state.value?.running == true) return
        state.value = CodingAgentOperation(agent, when { login -> "登录"; remove -> "卸载"; else -> "安装" })
        val block: suspend () -> Unit = {
            try {
                if (login) {
                    val terminal = TerminalExecutionContext.capture(context)
                    val result = CodingAgentInstaller.execute(terminal, "codex login --device-auth", 900, ::log)
                    check(result.exitCode == 0) { "Codex 登录失败（退出码 ${result.exitCode}）" }
                    state.update { it?.copy(lines = emptyList()) }
                } else if (remove) {
                    CodingAgentInstaller.uninstall(context, agent, ::log)
                    if (CodingAgentSelection.current == agent.id) CodingAgentSelection.select("Eta")
                } else {
                    CodingAgentInstaller.install(context, agent, { progress ->
                        state.update { it?.copy(progress = progress) }
                    }, ::log)
                    CodingAgentSelection.select(agent.id)
                }
                finish(when { login -> "登录完成"; remove -> "已卸载"; else -> "安装完成" })
            } catch (cancelled: CancellationException) {
                finish("任务已取消")
                throw cancelled
            } catch (error: Exception) {
                finish(error.message ?: "任务失败")
            } finally {
                CodingAgentSelection.invalidate()
                scope.launch { CodingAgentSelection.refresh(context) }
            }
        }
        job = scope.launchForegroundExecution(context, onUnavailable = {}, block = block)
            ?: scope.launch { block() }
    }

    fun cancel() {
        job?.cancel()
    }

    private fun log(line: String) {
        val clean = CodingAgentInstaller.cleanLine(line)
        if (clean.isNotBlank()) state.update {
            it?.copy(lines = (it.lines + clean.take(480)).takeLast(30))
        }
    }

    private fun finish(message: String) {
        state.update { it?.copy(running = false, message = message) }
    }
}

@Composable
internal fun CodingAgentsScreen(
    onBack: () -> Unit,
    onOpenLinux: () -> Unit,
    onOpenTerminal: () -> Unit,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val requestNotifications = rememberExecutionNotificationRequest()
    val operation by CodingAgentOperations.state.collectAsState()
    val installed = CodingAgentSelection.installed
    LifecycleResumeEffect(appContext) {
        val probe = scope.launch { CodingAgentSelection.refresh(appContext) }
        onPauseOrDispose { probe.cancel() }
    }

    fun start(agent: CodingAgentBackend, remove: Boolean = false) {
        requestNotifications()
        CodingAgentOperations.start(appContext, agent, remove)
    }

    ScaffoldPage(title = "编程代理", onBack = onBack) {
        item(key = "linux") {
            GlassCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                ArrowPreference(title = "Linux 工具环境", summary = "查看当前发行版及 PRoot 状态", onClick = onOpenLinux)
            }
        }
        operation?.let { task ->
            item(key = "operation") {
                GlassCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    val progress = task.progress
                    val size = if (progress.total > 0) {
                        val done = Formatter.formatShortFileSize(context, progress.bytes)
                        val total = Formatter.formatShortFileSize(context, progress.total)
                        " · $done / $total"
                    } else ""
                    BasicComponent(
                        title = "${task.title} ${task.agent.label}",
                        summary = task.message ?: progress.stage + size,
                        endActions = {
                            if (task.running) TextButton(text = "取消", onClick = CodingAgentOperations::cancel)
                        },
                    )
                    if (task.running && progress.total > 0) {
                        val fraction = (progress.bytes.toFloat() / progress.total).coerceIn(0f, 1f)
                        Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(4.dp)
                            .background(MiuixTheme.colorScheme.surfaceVariant)) {
                            Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(MiuixTheme.colorScheme.primary))
                        }
                    }
                    if (task.title == "登录" && task.running && task.lines.any { "auth.openai.com/codex/device" in it }) {
                        TextButton(text = "打开 Codex 授权页面", onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://auth.openai.com/codex/device")))
                            }.onFailure { Toast.makeText(context, "无法打开浏览器", Toast.LENGTH_SHORT).show() }
                        })
                    }
                    if (task.lines.isNotEmpty()) SelectionContainer {
                        Text(task.lines.joinToString("\n"), Modifier.padding(16.dp), fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
        item(key = "list-title") { SmallTitle("可用代理") }
        for (agent in CodingAgentBackend.entries) {
            item(key = agent.id) {
                val version = installed[agent]
                GlassCard(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    BasicComponent(
                        title = agent.label,
                        summary = version ?: "未安装",
                        enabled = operation?.running != true,
                        onClick = { if (version == null) start(agent) else CodingAgentSelection.select(agent.id) },
                        endActions = {
                            TextButton(
                                text = if (version == null) "安装" else "重新安装",
                                enabled = operation?.running != true,
                                onClick = { start(agent) },
                            )
                        },
                    )
                    if (version != null) {
                        val model = rememberTextFieldState(CodingAgentModels.get(agent))
                        GlassTextField(
                            state = model,
                            label = "模型 ID（留空使用代理默认值）",
                            lineLimits = TextFieldLineLimits.SingleLine,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        )
                        TextButton(text = "保存模型", onClick = {
                            CodingAgentModels.save(agent, model.text.toString())
                            Toast.makeText(context, "模型已保存", Toast.LENGTH_SHORT).show()
                        })
                        if (agent == CodingAgentBackend.CODEX) {
                            TextButton(text = "设备码登录", enabled = operation?.running != true, onClick = {
                                requestNotifications()
                                CodingAgentOperations.start(appContext, agent, remove = false, login = true)
                            })
                        }
                        BasicComponent(title = "在 Linux 终端登录", summary = "打开代理自带的登录流程", onClick = {
                            val command = if (agent == CodingAgentBackend.PI) "pi" else agent.executable
                            Toast.makeText(context, "在终端运行 $command", Toast.LENGTH_LONG).show()
                            onOpenTerminal()
                        })
                        TextButton(text = "卸载", enabled = operation?.running != true, onClick = { start(agent, remove = true) })
                    }
                }
            }
        }
    }
}
