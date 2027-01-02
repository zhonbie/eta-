package io.github.mangi.eta.ui.screens.ssh

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.ssh.SshConnectError
import io.github.mangi.eta.agent.terminal.TerminalKey
import io.github.mangi.eta.agent.terminal.TerminalModifiers
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.components.TerminalWallpaperLayer
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import io.github.mangi.eta.ui.screens.terminal.ConsoleGlyphCache
import io.github.mangi.eta.ui.screens.terminal.ConsoleGridLine
import io.github.mangi.eta.ui.screens.terminal.ConsoleInputSink
import io.github.mangi.eta.ui.screens.terminal.ConsoleKeyBar
import io.github.mangi.eta.ui.screens.terminal.ConsoleKeyboardController
import io.github.mangi.eta.ui.screens.terminal.ConsoleModifierKeys
import io.github.mangi.eta.ui.screens.terminal.ConsolePalette
import io.github.mangi.eta.ui.screens.terminal.TerminalPlaceholder
import io.github.mangi.eta.ui.screens.terminal.consoleTextInput
import io.github.mangi.eta.ui.screens.terminal.rememberTerminalAutoFollow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.theme.MiuixTheme

// SSH 终端固定深色配色，不跟随浅色主题（浅底黑字看不清且与远程 TUI 配色冲突）。
private val SshTermBg = Color(0xFF0B0F1A)
private val SshTermPanel = Color(0xFF111827)
private val SshTermFg = Color(0xFFE6EAF2)
private val SshTermMuted = Color(0xFF94A3B8)
private val SshTermAccent = Color(0xFF38BDF8)

