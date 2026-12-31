package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.terminal.CodexItem
import io.github.mangi.eta.agent.terminal.CodexThread
import io.github.mangi.eta.agent.terminal.TerminalDirectoryBrowser
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.ui.app.rememberExecutionNotificationRequest
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.DirectoryBrowserDialog
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.PageScaffold
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.TopBarActionButton
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.StaticMarkdown
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun CodexWorkspaceScreen(
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onOpen: (CodexThread, Boolean) -> Unit,
    onNew: (String, String?) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val run by CodexSessions.latestRun.collectAsState()
    var threads by remember { mutableStateOf<List<CodexThread>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }
    var revision by remember { mutableStateOf(0) }
    var browsing by remember { mutableStateOf(false) }
    var archived by rememberSaveable { mutableStateOf(false) }
    val terminal = remember(revision) { TerminalExecutionContext.capture(context) }

    suspend fun load(from: String?) {
        busy = true
        error = null
        try {
            val result = withContext(Dispatchers.IO) { CodexSessions.list(context, from, archived) }
            threads = if (from == null) result.items else (threads + result.items).distinctBy { it.id }
            cursor = result.cursor
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "无法读取 Codex 历史。"
        } finally {
            busy = false
        }
    }

    LaunchedEffect(revision, run?.running, archived) { load(null) }
    ScaffoldPage(title = "Codex", onBack = onBack, actions = {
        TextButton(text = "设置", onClick = onSettings)
        TopBarActionButton(MiuixIcons.Symbol.Refresh, "刷新历史", { revision++ }, enabled = !busy)
    }) {
        item {
            CodingCard {
                ArrowPreference(title = "新建编程会话", summary = "选择项目目录后开始", onClick = { browsing = true },
                    startAction = { CodingAgentIcon() })
            }
        }
        run?.takeIf { it.running }?.let { active ->
            item {
                SmallTitle("正在运行")
                CodingCard {
                    ArrowPreference(title = active.thread?.title ?: "新会话", summary = active.cwd,
                        onClick = { active.thread?.let { onOpen(it, false) } ?: onNew(active.cwd, active.draftId) },
                        startAction = { CodingAgentIcon() })
                }
            }
        }
        item {
            Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Codex 历史", !archived, { archived = false }, enabled = !busy)
                ChoiceChip("已归档", archived, { archived = true }, enabled = !busy)
            }
        }
        if (busy && threads.isEmpty()) item { CodexNote("正在读取 Codex 历史…") }
        error?.let { item { CodexNote(it) } }
        if (!busy && threads.isEmpty() && error == null) item {
            CodexNote("暂无${if (archived) "已归档的" else ""} Codex 会话。")
        }
        items(threads, key = { it.id }) { thread ->
            CodingCard {
                ArrowPreference(title = thread.title, summary = thread.cwd, onClick = { onOpen(thread, archived) },
                    startAction = { CodingAgentIcon() })
            }
        }
        if (cursor != null) item {
            TextButton(text = "加载更多", enabled = !busy, onClick = { val from = cursor; scope.launch { load(from) } })
        }
    }
    DirectoryBrowserDialog(
        show = browsing, title = "选择 Codex 项目目录", initialPath = terminal.linuxWorkspacePath, shortcuts = emptyList(),
        list = { path -> withContext(Dispatchers.IO) {
            TerminalDirectoryBrowser(terminal).use { it.list(terminal.linuxEnvironment, path) }
        } },
        onDismiss = { browsing = false },
        onSelect = { path -> browsing = false; onNew(path, null) },
    )
}

