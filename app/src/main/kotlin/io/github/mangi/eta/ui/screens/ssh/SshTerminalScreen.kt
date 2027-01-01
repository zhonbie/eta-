package io.github.mangi.eta.ui.screens.ssh

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.ssh.SshConnectError
import io.github.mangi.eta.agent.ssh.SshConnectException
import io.github.mangi.eta.agent.ssh.SshHostKeyPrompt
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.agent.ssh.SshSession
import io.github.mangi.eta.agent.terminal.TerminalKey
import io.github.mangi.eta.agent.terminal.TerminalKeyEncoder
import io.github.mangi.eta.agent.terminal.TerminalModifiers
import io.github.mangi.eta.agent.terminal.TerminalScreenBuffer
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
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
import io.github.mangi.eta.ui.state.ConsoleFrame
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class SshTerminalPhase {
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
    FAILED,
    HOST_NOT_FOUND,
}

/**
 * SSH 远程终端：复用本地控制台的屏幕缓冲、网格渲染、输入法接入与键条，
 * 字节流换成 SSH PTY 通道。断线保留画面并提供一键重连。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SshTerminalScreen(
    hostId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember(hostId) { SshTerminalController(context.applicationContext, hostId, scope) }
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
            }
        }
    }
    LaunchedEffect(keyboard) { keyboard.show() }
    DisposableEffect(controller) {
        onDispose { controller.close() }
    }
    val themeForeground = MiuixTheme.colorScheme.onSurface
    val themeBackground = MiuixTheme.colorScheme.surface
    LaunchedEffect(themeForeground, themeBackground) {
        controller.setThemeColors(
            themeForeground.toArgb().toLong() and 0xFFFFFFFFL,
            themeBackground.toArgb().toLong() and 0xFFFFFFFFL,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface)
            .horizontalCutoutPadding()
            .imePadding()
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
    ) {
        SshStatusBar(controller = controller, onBack = onBack)
        SshGrid(
            controller = controller,
            composing = composing,
            followTrigger = followTrigger,
            modifier = Modifier
                .weight(1f)
                .consoleTextInput(inputSink, keyboard)
                .pointerInput(keyboard) { detectTapGestures { keyboard.show() } },
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(MiuixTheme.colorScheme.dividerLine),
        )
        ConsoleKeyBar(
            modifierKeys = modifierKeys,
            keyboardVisible = keyboardVisible,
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

    controller.hostKeyPrompt?.let { prompt ->
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = stringResource(
                if (prompt.changed) R.string.ssh_host_key_changed_title else R.string.ssh_host_key_first_title,
            ),
            summary = stringResource(
                if (prompt.changed) R.string.ssh_host_key_changed_message else R.string.ssh_host_key_first_message,
                prompt.keyType.orEmpty(),
                prompt.fingerprint,
                prompt.previousFingerprint.orEmpty(),
            ),
            // 指纹确认不允许点外部关闭误触；只能明确选择信任或取消（默认取消）。
            onDismissRequest = { controller.answerHostKeyPrompt(false) },
        ) {
            DialogActions(
                confirmText = stringResource(
                    if (prompt.changed) R.string.ssh_host_key_trust_new else R.string.ssh_host_key_trust,
                ),
                destructive = prompt.changed,
                onCancel = { controller.answerHostKeyPrompt(false) },
                onConfirm = { controller.answerHostKeyPrompt(true) },
            )
        }
    }
}

@Composable
private fun SshStatusBar(controller: SshTerminalController, onBack: () -> Unit) {
    val phase = controller.phase
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = controller.hostTitle.ifBlank { stringResource(R.string.ssh_terminal_title) },
                fontSize = 15.sp,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Text(
                text = when (phase) {
                    SshTerminalPhase.CONNECTING -> stringResource(R.string.ssh_status_connecting)
                    SshTerminalPhase.CONNECTED -> stringResource(R.string.ssh_status_connected, controller.hostTarget)
                    SshTerminalPhase.DISCONNECTED -> stringResource(R.string.ssh_status_disconnected)
                    SshTerminalPhase.FAILED -> stringResource(
                        controller.error?.messageRes() ?: R.string.ssh_error_generic,
                    )
                    SshTerminalPhase.HOST_NOT_FOUND -> stringResource(R.string.ssh_host_not_found)
                },
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
        if (phase == SshTerminalPhase.DISCONNECTED || phase == SshTerminalPhase.FAILED) {
            BasicComponent(
                title = stringResource(R.string.ssh_reconnect),
                onClick = { controller.reconnect() },
            )
        }
        if (phase == SshTerminalPhase.CONNECTED) {
            BasicComponent(
                title = stringResource(R.string.ssh_disconnect),
                onClick = { controller.disconnect() },
            )
        }
        BasicComponent(
            title = stringResource(R.string.ssh_back_to_hosts),
            onClick = onBack,
        )
    }
}

private val GRID_HORIZONTAL_PADDING = 8.dp
private const val RESIZE_SETTLE_MS = 120L

@Composable
private fun SshGrid(
    controller: SshTerminalController,
    composing: String,
    followTrigger: Int,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val cellStyle = MiuixTheme.textStyles.footnote1.copy(fontFamily = EtaMonospace)
    val glyphs = remember(textMeasurer, cellStyle) { ConsoleGlyphCache(textMeasurer, cellStyle) }
    val metrics = remember(glyphs) { glyphs.metrics() }
    val colors = MiuixTheme.colorScheme
    val palette = remember(colors.onSurface, colors.surface, colors.primary) {
        ConsolePalette(
            foreground = colors.onSurface,
            background = colors.surface,
            composing = colors.primary,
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
        if (controller.phase == SshTerminalPhase.HOST_NOT_FOUND) {
            TerminalPlaceholder(
                icon = MiuixIcons.Symbol.Computer,
                message = stringResource(R.string.ssh_host_not_found),
                modifier = Modifier.background(colors.surface),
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
                val onCursorLine = controller.phase == SshTerminalPhase.CONNECTED && index == cursorLineIndex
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

/**
 * SSH 终端的会话状态持有者：连接、指纹确认等待、输出喂屏、输入编码、断线与重连。
 * 指纹决策在连接线程阻塞等待弹窗结果（超时自动拒绝），凭据不经过界面状态。
 */