/**
 * SSH 远程终端：复用本地控制台的屏幕缓冲、网格渲染、输入法接入与键条，
 * 字节流换成 SSH PTY 通道。会话由 [SshConnectionManager] 持有，离开页面不销毁，
 * 回来继续用同一会话与画面；断线保留画面并自动/手动重连。指纹确认弹窗在根层。
 *
 * 布局：顶部横排主机名+状态+断开/返回，紧接着页签栏，下面终端网格，底部键条。
 * 旧版用 BasicComponent 做按钮会把左侧主机名挤成竖排并把页签顶到屏幕中部，已改紧凑药丸按钮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SshTerminalScreen(
    hostId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(hostId) {
        SshConnectionManager.initialize(context)
        // 打开某台主机的终端即把它设为当前终端主机（侧边栏/正在使用卡片同步显示）。
        SshConnectionManager.selectHost(hostId, connect = false)
    }
    val tabsVersion by SshConnectionManager.tabsVersion.collectAsState()
    val tabs = remember(hostId, tabsVersion) {
        SshConnectionManager.tabsFor(hostId).ifEmpty {
            listOf(SshConnectionManager.controllerFor(context, hostId))
        }
    }
    val activeTab = SshConnectionManager.activeTab(hostId)
        .coerceIn(0, tabs.lastIndex.coerceAtLeast(0))
    val controller = tabs[activeTab]
    var tabLimitHit by remember { mutableStateOf(false) }
    var fontScale by remember { mutableStateOf(1f) }
    LaunchedEffect(controller) { controller.ensureConnected() }
    var composing by remember { mutableStateOf("") }
    var followTrigger by remember { mutableIntStateOf(0) }
    val modifierKeys = remember { ConsoleModifierKeys() }
    val keyboard = remember { ConsoleKeyboardController() }
    val keyboardVisible = WindowInsets.isImeVisible
    val clipboard = LocalClipboard.current
    val inputSink = remember(controller, modifierKeys) {
        object : ConsoleInputSink {
            override fun onText(text: String, modifiers: TerminalModifiers) {
                followTrigger += 1
                controller.sendText(text, modifierKeys.consume(modifiers))
            }

            override fun onKey(key: TerminalKey, modifiers: TerminalModifiers) {
                followTrigger += 1
                controller.sendKey(key, modifierKeys.consume(modifiers))
            }

            override fun onComposingChange(text: String) {
                composing = text
                if (text.isNotEmpty()) followTrigger += 1
            }
        }
    }
    // 等网格挂载后再弹键盘；节点未挂载时控制器也会记住请求（见 ConsoleKeyboardController）。
    LaunchedEffect(controller, keyboard) {
        delay(250L)
        keyboard.show()
    }
    LaunchedEffect(controller) {
        controller.setThemeColors(
            SshTermFg.toArgb().toLong() and 0xFFFFFFFFL,
            SshTermBg.toArgb().toLong() and 0xFFFFFFFFL,
        )
    }

    val appearance = LocalAppearanceSettings.current
    Box(modifier = Modifier.fillMaxSize().background(SshTermBg)) {
        if (appearance.terminalWallpaperEnabled) {
            TerminalWallpaperLayer(
                path = appearance.terminalBackgroundImagePath,
                alpha = appearance.terminalBackgroundAlpha,
                modifier = Modifier.fillMaxSize(),
            )
        }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .horizontalCutoutPadding()
            .imePadding()
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
    ) {
        SshStatusBar(controller = controller, onBack = onBack)
        // 终端页签：紧贴顶部栏下方，同主机多 shell 会话切换/新建/关闭，上限 6。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SshTermPanel.copy(alpha = 0.82f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab ->
                SshPill(
                    text = (index + 1).toString() + " · " + when (tab.status) {
                        SshConnectionStatus.CONNECTED -> "●"
                        SshConnectionStatus.CONNECTING -> "◐"
                        SshConnectionStatus.FAILED -> "✕"
                        SshConnectionStatus.DISCONNECTED -> "○"
                    },
                    selected = index == activeTab,
                    onClick = {
                        SshConnectionManager.selectTab(hostId, index)
                        keyboard.show()
                    },
                )
                if (tabs.size > 1) {
                    SshPill(
                        text = "✕",
                        selected = false,
                        onClick = { SshConnectionManager.closeTab(hostId, index) },
                    )
                }
            }
            SshPill(text = "A-", selected = false,
                onClick = { fontScale = (fontScale - 0.1f).coerceAtLeast(0.7f) })
            SshPill(text = "A+", selected = false,
                onClick = { fontScale = (fontScale + 0.1f).coerceAtMost(1.6f) })
            SshPill(text = "复制", selected = false, onClick = {
                scope.launch {
                    val text = controller.frame.lines.joinToString("\n") { line ->
                        line.cells.joinToString("") { it.text }.trimEnd()
                    }.trim()
                    if (text.isNotEmpty()) {
                        clipboard.setClipEntry(
                            ClipEntry(ClipData.newPlainText("ssh", text)),
                        )
                    }
                }
            })
            SshPill(text = "清屏", selected = false, onClick = {
                controller.sendText("clear", TerminalModifiers.NONE)
                controller.sendKey(TerminalKey.ENTER, TerminalModifiers.NONE)
                followTrigger += 1
            })
            SshPill(text = "到底", selected = false,
                onClick = { followTrigger += 1; keyboard.show() })
            SshPill(
                text = "+ " + stringResource(R.string.ssh_tab_new),
                selected = false,
                onClick = {
                    tabLimitHit =
                        SshConnectionManager.createTab(context, hostId) == null
                    keyboard.show()
                },
            )
        }
        if (tabLimitHit) {
            Text(
                text = stringResource(R.string.ssh_tab_limit),
                fontSize = 12.sp,
                color = SshTermMuted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        SshGrid(
            fontScale = fontScale,
            controller = controller,
            composing = composing,
            followTrigger = followTrigger,
            modifier = Modifier
                .weight(1f)
                .consoleTextInput(inputSink, keyboard)
                // 点击终端弹键盘：在 Initial 通道只观察不消费，滚动历史不受影响；
                // 旧版 detectTapGestures 被 LazyColumn 滚动手势吞掉，点击没反应。
                .pointerInput(keyboard) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitPointerEvent(PointerEventPass.Initial)
                                .changes.firstOrNull { it.changedToDown() } ?: continue
                            val downTime = down.uptimeMillis
                            val downPos = down.position
                            var tapped = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: break
                                if (change.changedToUp()) {
                                    val moved = (change.position - downPos).getDistance()
                                    tapped = change.uptimeMillis - downTime < 350L &&
                                        moved < 24.dp.toPx()
                                    break
                                }
                                if ((change.position - downPos).getDistance() >= 24.dp.toPx()) {
                                    break
                                }
                            }
                            if (tapped) keyboard.show()
                        }
                    }
                },
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(Color.White.copy(alpha = 0.10f)),
        )
        SshInputRow(controller = controller, onSent = { followTrigger += 1 })
        Box(modifier = Modifier.background(SshTermPanel.copy(alpha = 0.82f))) {
            ConsoleKeyBar(
                modifierKeys = modifierKeys,
                keyboardVisible = keyboardVisible,
                dark = true,
                onKey = { inputSink.onKey(it, TerminalModifiers.NONE) },
                onText = { inputSink.onText(it, TerminalModifiers.NONE) },
                onPaste = {
                    scope.launch {
                        val clip = clipboard.getClipEntry()?.clipData ?: return@launch
                        val text = (0 until clip.itemCount)
                            .joinToString("") { clip.getItemAt(it).coerceToText(context) }
                        if (text.isNotEmpty()) {
                            followTrigger += 1
                            controller.paste(text)
                        }
                    }
                },
                onToggleKeyboard = { if (keyboardVisible) keyboard.hide() else keyboard.show() },
            )
        }
    }
    }
}

/**
 * 可见输入行兜底：直接打字依赖输入法会话焦点，个别机型/切后台后会失效；
 * 这里用普通输入框打字，点发送或键盘发送键把整行加回车写进 PTY，保证能输入命令。
 */
