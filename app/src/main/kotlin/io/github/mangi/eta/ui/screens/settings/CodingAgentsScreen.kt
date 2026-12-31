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
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.eta.agent.terminal.CodingAgentAuth
import io.github.mangi.eta.agent.terminal.CodingAgentBackend
import io.github.mangi.eta.agent.terminal.CodingAgentInstaller
import io.github.mangi.eta.agent.terminal.CodexWorkspace
import io.github.mangi.eta.agent.terminal.CodexChannels
import io.github.mangi.eta.agent.terminal.CodingInstallProgress
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.ui.app.launchForegroundExecution
import io.github.mangi.eta.ui.app.rememberExecutionNotificationRequest
import io.github.mangi.eta.ui.components.GlassCard
import top.yukonga.miuix.kmp.glass.GlassTextField
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.pane.CodingAgentSelection
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class CodingAgentOperation(
    val agent: CodingAgentBackend,
    val title: String,
    val progress: CodingInstallProgress = CodingInstallProgress("准备"),
    val lines: List<String> = emptyList(),
    val running: Boolean = true,
    val successful: Boolean = false,
    val message: String? = null,
    val authUrl: String? = null,
    val deviceCode: String? = null,
    val canSubmitCode: Boolean = false,
)

internal object CodingAgentOperations {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val state = MutableStateFlow<CodingAgentOperation?>(null)
    private var job: Job? = null
    private val loginInput = AtomicReference<OutputStream?>()

    fun submitCode(value: String) {
        val code = value.trim()
        if (!CodingAgentAuth.validCode(code)) return
        val input = loginInput.getAndSet(null) ?: return
        state.update { it?.copy(canSubmitCode = false) }
        scope.launch(Dispatchers.IO) {
            runCatching {
                input.use {
                    it.write("$code\n".encodeToByteArray())
                    it.flush()
                }
            }
        }
    }