@Composable
internal fun CodexConversationScreen(
    id: String,
    initialCwd: String,
    archived: Boolean,
    onBack: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val notify = rememberExecutionNotificationRequest()
    val run by CodexSessions.latestRun.collectAsState()
    val active = run?.takeIf { it.draftId == id || it.thread?.id == id }
    var restoredId by rememberSaveable(id) { mutableStateOf(id.takeUnless { it.startsWith("draft:") }) }
    var session by remember(id) { mutableStateOf<CodexThread?>(null) }
    var history by remember { mutableStateOf<List<CodexItem>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val input = remember(id) { TextFieldState() }
    val list = rememberLazyListState()

    suspend fun load(threadId: String, older: String? = null) {
        loading = true
        error = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                (if (older == null) CodexSessions.read(context, threadId) else null) to
                    CodexSessions.history(context, threadId, older)
            }
            loaded.first?.let { session = it }
            history = if (older == null) loaded.second.items else (loaded.second.items + history).distinctBy { it.id }
            cursor = loaded.second.cursor
            if (older == null && history.isNotEmpty()) list.requestScrollToItem((history.size - 1).coerceAtLeast(0))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "无法读取 Codex 会话。"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(active?.thread?.id, active?.running, revision) {
        active?.thread?.let { restoredId = it.id; session = it }
        val threadId = restoredId
        if (threadId != null && active?.running != true) load(threadId)
    }
    val native = active?.thread ?: session
    val cwd = native?.cwd ?: initialCwd
    val live = active?.takeIf { it.running || (it.error != null && (it.thread == null || history.isEmpty())) }
    val items = if (live == null) history else {
        (history + CodexItem("live-prompt", "你", live.prompt, true) + live.items).distinctBy { it.id }
    }
    LaunchedEffect(items.size, live?.items?.lastOrNull()?.text?.length, live?.approval) {
        if (live?.running == true && items.isNotEmpty() && (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >=
            (items.size - 2).coerceAtLeast(0)) list.scrollToItem(items.lastIndex + if (cursor != null) 1 else 0)
    }

    val runError = active?.error
    PageScaffold(title = native?.title ?: "Codex 编程", onBack = onBack, actions = {
        TextButton("设置", onClick = onSettings)
    }) { padding, behavior, side ->
        Column(Modifier.fillMaxSize().horizontalCutoutPadding().padding(top = padding.calculateTopPadding())
            .padding(horizontal = side).navigationBarsPadding().imePadding()) {
            if (cwd.isNotBlank()) CodexNote(cwd)
            LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth()
                .nestedScroll(behavior.nestedScrollConnection)) {
                if (cursor != null) item {
                    TextButton("加载更早的消息", enabled = !loading, onClick = {
                        val threadId = restoredId
                        val older = cursor
                        if (threadId != null && older != null) scope.launch { load(threadId, older) }
                    })
                }
                items(items, key = { it.id }) { entry -> CodexMessage(entry, live?.running == true) }
                if (loading && history.isEmpty()) item { CodexNote("正在读取历史…") }
                if (items.isEmpty() && !loading && error == null) item { CodexNote("告诉 Codex 要在这个项目里做什么。") }
                (runError ?: error)?.let { message -> item {
                    CodingCard {
                        BasicComponent(title = "Codex", summary = message)
                        if (error != null) TextButton("重试读取", onClick = { revision++ })
                        if (active != null && runError != null) TextButton("恢复输入", onClick = { input.setTextAndPlaceCursorAtEnd(active.prompt) })
                    }
                } }
            }
            live?.approval?.let { request ->
                CodingCard {
                    Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                        SelectionContainer {
                            BasicComponent(title = request.title, summary = request.detail)
                        }
                    }
                    Row(Modifier.padding(horizontal = 12.dp)) {
                        TextButton("拒绝", onClick = { CodexSessions.answer(request.id, false) })
                        TextButton("本次允许", onClick = { CodexSessions.answer(request.id, true) })
                    }
                }
            }
            when {
                live?.running == true -> Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Codex 正在运行", Modifier.weight(1f))
                    TextButton("停止", onClick = CodexSessions::stop)
                }
                archived -> TextButton("恢复到历史", enabled = !loading && run?.running != true, onClick = {
                    val threadId = restoredId ?: return@TextButton
                    scope.launch {
                        try { withContext(Dispatchers.IO) { CodexSessions.archive(context, threadId, false) }; onBack() }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { error = failure.message ?: "恢复失败。" }
                    }
                })
                else -> Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        GlassTextField(state = input, label = "发消息给 Codex", lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                            modifier = Modifier.weight(1f))
                        TextButton("发送", enabled = input.text.isNotBlank() && run?.running != true && !loading &&
                            (native != null || restoredId == null) && cwd.isNotBlank(), onClick = {
                            notify()
                            CodexSessions.send(context, id, native, cwd, input.text.toString().trim())
                            input.setTextAndPlaceCursorAtEnd("")
                        })
                    }
                    if (native != null && run?.running != true) TextButton("归档会话", onClick = {
                        scope.launch {
                            try { withContext(Dispatchers.IO) { CodexSessions.archive(context, native.id, true) }; onBack() }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) { error = failure.message ?: "归档失败。" }
                        }
                    })
                }
            }
        }
    }
}

@Composable
private fun CodexMessage(entry: CodexItem, running: Boolean) {
    var open by remember(entry.id) { mutableStateOf(false) }
    CodingCard {
        if (entry.isMessage) {
            Text(entry.title, Modifier.padding(start = 16.dp, top = 12.dp), color = MiuixTheme.colorScheme.primary)
            SelectionContainer {
                val modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp, top = 6.dp)
                if (running || entry.title == "你") Text(entry.text, modifier)
                else StaticMarkdown(entry.text, MarkdownTone.Answer, modifier)
            }
        } else {
            ArrowPreference(title = entry.title, summary = entry.text.lineSequence().firstOrNull()?.take(140), onClick = { open = !open })
            if (open) SelectionContainer { Text(entry.text, Modifier.padding(16.dp), fontFamily = FontFamily.Monospace) }
        }
    }
}

@Composable
internal fun CodingCard(content: @Composable () -> Unit) {
    GlassCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) { content() }
}

@Composable
internal fun CodexNote(text: String) {
    Text(text, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = MiuixTheme.colorScheme.onSurfaceSecondary)
}
