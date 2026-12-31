package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.eta.agent.terminal.CodingAgentBackend
import io.github.mangi.eta.agent.terminal.CodingAgentInstaller
import io.github.mangi.eta.agent.terminal.CodexAppServer
import io.github.mangi.eta.agent.terminal.CodexChannel
import io.github.mangi.eta.agent.terminal.CodexChannels
import io.github.mangi.eta.agent.terminal.CodexDefaults
import io.github.mangi.eta.agent.terminal.CodexWorkspace
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.terminal.objects
import io.github.mangi.eta.agent.terminal.string
import io.github.mangi.eta.ui.app.rememberExecutionNotificationRequest
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SecureTextField
import io.github.mangi.eta.ui.components.TopBarActionButton
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.pane.CodingAgentSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.icon.symbol.ExpandList
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Key
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Users
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun CodingAgentIcon(agent: CodingAgentBackend = CodingAgentBackend.CODEX, large: Boolean = false) {
    val accent = when (agent) {
        CodingAgentBackend.CODEX -> Color(0xFF495FD9)
        CodingAgentBackend.CLAUDE -> Color(0xFFBE5A3D)
        CodingAgentBackend.DSH -> Color(0xFF395CCE)
        CodingAgentBackend.AGY, CodingAgentBackend.GEMINI -> Color(0xFF2468B2)
        CodingAgentBackend.OPEN_CODE -> Color(0xFF434858)
        CodingAgentBackend.PI -> Color(0xFF8152B2)
        CodingAgentBackend.QWEN -> Color(0xFF6349BA)
    }
    Box(Modifier.size(if (large) 64.dp else 42.dp).background(accent.copy(alpha = .13f), RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center) {
        if (agent == CodingAgentBackend.CODEX) {
            Canvas(Modifier.size(if (large) 44.dp else 29.dp)) {
                val w = size.width
                val h = size.height
                val brush = Brush.verticalGradient(listOf(Color(0xFFA4A7FF), Color(0xFF395EE8)), endY = h)
                for ((x, y) in listOf(.32f to .30f, .58f to .26f, .73f to .47f, .62f to .73f, .35f to .74f, .24f to .51f)) {
                    drawCircle(brush, w * .25f, Offset(w * x, h * y))
                }
                drawLine(Color.White, Offset(w * .34f, h * .35f), Offset(w * .44f, h * .5f), w * .061f, StrokeCap.Round)
                drawLine(Color.White, Offset(w * .44f, h * .5f), Offset(w * .34f, h * .65f), w * .061f, StrokeCap.Round)
                drawLine(Color.White, Offset(w * .54f, h * .65f), Offset(w * .71f, h * .65f), w * .061f, StrokeCap.Round)
            }
        } else {
            Text(when (agent) {
                CodingAgentBackend.CLAUDE -> "✳"
                CodingAgentBackend.GEMINI, CodingAgentBackend.AGY -> "✦"
                CodingAgentBackend.PI -> "π"
                CodingAgentBackend.OPEN_CODE -> "▣"
                CodingAgentBackend.DSH -> "D"
                else -> "Q"
            }, color = accent)
        }
    }
}

@Composable
internal fun CodexSettingsIcon(kind: String) {
    val icon = when (kind) {
        "account" -> MiuixIcons.Symbol.Users
        "key" -> MiuixIcons.Symbol.Key
        "model" -> MiuixIcons.Symbol.Processor
        "extensions" -> MiuixIcons.Symbol.ExpandList
        "document" -> MiuixIcons.Symbol.Document
        "info" -> MiuixIcons.Symbol.Info
        "add" -> MiuixIcons.Symbol.Add
        else -> MiuixIcons.Symbol.Computer
    }
    Icon(rememberSymbolPainter(icon), null, Modifier.size(24.dp), tint = MiuixTheme.colorScheme.onSurfaceSecondary)
}

@Composable
internal fun CodexDetailsScreen(onBack: () -> Unit, onOpenChannels: () -> Unit, onOpenTerminal: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val store = remember(app) { CodexChannels(app) }
    val operation by CodingAgentOperations.state.collectAsState()
    val run by CodexSessions.latestRun.collectAsState()
    val notify = rememberExecutionNotificationRequest()
    var defaults by remember { mutableStateOf(store.defaults()) }
    var channel by remember { mutableStateOf(store.active()) }
    var status by remember { mutableStateOf("正在检查") }
    var path by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var modelDialog by remember { mutableStateOf(false) }
    var extension by remember { mutableStateOf<String?>(null) }
    var extensionText by remember { mutableStateOf("") }
    val version = CodingAgentSelection.installed[CodingAgentBackend.CODEX]
    val idle = operation?.running != true && run?.running != true
    val efforts = listOf("", "minimal", "low", "medium", "high", "xhigh")
    val sandboxes = listOf("workspace-write", "read-only")
    LifecycleResumeEffect(app, CodingAgentSelection.revision, operation?.successful) {
        channel = store.active()
        val probe = scope.launch {
            CodingAgentSelection.refresh(app)
            if (CodingAgentBackend.CODEX !in CodingAgentSelection.installed) {
                status = "CLI 未安装"
                path = ""
                return@launch
            }
            try {
                val terminal = withContext(Dispatchers.IO) { TerminalExecutionContext.capture(app) }
                val login = CodingAgentInstaller.execute(terminal, "${CodexWorkspace.HOME} codex login status", 15)
                status = if (login.exitCode == 0) "官方账号可用" else "尚未登录官方账号"
                path = CodingAgentInstaller.execute(terminal, "command -v codex", 8).output.lineSequence()
                    .firstOrNull { it.startsWith("/") }.orEmpty()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = "无法读取 CLI 状态"
            }
        }
        onPauseOrDispose { probe.cancel() }
    }

    fun update(value: CodexDefaults) {
        try {
            store.saveDefaults(value)
            defaults = value
        } catch (failure: Exception) {
            error = failure.message ?: "无法保存默认值"
        }
    }

    fun showExtension(section: String) {
        extension = section
        extensionText = "正在读取…"
        scope.launch {
            try {
                extensionText = withContext(Dispatchers.IO) {
                    val terminal = TerminalExecutionContext.capture(app)
                    if (section == "指令文件" || section == "子代理") {
                        val command = if (section == "指令文件")
                            """for f in "${'$'}CODEX_HOME/AGENTS.override.md" "${'$'}CODEX_HOME/AGENTS.md" /workspace/AGENTS.md; do [ ! -f "${'$'}f" ] || printf '%s\n' "${'$'}f"; done; true"""
                        else """for f in "${'$'}CODEX_HOME"/agents/*.toml /workspace/.codex/agents/*.toml; do [ ! -f "${'$'}f" ] || printf '%s\n' "${'$'}f"; done; true"""
                        return@withContext CodingAgentInstaller.execute(terminal, "${CodexWorkspace.HOME} $command", 10)
                            .output.trim().ifBlank { "未发现文件。项目内的配置会在打开相应目录时由 Codex 加载。" }
                    }
                    CodexAppServer(terminal).use { server ->
                        if (section == "MCP 服务器") {
                            server.call("mcpServerStatus/list", JSONObject().put("limit", 30), 20)
                                .optJSONArray("data").objects().joinToString("\n") { it.string("name") }.ifBlank { "尚无 MCP 服务器。" }
                        } else {
                            val result = server.call("skills/list", JSONObject().put("cwds", JSONArray().put(terminal.linuxWorkspacePath)))
                            result.optJSONArray("data").objects().flatMap { it.optJSONArray("skills").objects() }
                                .joinToString("\n") { it.string("name") }.ifBlank { "尚无技能。" }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                extensionText = failure.message ?: "无法读取扩展"
            }
        }
    }

    fun manage(remove: Boolean = false, login: Boolean = false, logout: Boolean = false) {
        notify()
        CodingAgentOperations.start(app, CodingAgentBackend.CODEX, remove, login, logout)
    }

    ScaffoldPage(title = "Codex", onBack = onBack, actions = {
        TopBarActionButton(MiuixIcons.Symbol.Refresh, "刷新 Codex 状态", CodingAgentSelection::invalidate)
    }) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CodingAgentIcon(large = true)
                Column(Modifier.weight(1f)) {
                    Text("Codex", style = MiuixTheme.textStyles.title2)
                    Text(if (version == null) "未安装" else "● 可用 · ${version.removePrefix("codex-cli ")}",
                        color = if (version == null) MiuixTheme.colorScheme.onSurfaceSecondary else Color(0xFF328257))
                }
                if (run?.running == true) Text("运行中", color = MiuixTheme.colorScheme.primary)
            }
        }
        item(key = "account") {
            SmallTitle("账号与登录")
            CodingCard {
                BasicComponent(title = "登录", summary = channel?.let { "使用 ${it.name} 渠道" } ?: status,
                    startAction = { CodexSettingsIcon("account") },
                    endActions = {
                        TextButton("设备码登录", enabled = version != null && idle, onClick = { manage(login = true) })
                    })
                if (status == "官方账号可用") TextButton("退出官方账号", enabled = idle, onClick = { manage(logout = true) })
                ArrowPreference(title = "模型渠道", summary = channel?.let { "${it.name} · ${it.model}" } ?: "官方登录",
                    onClick = onOpenChannels, startAction = { CodexSettingsIcon("key") })
            }
        }
        item(key = "defaults") {
            SmallTitle("新对话默认值")
            CodingCard {
                ArrowPreference(title = "模型", summary = channel?.model ?: defaults.model.ifBlank { "默认" },
                    onClick = { if (channel == null) modelDialog = true else onOpenChannels() },
                    startAction = { CodexSettingsIcon("model") })
                GlassDropdownPreference(title = "思考深度", items = listOf("默认", "最低", "低", "中", "高", "最高"),
                    selectedIndex = efforts.indexOf(defaults.effort).coerceAtLeast(0),
                    onSelectedIndexChange = { update(defaults.copy(effort = efforts[it])) }, backdrop = currentGlassOverlayBackdrop())
                GlassDropdownPreference(title = "权限模式", items = listOf("项目目录可写", "只读"),
                    selectedIndex = sandboxes.indexOf(defaults.sandbox).coerceAtLeast(0),
                    onSelectedIndexChange = { update(defaults.copy(sandbox = sandboxes[it])) }, backdrop = currentGlassOverlayBackdrop())
            }
            CodexNote("模型用于新会话。思考深度、权限和渠道在下一轮启动 Codex 时应用。")
        }
        item(key = "extensions") {
            SmallTitle("扩展与指令")
            CodingCard {
                listOf("MCP 服务器", "技能", "子代理", "指令文件").forEach { title ->
                    ArrowPreference(title = title, enabled = version != null, onClick = { showExtension(title) },
                        startAction = { CodexSettingsIcon(if (title == "指令文件") "document" else "extensions") })
                }
            }
        }
        item(key = "cli") {
            CodingCard { BasicComponent(title = "版本", summary = version ?: "未安装", startAction = { CodexSettingsIcon("info") }) }
            SmallTitle("CLI 与路径")
            CodingCard {
                ArrowPreference(title = "CLI 路径", summary = path.ifBlank { "安装后可用" },
                    onClick = onOpenTerminal, startAction = { CodexSettingsIcon("cli") })
                Row(Modifier.padding(horizontal = 12.dp)) {
                    TextButton(if (version == null) "安装 Codex" else "重新安装", enabled = idle, onClick = { manage() })
                    if (version != null) TextButton("卸载 CLI", enabled = idle, onClick = { manage(remove = true) })
                }
            }
        }
        operation?.takeIf { it.agent == CodingAgentBackend.CODEX }?.let { item(key = "operation") { CodingOperationCard(it) } }
        error?.let { item { CodexNote(it) } }
    }

    if (modelDialog) {
        val field = rememberTextFieldState(defaults.model)
        GlassDialog(show = true, backdrop = currentGlassOverlayBackdrop(), title = "默认模型 ID", onDismissRequest = { modelDialog = false }) {
            ChannelField(field, "留空使用 Codex 默认值")
            TextButton("保存", onClick = { update(defaults.copy(model = field.text.toString())); modelDialog = false })
        }
    }
    extension?.let { title ->
        GlassDialog(show = true, backdrop = currentGlassOverlayBackdrop(), title = title, onDismissRequest = { extension = null }) {
            SelectionContainer { Text(extensionText.take(2800), Modifier.padding(12.dp)) }
            TextButton("在终端管理", onClick = { extension = null; onOpenTerminal() })
        }
    }
}

@Composable
internal fun CodexChannelsScreen(onBack: () -> Unit, onEdit: (String?) -> Unit) {
    val app = LocalContext.current.applicationContext
    val store = remember(app) { CodexChannels(app) }
    val notify = rememberExecutionNotificationRequest()
    val operation by CodingAgentOperations.state.collectAsState()
    val run by CodexSessions.latestRun.collectAsState()
    var channels by remember { mutableStateOf(store.list()) }
    var active by remember { mutableStateOf(store.activeId()) }
    var deleting by remember { mutableStateOf<CodexChannel?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val installed = CodingAgentBackend.CODEX in CodingAgentSelection.installed
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(app) {
        channels = store.list()
        active = store.activeId()
        val probe = scope.launch { CodingAgentSelection.refresh(app) }
        onPauseOrDispose { probe.cancel() }
    }
    fun select(id: String?) {
        try { store.select(id); active = id; error = null }
        catch (failure: Exception) { error = failure.message ?: "切换失败" }
    }
    ScaffoldPage(title = "Codex 的模型渠道", onBack = onBack) {
        item { CodexNote("选中官方登录或一个 API Key 渠道。切换后，下一轮消息使用新的渠道。") }
        item {
            SmallTitle("官方登录")
            CodingCard {
                BasicComponent(title = "官方登录（OAuth）", summary = "使用 ChatGPT 账号或订阅",
                    onClick = { select(null) }, startAction = { CodingAgentIcon() },
                    endActions = {
                        TextButton("登录", enabled = installed && operation?.running != true && run?.running != true, onClick = {
                            notify()
                            CodingAgentOperations.start(app, CodingAgentBackend.CODEX, remove = false, login = true)
                        })
                        ChannelMark(active == null)
                    })
            }
        }
        operation?.takeIf { it.agent == CodingAgentBackend.CODEX && it.title == "登录" }?.let {
            item(key = "login_status") { CodingOperationCard(it) }
        }
        item {
            SmallTitle("自定义与第三方渠道")
            CodingCard {
                for (channel in channels) {
                    BasicComponent(title = channel.name,
                        summary = listOf(channel.host, channel.model, "Responses", channel.note).filter { it.isNotBlank() }.joinToString(" · "),
                        onClick = { select(channel.id) },
                        endActions = {
                            TextButton("编辑", onClick = { onEdit(channel.id) })
                            TextButton("删除", onClick = { deleting = channel })
                            ChannelMark(active == channel.id)
                        })
                }
                ArrowPreference(title = "添加渠道", onClick = { onEdit(null) }, startAction = { CodexSettingsIcon("add") })
            }
        }
        error?.let { item { CodexNote(it) } }
    }
    deleting?.let { channel ->
        GlassDialog(show = true, backdrop = currentGlassOverlayBackdrop(), title = "删除 ${channel.name}？",
            onDismissRequest = { deleting = null }) {
            Text("这会删除渠道和保存的 API Key。", Modifier.padding(12.dp))
            Row {
                TextButton("取消", onClick = { deleting = null })
                TextButton("删除", onClick = {
                    try { store.delete(channel.id); channels = store.list(); active = store.activeId() }
                    catch (failure: Exception) { error = failure.message ?: "删除失败" }
                    deleting = null
                })
            }
        }
    }
}

@Composable
private fun ChannelMark(selected: Boolean) {
    Text(if (selected) "✓" else "○", Modifier.padding(horizontal = 8.dp),
        color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceSecondary)
}

@Composable
internal fun CodexChannelEditorScreen(id: String?, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val store = remember(app) { CodexChannels(app) }
    val existing = remember(id) { store.list().firstOrNull { it.id == id } }
    val scope = rememberCoroutineScope()
    val name = rememberTextFieldState(existing?.name.orEmpty())
    val note = rememberTextFieldState(existing?.note.orEmpty())
    val url = rememberTextFieldState(existing?.endpoint.orEmpty())
    val model = rememberTextFieldState(existing?.model.orEmpty())
    // Never place the key in saved instance state.
    val key = remember { TextFieldState() }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var preset by remember { mutableStateOf("自定义") }
    ScaffoldPage(title = if (existing == null) "添加渠道" else "编辑渠道", onBack = onBack) {
        item {
            SmallTitle("基本信息")
            CodingCard {
                Text("快速预设", Modifier.padding(start = 16.dp, top = 12.dp))
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("OpenAI", "OpenRouter", "自定义").forEach { label ->
                        ChoiceChip(label, preset == label, onClick = {
                            preset = label
                            name.setTextAndPlaceCursorAtEnd(if (label == "自定义") "" else label)
                            url.setTextAndPlaceCursorAtEnd(when (label) {
                                "OpenAI" -> "https://api.openai.com/v1"
                                "OpenRouter" -> "https://openrouter.ai/api/v1"
                                else -> ""
                            })
                        })
                    }
                }
                ChannelField(name, "名称")
                ChannelField(note, "备注（可选）")
            }
        }
        item {
            SmallTitle("接口地址")
            CodingCard {
                ChannelField(url, "OpenAI Responses 基础地址")
                CodexNote("填写支持 Responses API 的 HTTPS 地址，例如 https://api.openai.com/v1。")
            }
        }
        item {
            SmallTitle("凭据与模型")
            CodingCard {
                SecureTextField(key, if (existing == null) "API Key" else "API Key（留空保留）",
                    Modifier.padding(12.dp))
                ChannelField(model, "模型 ID")
            }
        }
        error?.let { item { CodexNote(it) } }
        item {
            TextButton("保存", modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                enabled = !busy && name.text.isNotBlank() && url.text.isNotBlank() && model.text.isNotBlank(), onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val args = listOf(name, url, model, note, key).map { it.text.toString() }
                            withContext(Dispatchers.IO) { store.save(existing, args[0], args[1], args[2], args[3], args[4]) }
                            onBack()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "保存失败"
                        } finally {
                            busy = false
                        }
                    }
                })
        }
    }
}

@Composable
private fun ChannelField(state: TextFieldState, label: String) {
    GlassTextField(state = state, label = label, lineLimits = TextFieldLineLimits.SingleLine,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp))
}
