package io.github.mangi.eta.ui.screens.ssh

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.ssh.SshAutoReconnectPolicy
import io.github.mangi.eta.agent.ssh.SshConnectError
import io.github.mangi.eta.agent.ssh.SshConnectException
import io.github.mangi.eta.agent.ssh.SshCredential
import io.github.mangi.eta.agent.ssh.SshForward
import io.github.mangi.eta.agent.ssh.SshLatency
import io.github.mangi.eta.agent.ssh.sshManagedStopCommand
import io.github.mangi.eta.agent.ssh.SshHost
import io.github.mangi.eta.agent.ssh.SshHostKeyPrompt
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.agent.ssh.SshSession
import io.github.mangi.eta.agent.terminal.TerminalKey
import io.github.mangi.eta.agent.terminal.TerminalKeyEncoder
import io.github.mangi.eta.agent.terminal.TerminalModifiers
import io.github.mangi.eta.agent.terminal.TerminalScreenBuffer
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.state.ConsoleFrame
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.glass.GlassDialog

/** SSH 主机的真实连接状态；界面只显示这里的状态，不做假状态。 */
internal enum class SshConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    FAILED,
}

internal data class SshHostConnectionState(
    val status: SshConnectionStatus = SshConnectionStatus.DISCONNECTED,
    val error: SshConnectError? = null,
    /** 最近一次建连实测耗时（毫秒）；未测过为 null。 */
    val latencyMs: Long? = null,
    /** 托管实例状态行（running/started:tmux/pid…）；非托管为 null。 */
    val managedStatus: String? = null,
    /** 已有实例隧道本地地址（127.0.0.1:端口）；未建隧道为 null。 */
    val forwardAddress: String? = null,
)

/** 每台主机终端页签上限（与本地终端多会话上限一致）。 */
internal const val SSH_MAX_TABS_PER_HOST = 6

/**
 * SSH 当前主机与会话的全局持有者（进程内单例）。
 *
 * - 当前主机选择（本机 = null / 某台 SSH 主机）、上次使用主机、启动自动连接开关
 *   存在普通 SharedPreferences 里（只有主机 id 与开关，不含地址与凭据）；
 * - 每台主机的终端会话与屏幕缓冲由这里持有，离开终端页不销毁，侧边栏与远程
 *   主机页看到的连接状态都是真实会话状态；断线后自动重连有限次；
 * - 主机指纹确认弹窗全局一份（[SshHostKeyPromptDialog] 挂在根层），侧边栏切换、
 *   启动自动连接、测试连接时都能弹出，不依赖当前页面。
 */
internal object SshConnectionManager {
    private const val PREFS_NAME = "ssh_ui_prefs"
    private const val KEY_SELECTED_HOST_ID = "selected_host_id"
    private const val KEY_LAST_USED_HOST_ID = "last_used_host_id"
    private const val KEY_AUTO_CONNECT_LAST = "auto_connect_last"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    // 每台主机多个终端页签：每个页签一条独立 SSH shell 会话（上限 6），
    // 页签之间互不影响，关一个不断其余；活动页签下标单独记录。
    private val controllers = mutableMapOf<String, MutableList<SshTerminalController>>()
    private val activeTabIndex = mutableMapOf<String, Int>()
    private var nextTabId = 1
    // 手动添加的端口转发各自持有一条专用 SSH 会话，停止转发即断开该会话。
    private val forwardSessions = mutableMapOf<String, Pair<SshSession, SshForward>>()
    private val _forwards = MutableStateFlow<List<Pair<String, SshForward>>>(emptyList())
    val forwards: StateFlow<List<Pair<String, SshForward>>> = _forwards.asStateFlow()
    private val _tabsVersion = MutableStateFlow(0)
    val tabsVersion: StateFlow<Int> = _tabsVersion.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var initialized = false

    @Volatile
    private var autoConnectDone = false

    private val _selectedHostId = MutableStateFlow<String?>(null)
    val selectedHostId: StateFlow<String?> = _selectedHostId.asStateFlow()

    private val _autoConnectLast = MutableStateFlow(false)
    val autoConnectLast: StateFlow<Boolean> = _autoConnectLast.asStateFlow()

    private val _states = MutableStateFlow<Map<String, SshHostConnectionState>>(emptyMap())
    val states: StateFlow<Map<String, SshHostConnectionState>> = _states.asStateFlow()