@Composable
private fun SshInputRow(controller: SshTerminalController, onSent: () -> Unit) {
    var text by remember(controller) { mutableStateOf("") }
    fun send() {
        val line = text
        text = ""
        onSent()
        if (line.isNotEmpty()) controller.sendText(line, TerminalModifiers.NONE)
        controller.sendKey(TerminalKey.ENTER, TerminalModifiers.NONE)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SshTermPanel.copy(alpha = 0.82f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            if (text.isEmpty()) {
                Text(text = "输入命令…", fontSize = 14.sp, color = SshTermMuted)
            }
            BasicTextField(
                value = text,
                onValueChange = { text = it.replace("\n", "") },
                singleLine = true,
                textStyle = TextStyle(color = SshTermFg, fontSize = 14.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SshPill(text = "发送", selected = true, onClick = { send() })
    }
}

@Composable
private fun SshPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) SshTermAccent else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color(0xFF082F49) else SshTermFg,
            maxLines = 1,
        )
    }
}

@Composable
private fun SshStatusBar(controller: SshTerminalController, onBack: () -> Unit) {
    val phase = controller.status
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SshTermPanel.copy(alpha = 0.82f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = controller.hostTitle.ifBlank { stringResource(R.string.ssh_terminal_title) },
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = SshTermFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = when (phase) {
                    SshConnectionStatus.CONNECTING -> stringResource(R.string.ssh_status_connecting)
                    SshConnectionStatus.CONNECTED -> stringResource(R.string.ssh_status_connected, controller.hostTarget)
                    SshConnectionStatus.DISCONNECTED -> stringResource(R.string.ssh_status_disconnected)
                    SshConnectionStatus.FAILED -> stringResource(
                        if (controller.hostNotFound) {
                            R.string.ssh_host_not_found
                        } else {
                            controller.error?.messageRes() ?: R.string.ssh_error_generic
                        },
                    )
                },
                fontSize = 12.sp,
                color = SshTermMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (phase == SshConnectionStatus.DISCONNECTED || phase == SshConnectionStatus.FAILED) {
            SshPill(
                text = stringResource(R.string.ssh_reconnect),
                selected = true,
                onClick = { controller.reconnect() },
            )
        }
        if (phase == SshConnectionStatus.CONNECTED) {
            SshPill(
                text = stringResource(R.string.ssh_disconnect),
                selected = false,
                onClick = { controller.disconnect() },
            )
        }
        SshPill(
            text = stringResource(R.string.ssh_back_to_hosts),
            selected = false,
            onClick = onBack,
        )
    }
}

private val GRID_HORIZONTAL_PADDING = 8.dp
private const val RESIZE_SETTLE_MS = 120L

