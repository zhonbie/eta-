package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.terminal.CodexAppServer
import io.github.mangi.eta.agent.terminal.CodexChannel
import io.github.mangi.eta.agent.terminal.CodexChannelProtocol
import io.github.mangi.eta.agent.terminal.CodexChannels
import io.github.mangi.eta.agent.terminal.CodexCliInstaller
import io.github.mangi.eta.agent.terminal.CodexDefaults
import io.github.mangi.eta.agent.terminal.CodexWorkspace
import io.github.mangi.eta.agent.terminal.CodingAgentBackend
import io.github.mangi.eta.agent.terminal.CodingAgentInstaller
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.terminal.codexObjects
import io.github.mangi.eta.agent.terminal.string
import io.github.mangi.eta.data.model.AnthropicProviderSetting
import io.github.mangi.eta.data.model.ApiProtocol
import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.data.model.GeminiProviderSetting
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.repository.catalog.RemoteModelFetcher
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
        "account" -> MiuixIcons.Symbol.Info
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
    var latestVersion by remember { mutableStateOf<String?>(null) }
    var checkingVersion by remember { mutableStateOf(false) }
    var versionCheckFailed by remember { mutableStateOf(false) }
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
                val login = CodingAgentInstaller.execute(terminal, "${CodexWorkspace.PREPARE_HOME} codex login status", 15)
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
                        return@withContext CodingAgentInstaller.execute(terminal, "${CodexWorkspace.PREPARE_HOME} $command", 10)
                            .output.trim().ifBlank { "未发现文件。项目内的配置会在打开相应目录时由 Codex 加载。" }
                    }
                    CodexAppServer(terminal).use { server ->
                        if (section == "MCP 服务器") {
                            server.call("mcpServerStatus/list", JSONObject().put("limit", 30), 20)
                                .optJSONArray("data").codexObjects().joinToString("\n") { it.string("name") }.ifBlank { "尚无 MCP 服务器。" }
                        } else {
                            val result = server.call("skills/list", JSONObject().put("cwds", JSONArray().put(terminal.linuxWorkspacePath)))
                            result.optJSONArray("data").codexObjects().flatMap { it.optJSONArray("skills").codexObjects() }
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

    fun checkVersion() {
        checkingVersion = true
        versionCheckFailed = false
        scope.launch {
            try {
                CodingAgentSelection.refresh(app)
                latestVersion = CodexCliInstaller.latestVersion()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                latestVersion = null
                versionCheckFailed = true
            } finally {
                checkingVersion = false
            }
        }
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
                val activeChannel = channel
                if (activeChannel != null && activeChannel.models.size > 1) {
                    GlassDropdownPreference(title = "模型", items = activeChannel.models,
                        selectedIndex = activeChannel.models.indexOf(activeChannel.model).coerceAtLeast(0),
                        onSelectedIndexChange = { index ->
                            try {
                                store.selectModel(activeChannel.id, activeChannel.models[index])
                                channel = store.active()
                                error = null
                            } catch (failure: Exception) {
                                error = failure.message ?: "无法切换模型。"
                            }
                        }, backdrop = currentGlassOverlayBackdrop())
                } else {
                    ArrowPreference(title = "模型", summary = activeChannel?.model ?: defaults.model.ifBlank { "默认" },
                        onClick = { if (activeChannel == null) modelDialog = true else onOpenChannels() },
                        startAction = { CodexSettingsIcon("model") })
                }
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
            SmallTitle("CLI 与路径")
            CodingCard {
                BasicComponent(title = "当前 CLI 版本", summary = version ?: "未安装",
                    startAction = { CodexSettingsIcon("info") })
                BasicComponent(title = "Eta 安装包版本", summary = CodexCliInstaller.VERSION)
                ArrowPreference(title = "检查 Codex 版本", enabled = !checkingVersion && idle, onClick = ::checkVersion,
                    summary = when {
                        checkingVersion -> "正在检查…"
                        versionCheckFailed -> "无法查询官方版本，请重试。"
                        latestVersion != null -> "npm 官方最新版本 · $latestVersion"
                        else -> null
                    })
                ArrowPreference(title = "CLI 路径", summary = path.ifBlank { "安装后可用" },
                    onClick = onOpenTerminal, startAction = { CodexSettingsIcon("cli") })
                Row(Modifier.padding(horizontal = 12.dp)) {
                    val installedVersion = version?.removePrefix("codex-cli ")
                    val installLabel = when {
                        installedVersion == null -> "安装 Codex"
                        installedVersion == CodexCliInstaller.VERSION -> "重新安装"
                        else -> "安装 ${CodexCliInstaller.VERSION}"
                    }
                    TextButton(installLabel, enabled = idle, onClick = { manage() })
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
                        summary = listOf(channel.host, channel.model,
                            if (channel.models.size > 1) "${channel.models.size} 个模型" else "",
                            channel.addresses.keys.joinToString(" / ") { it.label },
                            channel.note, if (channel.supportsCodex) "" else "需要 Responses 地址才能用于 Codex")
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        onClick = { if (channel.supportsCodex) select(channel.id) else onEdit(channel.id) },
                        endActions = {
                            TextButton("编辑", onClick = { onEdit(channel.id) })
                            TextButton("删除", onClick = { deleting = channel })
                            ChannelMark(active == channel.id)
                        })
                    if (active == channel.id && channel.models.size > 1) {
                        GlassDropdownPreference(title = "使用模型", items = channel.models,
                            selectedIndex = channel.models.indexOf(channel.model).coerceAtLeast(0),
                            onSelectedIndexChange = { index ->
                                try {
                                    store.selectModel(channel.id, channel.models[index])
                                    channels = store.list()
                                    error = null
                                } catch (failure: Exception) {
                                    error = failure.message ?: "无法切换模型。"
                                }
                            }, backdrop = currentGlassOverlayBackdrop())
                    }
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

private data class CodexChannelPreset(
    val name: String,
    val providerId: String? = null,
    val protocols: List<CodexChannelProtocol> = listOf(CodexChannelProtocol.RESPONSES),
    val model: String = "",
) {
    fun addresses(): Map<CodexChannelProtocol, String> {
        val provider = providerId?.let(BuiltinProviders::providerById)
        return protocols.associateWith { protocol ->
            if (provider == null) "" else BuiltinProviders.switchBaseUrlForProtocol(
                provider.id, provider.baseUrl, protocol.apiProtocol,
            )
        }
    }
}

private val CodexChannelProtocol.apiProtocol: ApiProtocol
    get() = when (this) {
        CodexChannelProtocol.RESPONSES -> ApiProtocol.OPENAI_RESPONSES
        CodexChannelProtocol.CHAT_COMPLETIONS -> ApiProtocol.OPENAI_CHAT_COMPLETIONS
        CodexChannelProtocol.ANTHROPIC -> ApiProtocol.ANTHROPIC_MESSAGES
        CodexChannelProtocol.GEMINI -> ApiProtocol.GEMINI_GENERATE_CONTENT
    }

private val codexChannelPresets = listOf(
    CodexChannelPreset("DeepSeek", BuiltinProviders.DEEPSEEK_ID,
        listOf(CodexChannelProtocol.ANTHROPIC, CodexChannelProtocol.CHAT_COMPLETIONS), "deepseek-chat"),
    CodexChannelPreset("Anthropic", BuiltinProviders.ANTHROPIC_ID, listOf(CodexChannelProtocol.ANTHROPIC), "claude-sonnet-4-6"),
    CodexChannelPreset("OpenAI", BuiltinProviders.OPENAI_ID, model = "gpt-5.4"),
    CodexChannelPreset("Gemini", BuiltinProviders.GEMINI_ID, listOf(CodexChannelProtocol.GEMINI), "gemini-2.5-flash"),
    CodexChannelPreset("OpenRouter", BuiltinProviders.OPENROUTER_ID, model = "openai/gpt-5.4"),
    CodexChannelPreset("Kimi", BuiltinProviders.KIMI_ID,
        listOf(CodexChannelProtocol.ANTHROPIC, CodexChannelProtocol.CHAT_COMPLETIONS), "kimi-k2.5"),
    CodexChannelPreset("智谱 GLM", BuiltinProviders.ZHIPU_ID,
        listOf(CodexChannelProtocol.RESPONSES, CodexChannelProtocol.ANTHROPIC), "glm-5"),
    CodexChannelPreset("硅基流动", BuiltinProviders.SILICONFLOW_ID,
        listOf(CodexChannelProtocol.ANTHROPIC, CodexChannelProtocol.CHAT_COMPLETIONS), "deepseek-ai/DeepSeek-V3"),
    CodexChannelPreset("自定义"),
)

private data class CodexHeaderDraft(val name: String, val value: String)

private val codexCatalogClient by lazy {
    AgentHttpClient.client.newBuilder().followRedirects(false).followSslRedirects(false).build()
}

private suspend fun fetchCodexChannelModels(
    protocol: CodexChannelProtocol,
    address: String,
    secret: String,
    providerId: String?,
    modelCatalogUrl: String = "",
    authMode: String = io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.API_KEY,
    authHeaderName: String = "x-api-key",
    customHeaders: List<CustomHeader> = emptyList(),
): List<Model> {
    val id = providerId ?: "codex-channel-catalog"
    val requestHeaders = if (
        authMode == io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.API_KEY_HEADER && secret.isNotBlank()
    ) customHeaders + CustomHeader(authHeaderName, secret) else customHeaders
    val providerApiKey = secret.takeIf {
        authMode == io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.API_KEY
    }.orEmpty()
    val provider = when (protocol) {
        CodexChannelProtocol.ANTHROPIC -> AnthropicProviderSetting(
            id, protocol.label, address, apiKey = providerApiKey, isBuiltIn = providerId != null,
            customHeaders = requestHeaders,
        )
        CodexChannelProtocol.GEMINI -> GeminiProviderSetting(id, protocol.label, address, apiKey = providerApiKey,
            customHeaders = requestHeaders,
        )
        CodexChannelProtocol.RESPONSES, CodexChannelProtocol.CHAT_COMPLETIONS ->
            OpenAiCompatibleProviderSetting(id, protocol.label, address, apiKey = providerApiKey,
                endpointMode = if (protocol == CodexChannelProtocol.RESPONSES) OpenAiEndpointMode.RESPONSES
                else OpenAiEndpointMode.CHAT_COMPLETIONS, modelCatalogUrl = modelCatalogUrl,
                customHeaders = requestHeaders,
            )
    }
    return RemoteModelFetcher.fetchCatalog(provider, codexCatalogClient).getOrThrow().models
        .distinctBy { it.modelId }.sortedBy { it.modelId }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexChannelEditorScreen(id: String?, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val store = remember(app) { CodexChannels(app) }
    val existing = remember(id) { store.list().firstOrNull { it.id == id } }
    val scope = rememberCoroutineScope()
    val name = rememberTextFieldState(existing?.name.orEmpty())
    val note = rememberTextFieldState(existing?.note.orEmpty())
    val modelCatalog = rememberTextFieldState(existing?.modelCatalogUrl.orEmpty())
    val authHeader = rememberTextFieldState(existing?.authHeaderName ?: "x-api-key")
    val manualModel = rememberTextFieldState()
    var savedModels by rememberSaveable { mutableStateOf(ArrayList(existing?.models.orEmpty())) }
    val initialAddresses = existing?.addresses ?: mapOf(CodexChannelProtocol.RESPONSES to "")
    val addressFields = CodexChannelProtocol.entries.associateWith { protocol ->
        androidx.compose.runtime.key(protocol) { rememberTextFieldState(initialAddresses[protocol].orEmpty()) }
    }
    var addressNames by rememberSaveable { mutableStateOf(ArrayList(initialAddresses.keys.map { it.name })) }
    val protocols = addressNames.map(CodexChannelProtocol::valueOf)
    val key = remember { TextFieldState() }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var fetching by remember { mutableStateOf(false) }
    var addingAddress by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<Model>?>(null) }
    var selectedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var authMode by remember { mutableStateOf(existing?.authMode ?: io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.API_KEY) }
    val headerName = rememberTextFieldState()
    val headerValue = rememberTextFieldState()
    var customHeaders by remember(id) {
        mutableStateOf(existing?.let(store::headers).orEmpty().entries.map { CodexHeaderDraft(it.key, it.value) })
    }
    val modelSearch = rememberTextFieldState()
    val keyRequester = remember { BringIntoViewRequester() }
    var keyFocused by remember { mutableStateOf(false) }
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val keyboardVisible by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    LaunchedEffect(keyFocused, keyboardVisible) {
        if (keyFocused) keyRequester.bringIntoView()
    }
    var presetName by rememberSaveable { mutableStateOf("自定义") }
    var catalogName by rememberSaveable { mutableStateOf(protocols.first().name) }
    val catalog = CodexChannelProtocol.valueOf(catalogName).takeIf { it in protocols } ?: protocols.firstOrNull()
    val busy = saving || fetching

    fun applyPreset(preset: CodexChannelPreset) {
        presetName = preset.name
        if (preset.providerId == null) return
        val addresses = preset.addresses()
        addressNames = ArrayList(addresses.keys.map { it.name })
        catalogName = (addresses.keys.firstOrNull { it == CodexChannelProtocol.CHAT_COMPLETIONS }
            ?: addresses.keys.first()).name
        name.setTextAndPlaceCursorAtEnd(preset.name)
        savedModels = arrayListOf(preset.model)
        manualModel.setTextAndPlaceCursorAtEnd("")
        key.setTextAndPlaceCursorAtEnd("")
        addressFields.forEach { (protocol, state) -> state.setTextAndPlaceCursorAtEnd(addresses[protocol].orEmpty()) }
        error = null
    }

    ScaffoldPage(title = if (existing == null) "添加渠道" else "编辑渠道", onBack = onBack,
        modifier = Modifier.imePadding()) {
        item {
            SmallTitle("基本信息")
            CodingCard {
                Text("快速预设", Modifier.padding(start = 16.dp, top = 12.dp))
                FlowRow(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    codexChannelPresets.forEach { preset ->
                        ChoiceChip(preset.name, presetName == preset.name, { applyPreset(preset) }, enabled = !busy)
                    }
                }
                ChannelField(name, "名称")
                ChannelField(note, "备注（可选）")
            }
        }
        item {
            SmallTitle("接口地址")
            CodingCard {
                for (protocol in protocols) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("${protocol.label} 地址", Modifier.weight(1f))
                        TextButton("删除", enabled = !busy && protocols.size > 1, onClick = {
                            addressNames = ArrayList(addressNames - protocol.name)
                            if (catalogName == protocol.name) catalogName = addressNames.first()
                            addressFields.getValue(protocol).setTextAndPlaceCursorAtEnd("")
                            error = null
                        })
                    }
                    ChannelField(addressFields.getValue(protocol), "HTTPS 基础地址")
                }
                ArrowPreference(title = "添加其他协议地址", enabled = !busy && protocols.size < CodexChannelProtocol.entries.size,
                    onClick = { addingAddress = true }, startAction = { CodexSettingsIcon("add") })
                CodexNote("Codex 编程使用兼容 OpenAI Responses 的地址。其他协议地址可用于获取模型。")
            }
        }
        item {
            SmallTitle("凭据与模型")
            CodingCard {
                val authModes = listOf(
                    io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.API_KEY to "Authorization Bearer（API Key）",
                    io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.API_KEY_HEADER to "自定义请求头携带 API Key",
                    io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.NONE to "不发送认证",
                )
                GlassDropdownPreference(
                    title = "认证方式",
                    items = authModes.map { it.second },
                    selectedIndex = authModes.indexOfFirst { it.first == authMode }.coerceAtLeast(0),
                    onSelectedIndexChange = { index -> authMode = authModes[index].first },
                    enabled = !busy,
                    backdrop = currentGlassOverlayBackdrop(),
                )
                if (authMode == io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.API_KEY_HEADER) {
                    ChannelField(authHeader, "API Key 请求头名称")
                }
                SecureTextField(key, if (existing == null) "API Key" else "API Key（地址不变时可留空）",
                    Modifier.padding(12.dp).bringIntoViewRequester(keyRequester)
                        .onFocusChanged { keyFocused = it.hasFocus }, enabled = !busy)
                ChannelField(modelCatalog, "独立模型目录地址（可选）")
                CodexNote("模型目录必须是与 Responses 地址相同主机的 HTTPS 地址。留空时使用该地址的 /models。")
                Text("自定义请求头（加密保存）", Modifier.padding(start = 16.dp, top = 8.dp))
                customHeaders.forEach { header ->
                    BasicComponent(
                        title = header.name,
                        summary = "••••••••",
                        endActions = {
                            TextButton("移除", enabled = !busy, onClick = {
                                customHeaders = customHeaders.filterNot { it == header }
                            })
                        },
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ChannelField(headerName, "请求头名称", Modifier.weight(1f))
                    TextButton("添加", enabled = !busy && headerName.text.isNotBlank() && headerValue.text.isNotBlank(), onClick = {
                        val nameValue = headerName.text.toString().trim()
                        val valueValue = headerValue.text.toString()
                        if (customHeaders.none { it.name.equals(nameValue, true) }) {
                            customHeaders = customHeaders + CodexHeaderDraft(nameValue, valueValue)
                        }
                        headerName.setTextAndPlaceCursorAtEnd("")
                        headerValue.setTextAndPlaceCursorAtEnd("")
                    })
                }
                SecureTextField(headerValue, "请求头值", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), enabled = !busy)
                for (modelId in savedModels) {
                    BasicComponent(title = modelId, endActions = {
                        TextButton("移除", enabled = !busy, onClick = {
                            savedModels = ArrayList(savedModels - modelId)
                        })
                    })
                }
                ChannelField(manualModel, "手动输入模型 ID")
                TextButton("添加模型", modifier = Modifier.padding(horizontal = 12.dp),
                    enabled = !busy && manualModel.text.trim().length in 1..200,
                    onClick = {
                        val modelId = manualModel.text.toString().trim()
                        if (modelId !in savedModels) savedModels = ArrayList(savedModels + modelId)
                        manualModel.setTextAndPlaceCursorAtEnd("")
                    })
                if (protocols.size > 1) {
                    FlowRow(Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        protocols.forEach { protocol ->
                            ChoiceChip(protocol.label, catalog == protocol, { catalogName = protocol.name }, enabled = !busy)
                        }
                    }
                }
                TextButton(if (fetching) "正在获取模型…" else "获取模型", modifier = Modifier.padding(horizontal = 12.dp),
                    enabled = !busy && catalog?.let { addressFields.getValue(it).text.isNotBlank() } == true,
                    onClick = {
                        val protocol = catalog ?: return@TextButton
                        val address = addressFields.getValue(protocol).text.toString()
                        val entered = key.text.toString()
                        val providerId = codexChannelPresets.firstOrNull { it.name == presetName }?.providerId
                        fetching = true
                        error = null
                        scope.launch {
                            try {
                                val normalized = CodexChannel.validateUrl(address, protocol)
                                val secret = if (authMode == io.github.mangi.eta.agent.terminal.CodexChannelAuthModes.NONE) {
                                    ""
                                } else {
                                    withContext(Dispatchers.IO) { store.catalogKey(existing, protocol, normalized, entered) }
                                }
                                val catalogUrl = modelCatalog.text.toString().trim().takeIf { it.isNotBlank() }?.let {
                                    CodexChannel.validateCatalogUrl(it, addressFields.getValue(CodexChannelProtocol.RESPONSES).text.toString())
                                }.orEmpty()
                                val fetched = fetchCodexChannelModels(
                                    protocol = protocol,
                                    address = normalized,
                                    secret = secret,
                                    providerId = providerId,
                                    modelCatalogUrl = catalogUrl,
                                    authMode = authMode,
                                    authHeaderName = authHeader.text.toString().trim(),
                                    customHeaders = customHeaders.map { CustomHeader(it.name, it.value) },
                                )
                                if (addressFields.getValue(protocol).text.toString() == address && key.text.toString() == entered) {
                                    if (fetched.isEmpty()) error = "此接口没有返回可选模型，可以手动填写模型 ID。"
                                    else {
                                        modelSearch.setTextAndPlaceCursorAtEnd("")
                                        selectedModels = savedModels.toList()
                                        models = fetched
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                error = "获取模型失败。请检查所选地址和 API Key，或手动填写模型 ID。"
                            } finally {
                                fetching = false
                            }
                        }
                    })
            }
        }
        error?.let { item { CodexNote(it) } }
        item {
            TextButton("保存", modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                enabled = !busy && name.text.isNotBlank() &&
                    (savedModels.isNotEmpty() || manualModel.text.isNotBlank()) &&
                    protocols.all { addressFields.getValue(it).text.isNotBlank() }, onClick = {
                    val addresses = protocols.associateWith { addressFields.getValue(it).text.toString() }
                    val channelName = name.text.toString()
                    val modelIds = savedModels + listOfNotNull(manualModel.text.toString().trim().takeIf { it.isNotEmpty() })
                    val channelNote = note.text.toString()
                    val secret = key.text.toString()
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                store.save(
                                    id = id,
                                    name = channelName,
                                    addresses = addresses,
                                    models = modelIds,
                                    note = channelNote,
                                    key = secret,
                                    modelCatalogUrl = modelCatalog.text.toString(),
                                    authMode = authMode,
                                    authHeaderName = authHeader.text.toString(),
                                    headers = customHeaders.associate { it.name to it.value },
                                )
                            }
                            onBack()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "保存失败"
                        } finally {
                            saving = false
                        }
                    }
                })
        }
    }

    if (addingAddress) {
        GlassDialog(show = true, backdrop = currentGlassOverlayBackdrop(), title = "添加其他协议地址",
            onDismissRequest = { addingAddress = false }) {
            CodexChannelProtocol.entries.filterNot { it in protocols }.forEach { protocol ->
                ArrowPreference(title = protocol.label, onClick = {
                    addressNames = ArrayList(addressNames + protocol.name)
                    addingAddress = false
                })
            }
        }
    }
    models?.let { options ->
        GlassDialog(show = true, backdrop = currentGlassOverlayBackdrop(), title = "选择模型",
            onDismissRequest = { models = null }) {
            ChannelField(modelSearch, "搜索模型")
            val term = modelSearch.text.toString().trim()
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                items(options.filter { it.modelId.contains(term, true) || it.displayName.contains(term, true) },
                    key = { it.modelId }) { option ->
                    val selected = option.modelId in selectedModels
                    Box(Modifier.fillMaxWidth().toggleable(value = selected, role = Role.Checkbox, onValueChange = { checked ->
                        selectedModels = if (checked) selectedModels + option.modelId else selectedModels - option.modelId
                    })) {
                        BasicComponent(title = option.modelId,
                            summary = option.displayName.takeUnless { it == option.modelId },
                            endActions = { ChannelMark(selected) })
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton("取消", onClick = { models = null })
                TextButton("确定（${selectedModels.size}）", onClick = {
                    savedModels = ArrayList(selectedModels)
                    models = null
                })
            }
        }
    }
}

@Composable
private fun ChannelField(state: TextFieldState, label: String, modifier: Modifier = Modifier) {
    GlassTextField(state = state, label = label, lineLimits = TextFieldLineLimits.SingleLine,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp))
}
