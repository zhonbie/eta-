package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.eta.agent.terminal.CodexChannels
import io.github.mangi.eta.agent.media.PresentedFilePayload
import io.github.mangi.eta.agent.terminal.CodexItem
import io.github.mangi.eta.ui.components.chat.PresentedFileCard
import io.github.mangi.eta.agent.terminal.CodexThread
import io.github.mangi.eta.agent.terminal.withReplyStats
import io.github.mangi.eta.agent.terminal.TerminalDirectoryBrowser
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.app.LocalGlassPageBackdrop
import io.github.mangi.eta.ui.app.rememberExecutionNotificationRequest
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.DirectoryBrowserDialog
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.PageScaffold
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.TopBarActionButton
import io.github.mangi.eta.ui.components.chat.AgentChatInputBar
import io.github.mangi.eta.ui.components.chat.ChatMessageItem
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import io.github.mangi.eta.ui.model.TokenUsageUi
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Share
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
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
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    val runningThreadId = run?.takeIf { it.running }?.thread?.id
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

    LaunchedEffect(archived) {
        selectionMode = false
        selectedIds = emptySet()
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
                ChoiceChip("多选", selectionMode, {
                    selectionMode = !selectionMode
                    if (!selectionMode) selectedIds = emptySet()
                }, enabled = !busy && threads.isNotEmpty())
            }
        }
        if (selectionMode) item {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val selectable = threads.map { it.id }.filter { it != runningThreadId }
                TextButton(
                    text = if (selectedIds.containsAll(selectable) && selectable.isNotEmpty()) {
                        "取消全选"
                    } else {
                        "全选"
                    },
                    enabled = !busy && selectable.isNotEmpty(),
                    onClick = {
                        selectedIds = if (selectedIds.containsAll(selectable)) {
                            emptySet()
                        } else {
                            selectable.toSet()
                        }
                    },
                )
                TextButton(
                    text = "删除（${selectedIds.size}）",
                    enabled = !busy && selectedIds.isNotEmpty(),
                    onClick = { confirmBatchDelete = true },
                )
                TextButton(text = "退出多选", enabled = !busy, onClick = {
                    selectionMode = false
                    selectedIds = emptySet()
                })
            }
        }
        if (busy && threads.isEmpty()) item { CodexNote("正在读取 Codex 历史…") }
        error?.let { item { CodexNote(it) } }
        if (!busy && threads.isEmpty() && error == null) item {
            CodexNote("暂无${if (archived) "已归档的" else ""} Codex 会话。")
        }
        items(threads, key = { it.id }) { thread ->
            val isRunningThread = thread.id == runningThreadId
            CodingCard {
                ArrowPreference(
                    title = thread.title,
                    summary = if (isRunningThread) "运行中，不能删除" else thread.cwd,
                    onClick = {
                        if (selectionMode) {
                            if (!isRunningThread) {
                                selectedIds = if (thread.id in selectedIds) {
                                    selectedIds - thread.id
                                } else {
                                    selectedIds + thread.id
                                }
                            }
                        } else {
                            onOpen(thread, archived)
                        }
                    },
                    startAction = {
                        if (selectionMode) {
                            Checkbox(
                                checked = thread.id in selectedIds,
                                onCheckedChange = null,
                            )
                        } else {
                            CodingAgentIcon()
                        }
                    },
                )
            }
        }
        if (cursor != null) item {
            TextButton(text = "加载更多", enabled = !busy, onClick = { val from = cursor; scope.launch { load(from) } })
        }
    }
    if (confirmBatchDelete) {
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = "删除 ${selectedIds.size} 条 Codex 会话？",
            summary = "删除后不可恢复。旧版 Codex 不支持真删除时会改为归档。",
            onDismissRequest = { confirmBatchDelete = false },
        ) {
            ArrowPreference(title = "确认删除", enabled = !busy, onClick = {
                confirmBatchDelete = false
                val targets = selectedIds
                scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) { CodexSessions.delete(context, targets) }
                        threads = threads.filterNot { it.id in targets }
                        selectedIds = emptySet()
                        selectionMode = false
                    } catch (failure: Exception) {
                        error = failure.message ?: "删除 Codex 会话失败。"
                    } finally {
                        busy = false
                    }
                }
            })
            ArrowPreference(title = "取消", onClick = { confirmBatchDelete = false })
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
internal fun rememberCodexHistory(
    query: String,
    selectedId: String,
    revision: Int,
    installed: Boolean,
    onOpen: (CodexThread, Boolean) -> Unit,
    onOpenRunning: (CodexSessions.Run) -> Unit,
    onChannels: () -> Unit,
    channelName: String,
): LazyListScope.() -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val latestRun by CodexSessions.latestRun.collectAsState()
    val running by remember {
        derivedStateOf { latestRun?.takeIf { it.running }?.let { it.draftId to it.thread } }
    }
    var archived by rememberSaveable { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var threads by remember { mutableStateOf<List<CodexThread>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }

    suspend fun load(from: String?, archivedPage: Boolean) {
        busy = true
        if (from == null) {
            cursor = null
            threads = emptyList()
        }
        error = null
        try {
            val page = runInterruptible(Dispatchers.IO) {
                CodexSessions.list(context, from, archivedPage)
            }
            if (archived == archivedPage) {
                threads = if (from == null) page.items else (threads + page.items).distinctBy { it.id }
                cursor = page.cursor
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (archived == archivedPage) error = failure.message ?: "无法读取 Codex 历史。"
        } finally {
            busy = false
        }
    }

    LaunchedEffect(archived) {
        selectionMode = false
        selectedIds = emptySet()
        confirmBatchDelete = false
    }
    LaunchedEffect(installed, archived, revision, refresh, running?.first) {
        if (installed) load(null, archived)
        else {
            threads = emptyList()
            cursor = null
            error = null
        }
    }
    return {
        item(key = "codex_channel") {
            ArrowPreference(title = channelName, onClick = onChannels, modifier = Modifier.padding(horizontal = 8.dp))
        }
        if (installed) {
            item(key = "codex_history_filter") {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip("历史会话", !archived, { archived = false }, enabled = !busy)
                    ChoiceChip("已归档", archived, { archived = true }, enabled = !busy)
                    ChoiceChip("多选", selectionMode, {
                        selectionMode = !selectionMode
                        selectedIds = emptySet()
                        confirmBatchDelete = false
                    }, enabled = !busy && threads.isNotEmpty())
                }
            }
            if (selectionMode) {
                item(key = "codex_selection_bar") {
                    val runningId = running?.second?.id
                    val selectable = threads.map { it.id }.filter { it != runningId }
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            text = if (selectedIds.containsAll(selectable) && selectable.isNotEmpty()) {
                                "取消全选"
                            } else {
                                "全选"
                            },
                            enabled = !busy && selectable.isNotEmpty(),
                            onClick = {
                                selectedIds = if (selectedIds.containsAll(selectable)) {
                                    emptySet()
                                } else {
                                    selectable.toSet()
                                }
                                confirmBatchDelete = false
                            },
                        )
                        TextButton(
                            text = if (confirmBatchDelete) {
                                "确认删除（${selectedIds.size}）"
                            } else {
                                "删除（${selectedIds.size}）"
                            },
                            enabled = !busy && selectedIds.isNotEmpty(),
                            onClick = {
                                if (!confirmBatchDelete) {
                                    confirmBatchDelete = true
                                } else {
                                    val targets = selectedIds
                                    scope.launch {
                                        busy = true
                                        try {
                                            runInterruptible(Dispatchers.IO) {
                                                CodexSessions.delete(context, targets)
                                            }
                                            threads = threads.filterNot { it.id in targets }
                                            selectedIds = emptySet()
                                            selectionMode = false
                                        } catch (failure: Exception) {
                                            error = failure.message ?: "删除 Codex 会话失败。"
                                        } finally {
                                            busy = false
                                            confirmBatchDelete = false
                                        }
                                    }
                                }
                            },
                        )
                        TextButton(text = "退出", enabled = !busy, onClick = {
                            selectionMode = false
                            selectedIds = emptySet()
                            confirmBatchDelete = false
                        })
                    }
                }
            }
            running?.takeUnless { archived }?.let { (draftId, thread) ->
                item(key = "codex_running") {
                    ArrowPreference(title = thread?.title ?: "新会话", summary = "运行中",
                        onClick = {
                            CodexSessions.latestRun.value?.takeIf { it.draftId == draftId }?.let(onOpenRunning)
                        })
                }
            }
            item(key = "codex_history_title") { SmallTitle("Codex 的历史会话") }
            val term = query.trim()
            val matching = threads.filter { it.title.contains(term, true) || it.cwd.contains(term, true) }
            items(matching, key = { "codex:${it.id}" }) { thread ->
                val isRunningThread = thread.id == running?.second?.id
                val content: @Composable () -> Unit = {
                    ArrowPreference(
                        title = thread.title,
                        summary = if (isRunningThread) "运行中，不能删除" else thread.cwd,
                        onClick = {
                            if (selectionMode) {
                                if (!isRunningThread) {
                                    selectedIds = if (thread.id in selectedIds) {
                                        selectedIds - thread.id
                                    } else {
                                        selectedIds + thread.id
                                    }
                                    confirmBatchDelete = false
                                }
                            } else {
                                onOpen(thread, archived)
                            }
                        },
                        startAction = {
                            if (selectionMode) {
                                Checkbox(
                                    checked = thread.id in selectedIds,
                                    onCheckedChange = null,
                                )
                            }
                        },
                    )
                }
                if (thread.id == selectedId) CodingCard(content) else content()
            }
            if (busy) item(key = "codex_loading") { CodexNote("正在读取历史…") }
            if (!busy && matching.isEmpty() && error == null) {
                item(key = "codex_empty") { CodexNote(if (term.isEmpty()) "暂无会话" else "当前已加载的会话中没有匹配结果") }
            }
            error?.let { message ->
                item(key = "codex_history_error") {
                    CodexNote(message)
                    TextButton("重试", enabled = !busy, onClick = { refresh++ })
                }
            }
            cursor?.let { next ->
                item(key = "codex_more") {
                    TextButton("加载更多", enabled = !busy, onClick = {
                        val archivedPage = archived
                        scope.launch { load(next, archivedPage) }
                    })
                }
            }
        }
    }
}