    /** 主机增删改后自增，侧边栏/列表据此重新读取主机清单。 */
    private val _hostsVersion = MutableStateFlow(0)
    val hostsVersion: StateFlow<Int> = _hostsVersion.asStateFlow()

    private val _hostKeyPrompt = MutableStateFlow<SshHostKeyPrompt?>(null)
    val hostKeyPrompt: StateFlow<SshHostKeyPrompt?> = _hostKeyPrompt.asStateFlow()

    @Volatile
    private var promptLatch: CountDownLatch? = null

    @Volatile
    private var promptAnswer = false

    /** 读取持久化的当前主机/开关。重复调用无副作用；选中的主机已不存在时回退本机。 */
    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val app = context.applicationContext
            appContext = app
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _autoConnectLast.value = prefs.getBoolean(KEY_AUTO_CONNECT_LAST, false)
            val selected = prefs.getString(KEY_SELECTED_HOST_ID, null)
            _selectedHostId.value = selected?.takeIf { id ->
                runCatching { SshHostStore(app).list().any { it.id == id } }
                    .getOrDefault(false)
            }
            initialized = true
        }
    }

    /** 应用启动时调用一次：开关打开且有上次使用主机时，选中并在后台连接它。 */
    fun initializeAndAutoConnect(context: Context) {
        initialize(context)
        if (autoConnectDone) return
        autoConnectDone = true
        val app = appContext ?: return
        // 逐台「自动连接」开关：打开应用时后台连接（不改变当前选中主机）。
        runCatching { SshHostStore(app).list() }.getOrDefault(emptyList())
            .filter { it.autoConnect }
            .forEach { ensureConnected(it.id) }
        if (!_autoConnectLast.value) return
        val lastUsed = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_USED_HOST_ID, null) ?: return
        val exists = runCatching { SshHostStore(app).list().any { it.id == lastUsed } }
            .getOrDefault(false)
        if (!exists) return
        selectHost(lastUsed, connect = true)
    }

    fun selectLocal() {
        _selectedHostId.value = null
        persistSelected(null)
    }

    /** 选中某台主机为当前终端主机；[connect] 为真时后台建立/复用会话。 */
    fun selectHost(hostId: String, connect: Boolean) {
        _selectedHostId.value = hostId
        persistSelected(hostId)
        if (connect) ensureConnected(hostId)
    }

    fun setAutoConnectLast(enabled: Boolean) {
        _autoConnectLast.value = enabled
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_AUTO_CONNECT_LAST, enabled)?.apply()
    }

    fun statusOf(hostId: String): SshHostConnectionState =
        _states.value[hostId] ?: SshHostConnectionState()

    /** 取（或建）某台主机活动页签的终端控制器；会话与画面跨页面保持。 */
    fun controllerFor(context: Context, hostId: String): SshTerminalController {
        initialize(context)
        val app = appContext ?: context.applicationContext
        return synchronized(controllers) {
            val tabs = controllers.getOrPut(hostId) { mutableListOf() }
            if (tabs.isEmpty()) {
                tabs += SshTerminalController(app, hostId, nextTabId++)
            }
            tabs[activeTabIndex[hostId]?.coerceIn(0, tabs.lastIndex) ?: 0]
        }
    }

    /** 某台主机的全部页签（快照）；配合 [tabsVersion] 刷新界面。 */
    fun tabsFor(hostId: String): List<SshTerminalController> =
        synchronized(controllers) { controllers[hostId]?.toList().orEmpty() }

    fun activeTab(hostId: String): Int =
        synchronized(controllers) {
            val size = controllers[hostId]?.size ?: 0
            if (size == 0) 0 else (activeTabIndex[hostId] ?: 0).coerceIn(0, size - 1)
        }

    fun selectTab(hostId: String, index: Int) {
        synchronized(controllers) { activeTabIndex[hostId] = index }
        _tabsVersion.update { it + 1 }
    }

    /** 新建页签并切过去；已达上限返回 null（界面提示，不静默失败）。 */
    fun createTab(context: Context, hostId: String): SshTerminalController? {
        initialize(context)
        val app = appContext ?: context.applicationContext
        val created = synchronized(controllers) {
            val tabs = controllers.getOrPut(hostId) { mutableListOf() }
            if (tabs.size >= SSH_MAX_TABS_PER_HOST) {
                null
            } else {
                SshTerminalController(app, hostId, nextTabId++).also {
                    tabs += it
                    activeTabIndex[hostId] = tabs.lastIndex
                }
            }
        }
        if (created != null) {
            _tabsVersion.update { it + 1 }
            created.ensureConnected()
        }
        return created
    }

    /** 关闭页签（断开其会话）；只剩一个时关闭等于断开该页签但保留页签位。 */
    fun closeTab(hostId: String, index: Int) {
        val removed = synchronized(controllers) {
            val tabs = controllers[hostId] ?: return
            if (index !in tabs.indices) return
            val controller = tabs.removeAt(index)
            val active = activeTabIndex[hostId] ?: 0
            activeTabIndex[hostId] = when {
                tabs.isEmpty() -> 0
                index < active -> active - 1
                else -> active.coerceAtMost(tabs.lastIndex)
            }
            controller
        }
        removed.close()
        _tabsVersion.update { it + 1 }
    }

    private fun existingController(hostId: String): SshTerminalController? {
        val app = appContext ?: return null
        return controllerFor(app, hostId)
    }

    /** 后台连接活动页签（已连接/连接中则复用现有会话，不重复建连）。 */
    fun ensureConnected(hostId: String) {
        existingController(hostId)?.ensureConnected()
    }

    fun disconnect(hostId: String) {
        synchronized(controllers) { controllers[hostId]?.toList() }
            ?.forEach { it.disconnect() }
    }

    fun reconnect(hostId: String) {
        existingController(hostId)?.reconnect()
    }

    fun notifyHostsChanged() {
        _hostsVersion.update { it + 1 }
    }

    /** 主机被删除后清理其会话与选择，避免指向不存在的主机。 */
    fun onHostDeleted(hostId: String) {
        synchronized(controllers) {
            activeTabIndex.remove(hostId)
            controllers.remove(hostId)
        }?.forEach { it.close() }
        synchronized(forwardSessions) {
            forwardSessions.keys.filter { it.startsWith("$hostId:") }.toList()
        }.forEach { key -> removeForward(key) }
        _tabsVersion.update { it + 1 }
        _states.update { it - hostId }
        if (_selectedHostId.value == hostId) selectLocal()
        val app = appContext
        if (app != null) {
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getString(KEY_LAST_USED_HOST_ID, null) == hostId) {
                prefs.edit().remove(KEY_LAST_USED_HOST_ID).apply()
            }
        }
        notifyHostsChanged()
    }

    internal fun updateState(hostId: String, state: SshHostConnectionState) {
        _states.update { it + (hostId to state) }
    }

    internal fun markUsed(hostId: String) {
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putString(KEY_LAST_USED_HOST_ID, hostId)?.apply()
    }

    private fun persistSelected(hostId: String?) {
        val editor = appContext
            ?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit() ?: return
        if (hostId == null) editor.remove(KEY_SELECTED_HOST_ID)
        else editor.putString(KEY_SELECTED_HOST_ID, hostId)
        editor.apply()
    }

    /**
     * 在连接线程阻塞等用户确认指纹；超时或弹窗被关自动拒绝，绝不默认信任。
     * 全局同一时间只处理一个确认，后到者排队等前一个结束。
     */
    internal fun awaitHostKeyDecision(prompt: SshHostKeyPrompt): Boolean {
        synchronized(this) {
            val latch = CountDownLatch(1)
            promptLatch = latch
            promptAnswer = false
            _hostKeyPrompt.value = prompt
            val answered = runCatching {
                latch.await(PROMPT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            }.getOrDefault(false)
            _hostKeyPrompt.value = null
            promptLatch = null
            return answered && promptAnswer
        }
    }

    fun answerHostKeyPrompt(accepted: Boolean) {
        promptAnswer = accepted
        _hostKeyPrompt.value = null
        promptLatch?.countDown()
    }

    /**
     * 测试连接（真实握手 + 认证，不进终端）。[onResult] 在主线程回调：
     * 成功为 null，失败为分类错误；用户新确认的指纹经 [onFingerprintAccepted] 回传，
     * 由调用方决定落盘（已保存主机直接存，未保存的等保存后再存）。
     */
    fun testConnection(
        host: SshHost,
        credential: SshCredential,
        onFingerprintAccepted: (keyType: String?, fingerprint: String) -> Unit,
        onResult: (SshConnectError?, SshLatency?) -> Unit,
    ) {
        scope.launch(Dispatchers.IO) {
            val session = SshSession(
                host = host,
                credential = credential,
                hostKeyDecision = { prompt -> awaitHostKeyDecision(prompt) },
                onHostKeyAccepted = onFingerprintAccepted,
            )
            var latency: SshLatency? = null
            val error = try {
                latency = session.testConnection()
                null
            } catch (failure: SshConnectException) {
                failure.kind
            } catch (_: Exception) {
                SshConnectError.GENERIC
            }
            withContext(Dispatchers.Main) { onResult(error, latency) }
        }
    }

    /**
     * 为 exec/SFTP 面板构造一条未连接的远程会话（指纹确认走全局弹窗，
     * 确认后落盘绑定目标）；主机不存在返回 null。调用方在 IO 线程
     * connectSessionOnly 后使用并负责 close。
     */
    fun remoteSession(context: Context, hostId: String): Pair<SshHost, SshSession>? {
        initialize(context)
        val app = appContext ?: context.applicationContext
        val store = SshHostStore(app)
        val (host, credential) = runCatching { store.get(hostId) }.getOrNull() ?: return null
        val session = SshSession(
            host = host,
            credential = credential,
            hostKeyDecision = { prompt -> awaitHostKeyDecision(prompt) },
            onHostKeyAccepted = { keyType, fingerprint ->
                runCatching {
                    store.updateKnownHostKey(hostId, keyType, fingerprint, host.host, host.port)
                }
                notifyHostsChanged()
            },
        )
        return host to session
    }

    /**
     * 添加一条手动端口转发（专用会话持有，绑 127.0.0.1）。
     * [onResult] 主线程回调：成功为实际转发，失败为分类错误。
     */
    fun addForward(
        context: Context,
        hostId: String,
        forward: SshForward,
        onResult: (SshForward?, SshConnectError?) -> Unit,
    ) {
        val key = "$hostId:${forward.localPort}"
        if (synchronized(forwardSessions) { forwardSessions.containsKey(key) }) {
            onResult(null, SshConnectError.MODE_SETUP_FAILED)
            return
        }
        val pair = remoteSession(context, hostId)
        if (pair == null) {
            onResult(null, SshConnectError.GENERIC)
            return
        }
        val (_, session) = pair
        scope.launch(Dispatchers.IO) {
            try {
                session.connectSessionOnly(prepareMode = false)
                val assigned = session.addLocalForward(forward)
                synchronized(forwardSessions) {
                    forwardSessions["$hostId:${assigned.localPort}"] = session to assigned
                }
                publishForwards()
                withContext(Dispatchers.Main) { onResult(assigned, null) }
            } catch (failure: SshConnectException) {
                session.close()
                withContext(Dispatchers.Main) { onResult(null, failure.kind) }
            } catch (_: Exception) {
                session.close()
                withContext(Dispatchers.Main) { onResult(null, SshConnectError.GENERIC) }
            }
        }
    }

    fun removeForward(key: String) {
        val pair = synchronized(forwardSessions) { forwardSessions.remove(key) } ?: return
        pair.first.close()
        publishForwards()
    }

    private fun publishForwards() {
        _forwards.value = synchronized(forwardSessions) {
            forwardSessions.map { (key, pair) -> key.substringBefore(':') to pair.second }
        }
    }

    private const val PROMPT_TIMEOUT_SECONDS = 120L
}