    fun start(context: Context, agent: CodingAgentBackend, remove: Boolean, login: Boolean = false, logout: Boolean = false) {
        if (state.value?.running == true) return
        val title = when { login -> "登录"; logout -> "退出登录"; remove -> "卸载"; else -> "安装" }
        state.value = CodingAgentOperation(agent, title)
        val block: suspend () -> Unit = {
            try {
                if (login || logout) {
                    val auth = checkNotNull(CodingAgentAuth.forBackend(agent))
                    val terminal = TerminalExecutionContext.capture(context)
                    check(terminal.linuxReady && terminal.linuxIdentity == "user") { "当前 PRoot 环境不可用" }
                    state.update { it?.copy(progress = CodingInstallProgress(if (logout) "正在退出登录" else "正在启动授权")) }
                    var expectDeviceCode = false
                    val authCommand = if (logout) checkNotNull(auth.logoutCommand) else auth.loginCommand
                    val command = if (agent == CodingAgentBackend.CODEX) "${CodexWorkspace.PREPARE_HOME} $authCommand" else authCommand
                    val result = CodingAgentInstaller.execute(
                        terminal, command,
                        if (logout) 30 else 900,
                        onInputReady = if (login && auth.requiresInput) ({ input -> loginInput.set(input) }) else null,
                    ) { line ->
                        if (login) {
                            val clean = CodingAgentInstaller.cleanLine(line)
                            val url = auth.authorizeUrl(clean)
                            val deviceCode = clean.takeIf {
                                expectDeviceCode && it.matches(Regex("[A-Za-z0-9-]{4,128}"))
                            }
                            expectDeviceCode = auth == CodingAgentAuth.CODEX && "one-time code" in clean.lowercase()
                            state.update { current ->
                                if (current?.running != true || current.title != title || current.agent != agent) current
                                else current.copy(
                                    authUrl = current.authUrl ?: url,
                                    deviceCode = current.deviceCode ?: deviceCode,
                                    canSubmitCode = if (current.authUrl == null && url != null) auth.requiresInput else current.canSubmitCode,
                                )
                            }
                        }
                    }
                    check(result.exitCode == 0) {
                        val detail = when (result.exitCode) {
                            -1 -> "无法启动 CLI"
                            -2 -> "操作超时"
                            else -> "退出码 ${result.exitCode}，可在 Linux 终端查看详情"
                        }
                        "${agent.label} ${title}失败（$detail）"
                    }
                } else if (remove) {
                    CodingAgentInstaller.uninstall(context, agent, ::log)
                } else {
                    CodingAgentInstaller.install(context, agent, { progress ->
                        state.update { it?.copy(progress = progress) }
                    }, ::log)
                }
                finish(when { login -> "登录完成"; logout -> "已退出登录"; remove -> "已卸载"; else -> "安装完成" }, successful = true)
            } catch (cancelled: CancellationException) {
                finish("任务已取消")
                throw cancelled
            } catch (error: Exception) {
                finish(error.message ?: "任务失败")
            } finally {
                loginInput.set(null)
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

    private fun finish(message: String, successful: Boolean = false) {
        state.update { it?.copy(running = false, successful = successful, message = message, authUrl = null, deviceCode = null, canSubmitCode = false) }
    }
}

@Composable
internal fun CodingAgentsScreen(
    onBack: () -> Unit,
    onOpenLinux: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenCodex: () -> Unit,
    onOpenChannels: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val requestNotifications = rememberExecutionNotificationRequest()
    val operation by CodingAgentOperations.state.collectAsState()
    val installed = CodingAgentSelection.installed
    val run by CodexSessions.latestRun.collectAsState()
    val channels = remember(context) { CodexChannels(context) }
    var channelNames by remember { mutableStateOf("") }
    LifecycleResumeEffect(context, CodingAgentSelection.revision) {
        channelNames = channels.list().joinToString("、") { it.name }
        val probe = scope.launch { CodingAgentSelection.refresh(context) }
        onPauseOrDispose { probe.cancel() }
    }
    fun install(agent: CodingAgentBackend) {
        requestNotifications()
        CodingAgentOperations.start(context, agent, remove = false)
    }
    ScaffoldPage(title = "编程代理", onBack = onBack, actions = {
        TextButton("刷新", onClick = CodingAgentSelection::invalidate)
    }) {
        run?.takeIf { it.running }?.let { active ->
            item(key = "running") {
                SmallTitle("正在运行")
                CodingCard {
                    BasicComponent(title = active.thread?.title ?: "新会话", summary = "Codex · ${active.cwd}",
                        startAction = { CodingAgentIcon() },
                        endActions = { TextButton("停止", onClick = CodexSessions::stop) })
                }
            }
        }
        item(key = "environment") {
            CodingCard {
                ArrowPreference(title = "模型渠道", summary = channelNames.ifBlank { "官方登录与自定义 API Key" },
                    onClick = onOpenChannels, startAction = { CodexSettingsIcon("key") })
                ArrowPreference(title = "Linux 工具环境", summary = "发行版与 PRoot", onClick = onOpenLinux,
                    startAction = { CodexSettingsIcon("cli") })
            }
        }
        operation?.let { task -> item(key = "operation") { CodingOperationCard(task) } }
        item(key = "agents") {
            SmallTitle("编程代理")
            CodingCard {
                for (agent in listOf(CodingAgentBackend.DSH, CodingAgentBackend.CLAUDE, CodingAgentBackend.CODEX, CodingAgentBackend.AGY)) {
                    val version = installed[agent]
                    val open: () -> Unit = when {
                        version == null -> { { install(agent) } }
                        agent == CodingAgentBackend.CODEX -> onOpenCodex
                        else -> onOpenTerminal
                    }
                    ArrowPreference(
                        title = agent.label,
                        summary = version ?: "未安装 · 点击安装",
                        enabled = operation?.running != true && run?.running != true,
                        onClick = open,
                        startAction = { CodingAgentIcon(agent) },
                    )
                }
            }
        }
        item(key = "more") {
            SmallTitle("更多 Agent")
            CodingCard {
                for (agent in listOf(CodingAgentBackend.OPEN_CODE, CodingAgentBackend.GEMINI, CodingAgentBackend.PI, CodingAgentBackend.QWEN)) {
                    val version = installed[agent]
                    ArrowPreference(title = agent.label, summary = version ?: "未安装 · 点击安装",
                        enabled = operation?.running != true && run?.running != true,
                        onClick = { if (version == null) install(agent) else onOpenTerminal() },
                        startAction = { CodingAgentIcon(agent) })
                }
            }
        }
    }
}

@Composable
internal fun CodingOperationCard(task: CodingAgentOperation) {
    val context = LocalContext.current
    GlassCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        val progress = task.progress
        val size = if (progress.total > 0) {
            val done = Formatter.formatShortFileSize(context, progress.bytes)
            val total = Formatter.formatShortFileSize(context, progress.total)
            val percent = (progress.bytes * 100 / progress.total).coerceIn(0, 100)
            " · $done / $total · $percent%"
        } else if (progress.bytes > 0) {
            " · 已下载 ${Formatter.formatShortFileSize(context, progress.bytes)}"
        } else ""
        BasicComponent(
            title = "${task.title} ${task.agent.label}",
            summary = task.message ?: progress.stage + size,
            endActions = {
                if (task.running) {
                    if (progress.total <= 0) InfiniteProgressIndicator(size = 18.dp)
                    TextButton(text = "取消", onClick = CodingAgentOperations::cancel)
                }
            },
        )
        if (task.running && progress.total > 0) {
            val fraction = (progress.bytes.toFloat() / progress.total).coerceIn(0f, 1f)
            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(4.dp)
                .background(MiuixTheme.colorScheme.surfaceVariant)) {
                Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(MiuixTheme.colorScheme.primary))
            }
        }
        task.authUrl?.let { url ->
            TextButton(text = "打开 ${task.agent.label} 授权页面", onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.onFailure { Toast.makeText(context, "无法打开浏览器", Toast.LENGTH_SHORT).show() }
            })
        }
        task.deviceCode?.let { code ->
            SelectionContainer { Text(code, Modifier.padding(16.dp), fontFamily = FontFamily.Monospace) }
        }
        if (task.canSubmitCode) {
            val code = remember(task.agent, task.authUrl) { TextFieldState() }
            GlassTextField(
                state = code,
                label = "粘贴授权码或回调链接",
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            TextButton(
                text = "提交授权码",
                enabled = CodingAgentAuth.validCode(code.text.toString().trim()),
                onClick = { CodingAgentOperations.submitCode(code.text.toString()) },
            )
        }
        var overrideExpanded by remember(task.agent, task.title, task.successful) { mutableStateOf<Boolean?>(null) }
        val expanded = overrideExpanded ?: !task.successful
        if (task.lines.isNotEmpty()) {
            TextButton(text = if (expanded) "折叠日志" else "查看日志", onClick = { overrideExpanded = !expanded })
            if (expanded) SelectionContainer {
                Text(task.lines.joinToString("\n"), Modifier.padding(16.dp), fontFamily = FontFamily.Monospace)
            }
        }
    }
}