@Composable
internal fun CodexConversationScreen(
    id: String,
    initialCwd: String,
    archived: Boolean,
    onBack: () -> Unit,
    onSettings: () -> Unit,
) {
    PageScaffold(title = "Codex", onBack = onBack, actions = {
        TextButton("设置", onClick = onSettings)
    }) { padding, _, _ ->
        CodexChat(
            id, initialCwd, archived, padding.calculateTopPadding(),
            onArchiveChanged = onBack, onOpenSettings = onSettings,
            onOpenHistory = onBack, onTitleChanged = {},
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexChat(
    id: String,
    initialCwd: String,
    archived: Boolean,
    topInset: Dp,
    onArchiveChanged: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onTitleChanged: (String) -> Unit,
    installed: Boolean = true,
    drawerOpen: Boolean = false,
) {
    val context = LocalContext.current.applicationContext
    val notify = rememberExecutionNotificationRequest()
    val run by CodexSessions.latestRun.collectAsState()
    val active = run?.takeIf { it.draftId == id || it.thread?.id == id }
    var restoredId by rememberSaveable(id) { mutableStateOf(id.takeUnless { it.startsWith("draft:") }) }
    var session by remember(id) { mutableStateOf<CodexThread?>(null) }
    var history by remember(id) { mutableStateOf<List<CodexItem>>(emptyList()) }
    var cursor by remember(id) { mutableStateOf<String?>(null) }
    var loading by remember(id) { mutableStateOf(restoredId != null) }
    var archiving by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var revision by remember(id) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var fill by remember(id) { mutableStateOf<String?>(null) }
    var fillVersion by remember(id) { mutableIntStateOf(0) }
    var petImages by remember(id) { mutableStateOf<List<io.github.mangi.eta.ui.model.PendingImageUi>>(emptyList()) }
    val petDraft by io.github.mangi.eta.ui.pet.PetComposerInbox.draft.collectAsState()
    fun fillInput(value: String) {
        fill = value
        fillVersion++
    }
    val list = androidx.compose.runtime.key(id) { rememberLazyListState() }
    var cwd by rememberSaveable(id) { mutableStateOf(initialCwd) }
    var browsing by remember { mutableStateOf(false) }
    var showSandbox by remember { mutableStateOf(false) }
    var showActions by remember { mutableStateOf(false) }
    val store = remember(context) { CodexChannels(context) }
    var defaults by remember { mutableStateOf(store.defaults()) }
    LifecycleResumeEffect(context) {
        defaults = store.defaults()
        onPauseOrDispose {}
    }
    LaunchedEffect(installed) { if (!installed) loading = false }

    suspend fun load(threadId: String, older: String? = null) {
        loading = true
        error = null
        try {
            val loaded = runInterruptible(Dispatchers.IO) {
                (if (older == null) CodexSessions.read(context, threadId) else null) to
                    CodexSessions.history(context, threadId, older)
            }
            loaded.first?.let { session = it }
            val previousFirstItem = list.layoutInfo.visibleItemsInfo.firstOrNull()?.key
            val previousOffset = list.firstVisibleItemScrollOffset
            history = if (older == null) loaded.second.items else (loaded.second.items + history).distinctBy { it.id }
            cursor = loaded.second.cursor
            if (history.isNotEmpty()) {
                val leading = if (cursor != null) 1 else 0
                if (older == null) list.requestScrollToItem(history.lastIndex + leading)
                else {
                    val index = history.indexOfFirst { it.id == previousFirstItem }
                    if (index >= 0) list.requestScrollToItem(index + leading, previousOffset)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "无法读取 Codex 会话。"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(id, installed, active?.thread?.id, active?.running, revision) {
        active?.thread?.let { restoredId = it.id; session = it }
        val threadId = restoredId
        if (installed && threadId != null && active?.running != true) load(threadId)
    }
    val native = active?.thread ?: session
    val sessionCwd = native?.cwd ?: cwd
    val live = active?.takeIf { candidate ->
        candidate.turnId?.let { turn -> history.none { it.id.startsWith("$turn:") } } ?: true
    }
    val messages = if (live == null) history else
        (history + CodexItem("live-prompt", "你", live.prompt, true) +
            live.items.withReplyStats(live.reply.takeUnless { live.running }))
            .distinctBy { it.id }
            .fold(mutableListOf<CodexItem>()) { acc, item ->
                // 同一段回复流式版与最终版 id 不同会重复显示代码：同文只留一份。
                if (item.isReply && item.text.isNotBlank() &&
                    acc.any { it.isReply && it.text.trim() == item.text.trim() }
                ) acc else acc.apply { add(item) }
            }
    val working = active?.running == true
    val busy = run?.running == true || loading || archiving
    val title = native?.title ?: "新对话"
    LaunchedEffect(title) { onTitleChanged(title) }
    LaunchedEffect(messages.size, live?.items?.lastOrNull()?.text?.length) {
        if (working && messages.isNotEmpty() && (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >=
            (messages.size - 2).coerceAtLeast(0)) list.scrollToItem(messages.lastIndex + if (cursor != null) 1 else 0)
    }

    LaunchedEffect(petDraft?.id, id, loading, installed) {
        val draft = petDraft?.takeIf { it.conversationId == id } ?: return@LaunchedEffect
        if (loading || !installed) return@LaunchedEffect
        try {
            draft.imageUri?.let { uri ->
                val image = withContext(Dispatchers.IO) { io.github.mangi.eta.ui.pet.loadPetComposerImage(context, uri) }
                petImages = (petImages + image).takeLast(4)
            }
            if (draft.text != null) {
                if (draft.submit && !busy && (native != null || restoredId == null)) {
                    CodexSessions.send(context, id, native, sessionCwd, draft.text)
                } else fillInput(draft.text)
            }
            io.github.mangi.eta.ui.pet.PetComposerInbox.acknowledge(draft.id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: context.getString(io.github.mangi.eta.R.string.pet_runtime_image_failed)
            io.github.mangi.eta.ui.pet.PetComposerInbox.acknowledge(draft.id)
        }
    }

    fun changeArchive(threadId: String, archive: Boolean) {
        archiving = true
        scope.launch {
            try {
                runInterruptible(Dispatchers.IO) { CodexSessions.archive(context, threadId, archive) }
                onArchiveChanged()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "无法更新归档状态。"
            } finally {
                archiving = false
            }
        }
    }

    val colors = MiuixTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val gradient = if (dark) listOf(Color(0xFF202C46), colors.surface, Color(0xFF262338))
        else listOf(Color(0xFFDAE5FB), Color(0xFFF6F8FE), Color(0xFFF1EDF8))
    val customBackground = !LocalAppearanceSettings.current.chatBackgroundImagePath.isNullOrBlank()
    Column(Modifier.fillMaxSize()
        .then(if (customBackground) Modifier else Modifier.background(Brush.verticalGradient(gradient)))
        .horizontalCutoutPadding().padding(top = topInset).navigationBarsPadding()
        .then(if (drawerOpen) Modifier else Modifier.imePadding()), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).widthIn(max = 760.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (messages.isEmpty() && !loading && error == null && active?.error == null) {
                CodexChatWelcome(
                    installed = installed,
                    cwd = sessionCwd,
                    sandbox = defaults.sandbox,
                    enabled = !busy,
                    onOpenSettings = onOpenSettings,
                    onBrowse = { browsing = true },
                    onSandbox = { showSandbox = true },
                    onHistory = onOpenHistory,
                    onPrompt = ::fillInput,
                )
            } else {
                LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (cursor != null) item(key = "older") {
                        TextButton("加载更早的消息", enabled = !loading, onClick = {
                            val threadId = restoredId
                            val older = cursor
                            if (threadId != null && older != null) scope.launch { load(threadId, older) }
                        })
                    }
                    items(messages, key = { it.id }) { entry ->
                        CodexMessage(entry, working && entry.id == live?.items?.lastOrNull()?.id, ::fillInput)
                    }
                    if (loading && history.isEmpty()) item { CodexNote("正在读取历史…") }
                    (error ?: active?.error)?.let { message ->
                        item(key = "message_error") {
                            CodexNote(message)
                            if (error != null) TextButton("重试读取", onClick = { revision++ })
                            if (active?.error != null) TextButton("恢复输入", onClick = { fillInput(active.prompt) })
                        }
                    }
                }
            }
            io.github.mangi.eta.ui.pet.RuntimeChatPetOverlay(engine = "codex", conversationId = id)
        }
        live?.approval?.let { request ->
            CodingCard {
                Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer { BasicComponent(title = request.title, summary = request.detail) }
                }
                Row(Modifier.padding(horizontal = 12.dp)) {
                    TextButton("拒绝", onClick = { CodexSessions.answer(request.id, false) })
                    TextButton("本次允许", onClick = { CodexSessions.answer(request.id, true) })
                }
            }
        }
        if (archived) {
            val threadId = restoredId
            TextButton("恢复到历史", enabled = !busy && threadId != null, onClick = {
                if (threadId != null) changeArchive(threadId, false)
            })
        } else if (installed) {
            AgentChatInputBar(
                conversationKey = id, input = "", isCompacting = false, contextUsage = AgentContextUsageUi(null, null),
                showContextUsage = false, hasMessages = messages.isNotEmpty(), isStreaming = working,
                reasoningEffort = ReasoningEffort.DEFAULT, availableReasoningEfforts = emptyList(),
                pendingImages = petImages, pendingFileReferences = emptyList(),
                fillInputText = fill, fillInputVersion = fillVersion,
                isEditingMessage = false, editHasLaterTurns = false, preserveFollowingMessages = false,
                onReasoningEffortChange = {}, onCompactContext = {}, canCompactContext = false,
                onSubmit = { input ->
                    if (!busy && input.isNotBlank()) {
                        notify()
                        CodexSessions.send(context, id, native, sessionCwd, input.trim(), petImages.map { it.dataUrl })
                        petImages = emptyList()
                    }
                },
                onStop = CodexSessions::stop,
                onAttachImage = {}, onRemoveImage = { removeId -> petImages = petImages.filterNot { it.id == removeId } }, onAttachFiles = {}, onAttachFolder = {},
                onAttachFilePath = {}, onRemoveFileReference = {}, onCancelMessageEdit = {},
                glassBackdrop = LocalGlassPageBackdrop.current, placeholderOverride = "给 Codex 发消息…",
                streamingPlaceholderOverride = "Codex 正在运行…",
                submitEnabled = !busy && (native != null || restoredId == null) && sessionCwd.isNotBlank(),
                allowSubmitWhileStreaming = false,
                inlineComposer = true,
                leadingActions = {
                    IconButton(onClick = { showActions = true }) {
                        Box(Modifier.size(34.dp).background(colors.surfaceContainerHigh, CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(rememberSymbolPainter(MiuixIcons.Symbol.Add), "会话操作",
                                Modifier.size(22.dp), tint = colors.onSurface)
                        }
                    }
                },
                modifier = Modifier.widthIn(max = 760.dp).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
    if (showActions) {
        GlassDialog(show = true, backdrop = currentGlassOverlayBackdrop(), title = "会话操作",
            onDismissRequest = { showActions = false }) {
            if (native == null) ArrowPreference(title = "项目目录", summary = sessionCwd, enabled = !busy,
                onClick = { showActions = false; browsing = true })
            ArrowPreference(title = "权限", summary = if (defaults.sandbox == "read-only") "只读" else "项目目录可写",
                enabled = !busy, onClick = { showActions = false; showSandbox = true })
            ArrowPreference(title = "设置", onClick = { showActions = false; onOpenSettings() })
            if (native != null) ArrowPreference(title = "归档", enabled = !busy,
                onClick = { showActions = false; changeArchive(native.id, true) })
        }
    }
    if (browsing) {
        val terminal = remember { TerminalExecutionContext.capture(context) }
        DirectoryBrowserDialog(
            show = true, title = "选择 Codex 项目目录", initialPath = cwd, shortcuts = emptyList(),
            list = { path -> withContext(Dispatchers.IO) {
                TerminalDirectoryBrowser(terminal).use { it.list(terminal.linuxEnvironment, path) }
            } },
            onDismiss = { browsing = false },
            onSelect = { path -> cwd = path; browsing = false },
        )
    }
    if (showSandbox) {
        GlassDialog(show = true, backdrop = currentGlassOverlayBackdrop(), title = "Codex 权限",
            onDismissRequest = { showSandbox = false }) {
            listOf("workspace-write" to "项目目录可写", "read-only" to "只读").forEach { (value, label) ->
                ArrowPreference(title = label, onClick = {
                    val updated = defaults.copy(sandbox = value)
                    try {
                        store.saveDefaults(updated)
                        defaults = updated
                    } catch (failure: Exception) {
                        error = failure.message ?: "无法保存权限设置。"
                    }
                    showSandbox = false
                })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodexChatWelcome(
    installed: Boolean,
    cwd: String,
    sandbox: String,
    enabled: Boolean,
    onOpenSettings: () -> Unit,
    onBrowse: () -> Unit,
    onSandbox: () -> Unit,
    onHistory: () -> Unit,
    onPrompt: (String) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CodingAgentIcon()
        Text("Codex", Modifier.padding(top = 6.dp), style = MiuixTheme.textStyles.title2)
        Text("OpenAI 的编程 Agent", color = colors.onSurfaceSecondary)
        if (!installed) {
            TextButton("前往 Codex 设置", onClick = onOpenSettings)
        } else {
            FlowRow(Modifier.padding(top = 4.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CodexWelcomeAction("Codex", { Icon(rememberSymbolPainter(MiuixIcons.Symbol.Processor), null, Modifier.size(16.dp)) },
                    enabled, onOpenSettings)
                CodexWelcomeAction(if (sandbox == "read-only") "只读" else "项目目录可写",
                    { Icon(rememberSymbolPainter(MiuixIcons.Symbol.Info), null, Modifier.size(16.dp)) }, enabled, onSandbox)
                CodexWelcomeAction(cwd.trimEnd('/').substringAfterLast('/').ifBlank { "/" },
                    { Icon(rememberSymbolPainter(MiuixIcons.Symbol.Folder), null, Modifier.size(16.dp)) }, enabled, onBrowse)
            }
            val prompts = listOf(
                Triple("讲讲这个项目", "结构、入口和运行", "帮我梳理这个项目的目录结构、主要入口和运行方式。"),
                Triple("找个 bug 修掉", "复现、修好再验证", "检查这个项目，找到一个能验证的 bug，修复它并运行相关验证。"),
                Triple("补几个测试", "挑最缺测试的地方", "检查项目的测试覆盖，给最需要的行为补充测试。"),
                Triple("看看最近的改动", "提交和本地修改", "查看最近的提交和本地改动，概括改动及需要复查的地方。"),
            )
            val icons = listOf(MiuixIcons.Symbol.Folder, MiuixIcons.Symbol.Document, MiuixIcons.Symbol.ListView, MiuixIcons.Symbol.Share)
            val accents = listOf(Color(0xFF367457), Color(0xFF9A732F), Color(0xFF735E98), Color(0xFF387B98))
            repeat(2) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    repeat(2) { column ->
                        val index = row * 2 + column
                        val (title, detail, prompt) = prompts[index]
                        Row(Modifier.weight(1f).heightIn(min = 62.dp)
                            .background(colors.onSurface.copy(alpha = 0.055f), RoundedCornerShape(20.dp))
                            .clickable(enabled = enabled, onClick = { onPrompt(prompt) })
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(33.dp).background(accents[index].copy(alpha = 0.15f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center) {
                                Icon(rememberSymbolPainter(icons[index]), null, Modifier.size(20.dp), tint = accents[index])
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(title, style = MiuixTheme.textStyles.body2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(detail, style = MiuixTheme.textStyles.footnote1, color = colors.onSurfaceSecondary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            ArrowPreference(title = "打开历史会话", onClick = onHistory,
                startAction = { Icon(rememberSymbolPainter(MiuixIcons.Symbol.Info), null, Modifier.size(19.dp)) })
        }
    }
}

@Composable
private fun CodexWelcomeAction(label: String, icon: @Composable () -> Unit, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.clickable(enabled = enabled, onClick = onClick).padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        icon()
        Text("$label ⌄", style = MiuixTheme.textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CodexMessage(entry: CodexItem, running: Boolean, onSuggestion: (String) -> Unit) {
    var open by remember(entry.id) { mutableStateOf(false) }
    val payload = entry.filePayload?.let { PresentedFilePayload.decode(it) }
    if (payload != null) {
        PresentedFileCard(entry.id, payload, assistantOverlay = false,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
    } else if (entry.isMessage) {
        val message = if (entry.title == "你") UserMessageUi(entry.id, entry.text)
        else AgentMessageUi(entry.id, entry.text, isStreaming = running, usage = entry.reply?.usage?.let {
            TokenUsageUi(inputTokens = it.input, outputTokens = it.output, cachedTokens = it.cached,
                reasoningTokens = it.reasoning, cacheWriteTokens = it.cacheWrite)
        })
        ChatMessageItem(message, onSuggestion, onRunTraceClick = {}, onOpenBrowser = {},
            showBrowserShortcut = false, messageActionsEnabled = false,
            isFinalResult = entry.reply != null,
            showModelWithoutUsage = true,
            modelDisplayName = entry.reply?.model?.takeIf { it.isNotBlank() })
    } else {
        CodingCard {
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