/** 全局主机指纹确认弹窗，挂在应用根层；任何连接入口触发都能显示。 */
@Composable
internal fun SshHostKeyPromptDialog() {
    val prompt by SshConnectionManager.hostKeyPrompt.collectAsState()
    val current = prompt ?: return
    GlassDialog(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        title = stringResource(
            if (current.changed) R.string.ssh_host_key_changed_title
            else R.string.ssh_host_key_first_title,
        ),
        // 弹窗同时显示主机名、地址与指纹：用户核对的是「哪台机器的哪把钥匙」，
        // 不是一串孤立的指纹。等待确认期间没有打开的连接（探针已断开），
        // 不消耗连接超时，慢慢核对也不会被服务器掐断。
        summary = stringResource(
            if (current.changed) R.string.ssh_host_key_changed_target_message
            else R.string.ssh_host_key_first_target_message,
            current.hostName.ifBlank { current.host },
            current.host,
            current.port,
            current.keyType.orEmpty(),
            current.fingerprint,
            current.previousFingerprint.orEmpty(),
        ),
        // 指纹确认不允许点外部关闭误触；只能明确选择信任或取消（默认取消）。
        onDismissRequest = { SshConnectionManager.answerHostKeyPrompt(false) },
    ) {
        DialogActions(
            confirmText = stringResource(
                if (current.changed) R.string.ssh_host_key_trust_new
                else R.string.ssh_host_key_trust,
            ),
            destructive = current.changed,
            onCancel = { SshConnectionManager.answerHostKeyPrompt(false) },
            onConfirm = { SshConnectionManager.answerHostKeyPrompt(true) },
        )
    }
}