@Composable
private fun SshGrid(
    fontScale: Float = 1f,
    controller: SshTerminalController,
    composing: String,
    followTrigger: Int,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val baseStyle = MiuixTheme.textStyles.footnote1
    val cellStyle = baseStyle.copy(
        fontFamily = EtaMonospace,
        fontSize = baseStyle.fontSize * fontScale,
        lineHeight = baseStyle.lineHeight * fontScale,
    )
    val glyphs = remember(textMeasurer, cellStyle) { ConsoleGlyphCache(textMeasurer, cellStyle) }
    val metrics = remember(glyphs) { glyphs.metrics() }
    val palette = remember {
        ConsolePalette(
            foreground = SshTermFg,
            background = Color.Transparent,
            composing = SshTermAccent,
        )
    }
    val currentController by rememberUpdatedState(controller)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val cols = with(density) { ((maxWidth - GRID_HORIZONTAL_PADDING * 2).toPx() / metrics.width).toInt() }
        val rows = with(density) { (maxHeight.toPx() / metrics.height).toInt() }
        LaunchedEffect(cols, rows) {
            if (cols <= 0 || rows <= 0) return@LaunchedEffect
            if (currentController.hasSession) delay(RESIZE_SETTLE_MS)
            currentController.onGridSize(cols, rows)
        }

        val frame = controller.frame
        if (controller.hostNotFound) {
            TerminalPlaceholder(
                icon = MiuixIcons.Symbol.Computer,
                message = stringResource(R.string.ssh_host_not_found),
                modifier = Modifier.background(SshTermBg),
            )
            return@BoxWithConstraints
        }
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = frame.lines.lastIndex.coerceAtLeast(0),
        )
        val autoFollow = rememberTerminalAutoFollow(listState = listState, contentKey = frame)
        LaunchedEffect(followTrigger) {
            if (followTrigger > 0) autoFollow.snapToBottom()
        }
        val cursorLineIndex = frame.lines.size - frame.screenRows + frame.cursorRow
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(autoFollow.nestedScrollConnection),
            contentPadding = PaddingValues(horizontal = GRID_HORIZONTAL_PADDING),
        ) {
            itemsIndexed(
                items = frame.lines,
                key = { _, line -> line.id },
                contentType = { _, _ -> "ssh-console-line" },
            ) { index, line ->
                val onCursorLine = controller.status == SshConnectionStatus.CONNECTED && index == cursorLineIndex
                ConsoleGridLine(
                    line = line,
                    cursorCol = if (onCursorLine && frame.cursorVisible) frame.cursorCol else null,
                    composing = if (onCursorLine) composing else "",
                    composingCol = frame.cursorCol,
                    palette = palette,
                    metrics = metrics,
                    glyphs = glyphs,
                )
            }
        }
    }
}

internal fun SshConnectError.messageRes(): Int = when (this) {
    SshConnectError.AUTH_FAILED -> R.string.ssh_error_auth_failed
    SshConnectError.HOST_KEY_REJECTED -> R.string.ssh_error_host_key_rejected
    SshConnectError.HOST_KEY_CHANGED_REJECTED -> R.string.ssh_error_host_key_changed
    SshConnectError.TIMEOUT -> R.string.ssh_error_timeout
    SshConnectError.DNS_FAILED -> R.string.ssh_error_dns
    SshConnectError.CONNECTION_REFUSED -> R.string.ssh_error_refused
    SshConnectError.ALGORITHM_NEGOTIATION -> R.string.ssh_error_algorithm
    SshConnectError.PRIVATE_KEY_INVALID -> R.string.ssh_error_private_key_parse
    SshConnectError.NETWORK_UNREACHABLE -> R.string.ssh_error_unreachable
    SshConnectError.CONNECTION_CLOSED -> R.string.ssh_error_closed
    SshConnectError.HOST_KEY_UNTRUSTED -> R.string.ssh_error_host_key_untrusted
    SshConnectError.MODE_SETUP_FAILED -> R.string.ssh_error_mode_setup_failed
    SshConnectError.CREDENTIAL_PENDING -> R.string.ssh_error_credential_pending
    SshConnectError.GENERIC -> R.string.ssh_error_generic
}