private class SshTerminalController(
    context: android.content.Context,
    private val hostId: String,
    private val scope: CoroutineScope,
) {
    private val store = SshHostStore(context)
    private val bufferLock = Any()
    private var buffer = TerminalScreenBuffer(DEFAULT_COLS, DEFAULT_ROWS, SCROLLBACK_LINES)
    private var themeColors = 0xFF000000L to 0xFFFFFFFFL

    var phase by mutableStateOf(SshTerminalPhase.CONNECTING)
        private set
    var error by mutableStateOf<SshConnectError?>(null)
        private set
    var frame by mutableStateOf(ConsoleFrame())
        private set
    var hostTitle by mutableStateOf("")
        private set
    var hostTarget by mutableStateOf("")
        private set
    var hostKeyPrompt by mutableStateOf<SshHostKeyPrompt?>(null)
        private set

    @Volatile
    private var session: SshSession? = null

    @Volatile
    private var connecting = false

    @Volatile
    private var closedByUser = false

    private var lastCols = DEFAULT_COLS
    private var lastRows = DEFAULT_ROWS
    private var gridReady = false
    private var promptLatch: CountDownLatch? = null

    @Volatile
    private var promptAnswer = false

    @Volatile
    private var lastFlushMs = 0L

    @Volatile
    private var flushScheduled = false

    val hasSession: Boolean get() = session != null || connecting

    fun onGridSize(cols: Int, rows: Int) {
        if (cols <= 0 || rows <= 0) return
        val sizeChanged = cols != lastCols || rows != lastRows
        lastCols = cols
        lastRows = rows
        if (!gridReady) {
            gridReady = true
            synchronized(bufferLock) { buffer.resize(cols, rows) }
            flushFrame()
            connect()
            return
        }
        if (sizeChanged) {
            synchronized(bufferLock) { buffer.resize(cols, rows) }
            session?.resize(cols, rows)
            flushFrame()
        }
    }

    fun reconnect() {
        if (connecting) return
        session?.close()
        session = null
        closedByUser = false
        connect()
    }

    fun disconnect() {
        closedByUser = true
        session?.close()
        session = null
        phase = SshTerminalPhase.DISCONNECTED
    }

    fun close() {
        closedByUser = true
        answerHostKeyPrompt(false)
        session?.close()
        session = null
    }

    fun answerHostKeyPrompt(accepted: Boolean) {
        promptAnswer = accepted
        hostKeyPrompt = null
        promptLatch?.countDown()
    }

    fun sendText(text: String, modifiers: TerminalModifiers) {
        session?.write(TerminalKeyEncoder.text(text, modifiers))
    }

    fun sendKey(key: TerminalKey, modifiers: TerminalModifiers) {
        val applicationCursorKeys = synchronized(bufferLock) { buffer.applicationCursorKeys }
        session?.write(TerminalKeyEncoder.key(key, modifiers, applicationCursorKeys))
    }

    fun paste(text: String) {
        val bracketed = synchronized(bufferLock) { buffer.bracketedPaste }
        session?.write(TerminalKeyEncoder.paste(text, bracketed))
    }

    fun setThemeColors(foreground: Long, background: Long) {
        synchronized(bufferLock) {
            themeColors = foreground to background
            buffer.defaultForeground = foreground
            buffer.defaultBackground = background
        }
    }

    private fun connect() {
        if (connecting) return
        connecting = true
        phase = SshTerminalPhase.CONNECTING
        error = null
        val cols = lastCols
        val rows = lastRows
        scope.launch(Dispatchers.IO) {
            try {
                val record = runCatching { store.get(hostId) }.getOrNull()
                if (record == null) {
                    withContext(Dispatchers.Main) { phase = SshTerminalPhase.HOST_NOT_FOUND }
                    return@launch
                }
                val (host, credential) = record
                withContext(Dispatchers.Main) {
                    hostTitle = host.name
                    hostTarget = host.target
                }
                val newSession = SshSession(
                    host = host,
                    credential = credential,
                    hostKeyDecision = { prompt -> awaitHostKeyDecision(prompt) },
                    onHostKeyAccepted = { keyType, fingerprint ->
                        runCatching { store.updateKnownHostKey(hostId, keyType, fingerprint) }
                    },
                )
                session = newSession
                newSession.connect(
                    cols = cols,
                    rows = rows,
                    onOutput = { chunk -> onOutput(chunk) },
                    onClosed = { onSessionClosed() },
                )
                withContext(Dispatchers.Main) {
                    if (!closedByUser && newSession.isConnected) {
                        phase = SshTerminalPhase.CONNECTED
                    } else if (!closedByUser && phase == SshTerminalPhase.CONNECTING) {
                        phase = SshTerminalPhase.DISCONNECTED
                    }
                }
                // 连接期间网格尺寸可能已变化，补一次同步。
                newSession.resize(lastCols, lastRows)
            } catch (failure: SshConnectException) {
                session = null
                withContext(Dispatchers.Main) {
                    error = failure.kind
                    phase = SshTerminalPhase.FAILED
                }
            } catch (_: Exception) {
                session = null
                withContext(Dispatchers.Main) {
                    error = SshConnectError.GENERIC
                    phase = SshTerminalPhase.FAILED
                }
            } finally {
                connecting = false
            }
        }
    }

    /** 在连接线程阻塞等用户确认指纹；超时或页面关闭自动拒绝，绝不默认信任。 */
    private fun awaitHostKeyDecision(prompt: SshHostKeyPrompt): Boolean {
        val latch = CountDownLatch(1)
        promptLatch = latch
        promptAnswer = false
        scope.launch(Dispatchers.Main) { hostKeyPrompt = prompt }
        val answered = runCatching { latch.await(PROMPT_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
            .getOrDefault(false)
        scope.launch(Dispatchers.Main) { hostKeyPrompt = null }
        promptLatch = null
        return answered && promptAnswer
    }

    private fun onOutput(chunk: ByteArray) {
        var responses: String? = null
        var synchronizing = false
        synchronized(bufferLock) {
            buffer.feed(chunk)
            responses = buffer.drainResponses()
            synchronizing = buffer.synchronizedOutput
        }
        responses?.let { reply -> session?.write(reply) }
        val now = System.currentTimeMillis()
        when {
            synchronizing -> scheduleFlush(SYNCHRONIZED_OUTPUT_TIMEOUT_MS)
            now - lastFlushMs >= FLUSH_INTERVAL_MS -> flushFrame()
            else -> scheduleFlush(FLUSH_INTERVAL_MS)
        }
    }

    private fun scheduleFlush(delayMs: Long) {
        if (flushScheduled) return
        flushScheduled = true
        scope.launch {
            delay(delayMs)
            flushScheduled = false
            flushFrame()
        }
    }

    private fun flushFrame() {
        val next = synchronized(bufferLock) {
            ConsoleFrame(
                lines = buffer.renderLines(),
                screenRows = buffer.rows,
                cursorRow = buffer.cursorRow,
                cursorCol = buffer.cursorCol,
                cursorVisible = buffer.cursorVisible,
            )
        }
        scope.launch(Dispatchers.Main) { frame = next }
    }

    private fun onSessionClosed() {
        flushFrame()
        scope.launch(Dispatchers.Main) {
            if (phase == SshTerminalPhase.CONNECTED || phase == SshTerminalPhase.CONNECTING) {
                if (error == null) phase = SshTerminalPhase.DISCONNECTED
            }
        }
    }

    private companion object {
        const val DEFAULT_COLS = 80
        const val DEFAULT_ROWS = 24
        const val SCROLLBACK_LINES = 1000
        const val FLUSH_INTERVAL_MS = 50L
        const val SYNCHRONIZED_OUTPUT_TIMEOUT_MS = 200L
        const val PROMPT_TIMEOUT_SECONDS = 120L
    }
}

private fun SshConnectError.messageRes(): Int = when (this) {
    SshConnectError.AUTH_FAILED -> R.string.ssh_error_auth_failed
    SshConnectError.HOST_KEY_REJECTED -> R.string.ssh_error_host_key_rejected
    SshConnectError.HOST_KEY_CHANGED_REJECTED -> R.string.ssh_error_host_key_changed
    SshConnectError.TIMEOUT -> R.string.ssh_error_timeout
    SshConnectError.DNS_FAILED -> R.string.ssh_error_dns
    SshConnectError.CONNECTION_REFUSED -> R.string.ssh_error_refused
    SshConnectError.ALGORITHM_NEGOTIATION -> R.string.ssh_error_algorithm
    SshConnectError.PRIVATE_KEY_INVALID -> R.string.ssh_error_private_key_parse
    SshConnectError.GENERIC -> R.string.ssh_error_generic
}