/**
 * 一台 SSH 主机的终端会话状态持有者：连接、输出喂屏、输入编码、断线自动重连。
 * 由 [SshConnectionManager] 持有，离开终端页不销毁（会话保持）；凭据不经过界面状态。
 */
internal class SshTerminalController(
    context: Context,
    private val hostId: String,
    val tabId: Int = 0,
) {
    private val store = SshHostStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bufferLock = Any()
    private var buffer = TerminalScreenBuffer(DEFAULT_COLS, DEFAULT_ROWS, SCROLLBACK_LINES)
    private var themeColors = 0xFF000000L to 0xFFFFFFFFL

    var status by mutableStateOf(SshConnectionStatus.DISCONNECTED)
        private set
    var error by mutableStateOf<SshConnectError?>(null)
        private set
    var hostNotFound by mutableStateOf(false)
        private set
    var frame by mutableStateOf(ConsoleFrame())
        private set
    var hostTitle by mutableStateOf("")
        private set
    var hostTarget by mutableStateOf("")
        private set

    @Volatile
    private var session: SshSession? = null

    @Volatile
    private var connecting = false

    @Volatile
    private var closedByUser = false

    /**
     * 自动重连总上限：窗口内最多 3 次，连接成功不清零（防连上立刻退出的
     * 无限循环），稳定连接满 60 秒后断线才给新窗口。手动连接/断开清零。
     */
    private val reconnectPolicy = SshAutoReconnectPolicy()

    /** 连接代次：手动断开/重连时递增，旧会话的迟到回调据此作废。 */
    @Volatile
    private var connectGeneration = 0

    /** 连接建立前/断线瞬间敲的输入先排队，连上后按序真发送，不静默丢弃。 */
    private val pendingInput = ArrayDeque<String>()

    private var lastCols = DEFAULT_COLS
    private var lastRows = DEFAULT_ROWS
    private var gridReady = false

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
            ensureConnected()
            return
        }
        if (sizeChanged) {
            synchronized(bufferLock) { buffer.resize(cols, rows) }
            session?.resize(cols, rows)
            flushFrame()
        }
    }

    /** 未连接时建立连接；已连接/连接中直接复用（会话保持）。 */
    fun ensureConnected() {
        // 已有会话对象就复用：isConnected 瞬时为 false 时新建会话会让两条 shell
        // 同时往同一画面输出（欢迎信息重复）且输入写进旧会话。真断线由
        // onSessionClosed 清掉 session 后再走自动/手动重连。
        if (connecting || session != null) return
        closedByUser = false
        reconnectPolicy.reset()
        connect(autoReconnect = false)
    }

    fun reconnect() {
        if (connecting) return
        reconnectPolicy.reset()
        connectGeneration += 1
        session?.close()
        session = null
        closedByUser = false
        // 手动重连开新 shell：清掉旧画面，欢迎信息只出现一次，不与上一会话叠刷。
        synchronized(bufferLock) {
            buffer = TerminalScreenBuffer(lastCols, lastRows, SCROLLBACK_LINES).also {
                it.defaultForeground = themeColors.first
                it.defaultBackground = themeColors.second
            }
        }
        flushFrame()
        connect(autoReconnect = false)
    }

    fun disconnect() {
        synchronized(pendingInput) { pendingInput.clear() }
        closedByUser = true
        reconnectPolicy.reset()
        connectGeneration += 1
        session?.close()
        session = null
        setStatus(SshConnectionStatus.DISCONNECTED, null)
    }

    /** 主机被删除时彻底关闭；之后控制器不再复用。 */
    fun close() {
        synchronized(pendingInput) { pendingInput.clear() }
        closedByUser = true
        reconnectPolicy.reset()
        connectGeneration += 1
        session?.close()
        session = null
    }

    fun sendText(text: String, modifiers: TerminalModifiers) {
        writeOrQueue(TerminalKeyEncoder.text(text, modifiers))
    }

    fun sendKey(key: TerminalKey, modifiers: TerminalModifiers) {
        val applicationCursorKeys = synchronized(bufferLock) { buffer.applicationCursorKeys }
        writeOrQueue(TerminalKeyEncoder.key(key, modifiers, applicationCursorKeys))
    }

    fun paste(text: String) {
        val bracketed = synchronized(bufferLock) { buffer.bracketedPaste }
        writeOrQueue(TerminalKeyEncoder.paste(text, bracketed))
    }

    private fun writeOrQueue(encoded: String) {
        if (encoded.isEmpty()) return
        val current = session
        if (current != null && current.isConnected) {
            current.write(encoded)
            return
        }
        synchronized(pendingInput) {
            if (pendingInput.size < MAX_PENDING_INPUT) pendingInput.addLast(encoded)
        }
        if (!closedByUser) ensureConnected()
    }

    private fun flushPendingInput(target: SshSession) {
        val queued = synchronized(pendingInput) {
            pendingInput.toList().also { pendingInput.clear() }
        }
        queued.forEach { target.write(it) }
    }

    fun setThemeColors(foreground: Long, background: Long) {
        synchronized(bufferLock) {
            themeColors = foreground to background
            buffer.defaultForeground = foreground
            buffer.defaultBackground = background
        }
    }

    @Volatile
    private var lastHost: SshHost? = null

    @Volatile
    private var connectStartedAtMs: Long = 0L

    private fun setStatus(next: SshConnectionStatus, nextError: SshConnectError?) {
        status = next
        error = nextError
        val current = session
        SshConnectionManager.updateState(
            hostId,
            SshHostConnectionState(
                status = next,
                error = nextError,
                latencyMs = if (next == SshConnectionStatus.CONNECTED && connectStartedAtMs > 0) {
                    System.currentTimeMillis() - connectStartedAtMs
                } else {
                    SshConnectionManager.statusOf(hostId).latencyMs
                },
                managedStatus = current?.managedStatus,
                forwardAddress = current?.activeForward?.localAddress,
            ),
        )
    }

    /** 停止托管实例（tmux 会话/pid 进程）；结果经 [onResult] 回主线程。 */
    fun stopManagedInstance(onResult: (String?) -> Unit) {
        val host = lastHost
        val current = session
        if (host == null || current == null || !current.isSessionConnected) {
            onResult(null)
            return
        }
        scope.launch(Dispatchers.IO) {
            val line = runCatching {
                current.exec(sshManagedStopCommand(host), timeoutMs = 15_000)
                    .stdout.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (line != null) setStatus(status, error)
                onResult(line)
            }
        }
    }

    private fun connect(autoReconnect: Boolean) {
        if (connecting) return
        connecting = true
        hostNotFound = false
        setStatus(SshConnectionStatus.CONNECTING, null)
        val cols = lastCols
        val rows = lastRows
        scope.launch(Dispatchers.IO) {
            try {
                val record = runCatching { store.get(hostId) }.getOrNull()
                if (record == null) {
                    withContext(Dispatchers.Main) {
                        hostNotFound = true
                        setStatus(SshConnectionStatus.FAILED, SshConnectError.GENERIC)
                    }
                    return@launch
                }
                val (host, credential) = record
                lastHost = host
                connectStartedAtMs = System.currentTimeMillis()
                withContext(Dispatchers.Main) {
                    hostTitle = host.name
                    hostTarget = host.target
                }
                val newSession = SshSession(
                    host = host,
                    credential = credential,
                    hostKeyDecision = { prompt ->
                        SshConnectionManager.awaitHostKeyDecision(prompt)
                    },
                    onHostKeyAccepted = { keyType, fingerprint ->
                        // 指纹绑定本次连接的目标落盘；期间地址被改过则存储层拒绝写入。
                        runCatching {
                            store.updateKnownHostKey(
                                hostId, keyType, fingerprint, host.host, host.port,
                            )
                        }
                        SshConnectionManager.notifyHostsChanged()
                    },
                )
                session?.takeIf { it !== newSession }?.close()
                session = newSession
                val generation = connectGeneration
                newSession.connect(
                    cols = cols,
                    rows = rows,
                    onOutput = { chunk -> onOutput(newSession, chunk) },
                    onClosed = { onSessionClosed(newSession, generation) },
                    // 自动重连不重复执行启动命令（防副作用命令被反复跑）；
                    // cd 与 tmux 接入仍执行。手动连接才跑启动命令。
                    includeStartupCommand = !autoReconnect,
                )
                // 连接成功不清零重连计数：连上立刻退出时计数继续累积，
                // 窗口内总上限 3 次后停下；稳定满 60 秒由策略在断线时清零。
                reconnectPolicy.onConnected(System.currentTimeMillis())
                SshConnectionManager.markUsed(hostId)
                withContext(Dispatchers.Main) {
                    if (!closedByUser && newSession.isConnected) {
                        setStatus(SshConnectionStatus.CONNECTED, null)
                    } else if (!closedByUser &&
                        status == SshConnectionStatus.CONNECTING
                    ) {
                        setStatus(SshConnectionStatus.DISCONNECTED, null)
                    }
                }
                // 连接期间网格尺寸可能已变化，补一次同步。
                newSession.resize(lastCols, lastRows)
                flushPendingInput(newSession)
            } catch (failure: SshConnectException) {
                session = null
                // 自动重连尝试本身失败（网络类）同样受窗口总上限约束；
                // 认证/指纹/私钥类失败重试无意义，直接停下报错。
                if (autoReconnect && !closedByUser &&
                    failure.kind in RETRYABLE_ERRORS &&
                    reconnectPolicy.onAutoConnectFailure(System.currentTimeMillis())
                ) {
                    scheduleAutoReconnect()
                } else {
                    withContext(Dispatchers.Main) {
                        setStatus(SshConnectionStatus.FAILED, failure.kind)
                    }
                }
            } catch (_: Exception) {
                session = null
                withContext(Dispatchers.Main) {
                    setStatus(SshConnectionStatus.FAILED, SshConnectError.GENERIC)
                }
            } finally {
                connecting = false
            }
        }
    }

    private fun onOutput(source: SshSession, chunk: ByteArray) {
        // 已被替换的旧会话迟到输出不再喂屏，避免欢迎信息/提示符重复刷。
        if (session !== source) return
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

    private fun onSessionClosed(closedSession: SshSession, generation: Int) {
        flushFrame()
        scope.launch(Dispatchers.Main) {
            if (closedByUser) return@launch
            // 旧会话（已被手动断开/重连取代）的迟到回调不能触发重连。
            if (generation != connectGeneration || session !== closedSession) return@launch
            if (status != SshConnectionStatus.CONNECTED &&
                status != SshConnectionStatus.CONNECTING
            ) {
                return@launch
            }
            session = null
            // 意外断线（含连上立刻退出）：窗口内最多自动重连 3 次，
            // 计数不因连接成功清零；到上限后停在断开状态，由用户手动重连。
            if (reconnectPolicy.onSessionClosed(System.currentTimeMillis())) {
                scheduleAutoReconnect()
            } else {
                setStatus(SshConnectionStatus.DISCONNECTED, null)
            }
        }
    }

    /** 按已用次数递增间隔安排下一次自动重连；等待期间手动断开/重连则作废。 */
    private fun scheduleAutoReconnect() {
        val generation = connectGeneration
        scope.launch(Dispatchers.Main) {
            setStatus(SshConnectionStatus.CONNECTING, null)
            delay(AUTO_RECONNECT_DELAY_MS * reconnectPolicy.attempts.coerceAtLeast(1))
            if (!closedByUser && generation == connectGeneration && session == null) {
                connect(autoReconnect = true)
            }
        }
    }

    private companion object {
        const val DEFAULT_COLS = 80
        const val DEFAULT_ROWS = 24
        const val SCROLLBACK_LINES = 1000
        const val FLUSH_INTERVAL_MS = 50L
        const val SYNCHRONIZED_OUTPUT_TIMEOUT_MS = 200L
        const val AUTO_RECONNECT_DELAY_MS = 3_000L
        const val MAX_PENDING_INPUT = 256
        // 自动重连只重试网络类失败；认证/指纹/私钥/协商失败重试不会变好。
        val RETRYABLE_ERRORS = setOf(
            SshConnectError.TIMEOUT,
            SshConnectError.DNS_FAILED,
            SshConnectError.CONNECTION_REFUSED,
            SshConnectError.NETWORK_UNREACHABLE,
            SshConnectError.CONNECTION_CLOSED,
            SshConnectError.GENERIC,
        )
    }
}
