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
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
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
import io.github.mangi.eta.agent.terminal.CodingAcpModel
import io.github.mangi.eta.agent.terminal.CodingAgentAuth
import io.github.mangi.eta.agent.terminal.CodingAgentBackend
import io.github.mangi.eta.agent.terminal.CodingAgentInstaller
import io.github.mangi.eta.agent.terminal.CodingAgentModels
import io.github.mangi.eta.agent.terminal.CodingInstallProgress
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.ui.app.launchForegroundExecution
import io.github.mangi.eta.ui.app.rememberExecutionNotificationRequest
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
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

private data class CodingAgentOperation(
    val agent: CodingAgentBackend,
    val title: String,
    val progress: CodingInstallProgress = CodingInstallProgress("准备"),
    val lines: List<String> = emptyList(),
    val running: Boolean = true,
    val message: String? = null,
    val authUrl: String? = null,
    val deviceCode: String? = null,
    val canSubmitCode: Boolean = false,
)

private object CodingAgentOperations {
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
                    val result = CodingAgentInstaller.execute(
                        terminal, if (logout) checkNotNull(auth.logoutCommand) else auth.loginCommand,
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
                    if (CodingAgentSelection.current == agent.id) CodingAgentSelection.select("Eta")
                } else {
                    CodingAgentInstaller.install(context, agent, { progress ->
                        state.update { it?.copy(progress = progress) }
                    }, ::log)
                    CodingAgentSelection.select(agent.id)
                }
                finish(when { login -> "登录完成"; logout -> "已退出登录"; remove -> "已卸载"; else -> "安装完成" })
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

    private fun finish(message: String) {
        state.update { it?.copy(running = false, message = message, authUrl = null, deviceCode = null, canSubmitCode = false) }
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
    var availableModels by remember { mutableStateOf(emptyMap<CodingAgentBackend, List<CodingAcpModel>>()) }
    LifecycleResumeEffect(appContext, CodingAgentSelection.revision) {
        val rootfs = TerminalExecutionContext.capture(appContext).linuxRootfsPath
        availableModels = CodingAgentBackend.entries.associateWith { CodingAgentModels.options(it, rootfs) }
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
                        val options = availableModels[agent].orEmpty()
                        if (options.isNotEmpty()) {
                            GlassDropdownPreference(
                                title = "代理提供的模型",
                                summary = "从最近一次连接读取",
                                items = listOf("默认或手动填写") + options.map { it.name },
                                selectedIndex = options.indexOfFirst { it.id == model.text.toString() } + 1,
                                onSelectedIndexChange = { index ->
                                    model.setTextAndPlaceCursorAtEnd(options.getOrNull(index - 1)?.id.orEmpty())
                                },
                                backdrop = currentGlassOverlayBackdrop(),
                            )
                        }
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
                        CodingAgentAuth.forBackend(agent)?.let { auth ->
                            TextButton(
                                text = if (auth.requiresInput) "浏览器登录" else "设备码登录",
                                enabled = operation?.running != true,
                                onClick = {
                                    requestNotifications()
                                    CodingAgentOperations.start(appContext, agent, remove = false, login = true)
                                },
                            )
                            if (auth.logoutCommand != null) {
                                TextButton(text = "退出登录", enabled = operation?.running != true, onClick = {
                                    CodingAgentOperations.start(appContext, agent, remove = false, logout = true)
                                })
                            }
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
