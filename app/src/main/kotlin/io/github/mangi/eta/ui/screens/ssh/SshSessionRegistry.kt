package io.github.mangi.eta.ui.screens.ssh

/**
 * SSH 会话注册表 + 连接状态机（候选4增量深化）。
 *
 * [SshControllerRegistry] 把「每台主机多个终端页签、活动页签下标、页签上限、
 * 关闭后活动下标修正」这套纯簿记从 [SshConnectionManager] 里抽出来，
 * 泛型于控制器类型：生产传 SshTerminalController，测试可传 fake adapter
 * （见 [FakeSshSessionAdapter]），不必真建 SSH 会话就能验页签状态机。
 * 线程约定与抽取前一致：调用方在同一把锁内调用（Manager 用 synchronized(registry)）。
 */
internal class SshControllerRegistry<T>(
    private val maxTabsPerHost: Int,
) {
    private val controllers = mutableMapOf<String, MutableList<T>>()
    private val activeTabIndex = mutableMapOf<String, Int>()
    private var nextTabId = 1

    /** 下一个页签 id（自增，与抽取前 Manager 的 nextTabId 语义一致）。 */
    fun nextId(): Int = nextTabId++

    /** 取活动页签；没有页签时用 [factory] 建第一个（id 由注册表分配）。 */
    fun activeOrCreate(hostId: String, factory: (Int) -> T): T {
        val tabs = controllers.getOrPut(hostId) { mutableListOf() }
        if (tabs.isEmpty()) {
            tabs += factory(nextId())
        }
        return tabs[activeTabIndex[hostId]?.coerceIn(0, tabs.lastIndex) ?: 0]
    }

    fun tabsFor(hostId: String): List<T> = controllers[hostId]?.toList().orEmpty()

    fun activeIndex(hostId: String): Int {
        val size = controllers[hostId]?.size ?: 0
        return if (size == 0) 0 else (activeTabIndex[hostId] ?: 0).coerceIn(0, size - 1)
    }

    fun selectTab(hostId: String, index: Int) {
        activeTabIndex[hostId] = index
    }

    /** 新建页签并切过去；已达上限返回 null。 */
    fun createTab(hostId: String, factory: (Int) -> T): T? {
        val tabs = controllers.getOrPut(hostId) { mutableListOf() }
        if (tabs.size >= maxTabsPerHost) return null
        return factory(nextId()).also {
            tabs += it
            activeTabIndex[hostId] = tabs.lastIndex
        }
    }

    /** 移除页签并修正活动下标；下标无效返回 null。关闭动作由调用方执行。 */
    fun removeTab(hostId: String, index: Int): T? {
        val tabs = controllers[hostId] ?: return null
        if (index !in tabs.indices) return null
        val removed = tabs.removeAt(index)
        val active = activeTabIndex[hostId] ?: 0
        activeTabIndex[hostId] = when {
            tabs.isEmpty() -> 0
            index < active -> active - 1
            else -> active.coerceAtMost(tabs.lastIndex)
        }
        return removed
    }

    /** 整台主机下线：移除全部页签与活动下标，返回被移除的控制器供调用方关闭。 */
    fun removeHost(hostId: String): List<T> {
        activeTabIndex.remove(hostId)
        return controllers.remove(hostId).orEmpty()
    }
}

/** SSH 连接状态机事件；界面状态只经 [sshConnectionTransition] 迁移。 */
internal enum class SshConnectionEvent {
    CONNECT_REQUESTED,
    CONNECTED,
    FAILED,
    DISCONNECT_REQUESTED,
    CLOSED,
}

/**
 * 连接状态迁移表：与抽取前各调用点直接赋值的可达状态逐一对应
 * （重连时 CONNECTED/FAILED 也可再进 CONNECTING，断开后可再连接）。
 * Manager 的 updateState 经此表落状态；本批迁移表与原可达状态一致，
 * 后续要收紧非法迁移只改这一张表。
 */
internal fun sshConnectionTransition(
    current: SshConnectionStatus,
    event: SshConnectionEvent,
): SshConnectionStatus = when (event) {
    SshConnectionEvent.CONNECT_REQUESTED -> SshConnectionStatus.CONNECTING
    // 已连接的迟到确认也保持已连接；其余状态收到确认同样落到已连接，
    // 与抽取前直接赋值的可达状态一致，不在这里新加拦截。
    SshConnectionEvent.CONNECTED -> SshConnectionStatus.CONNECTED
    SshConnectionEvent.FAILED -> SshConnectionStatus.FAILED
    SshConnectionEvent.DISCONNECT_REQUESTED, SshConnectionEvent.CLOSED ->
        SshConnectionStatus.DISCONNECTED
}

/** 由目标状态反推事件，供仍按整份状态写入的调用点走同一张迁移表。 */
internal fun sshConnectionEventFor(target: SshConnectionStatus): SshConnectionEvent = when (target) {
    SshConnectionStatus.CONNECTING -> SshConnectionEvent.CONNECT_REQUESTED
    SshConnectionStatus.CONNECTED -> SshConnectionEvent.CONNECTED
    SshConnectionStatus.FAILED -> SshConnectionEvent.FAILED
    SshConnectionStatus.DISCONNECTED -> SshConnectionEvent.DISCONNECT_REQUESTED
}

/**
 * 会话 adapter seam：注册表与状态机只依赖这组最小动作。
 * 生产的 SshTerminalController 暂不实现它（增量深化，不硬拆巨文件），
 * fake adapter 供单测与后续迁移使用。
 */
internal interface SshSessionAdapter {
    val isConnected: Boolean
    fun ensureConnected()
    fun disconnect()
    fun close()
}

/** 记录调用的 fake adapter：单测页签/状态机时替代真 SSH 会话。 */
internal class FakeSshSessionAdapter(
    override var isConnected: Boolean = false,
) : SshSessionAdapter {
    val calls = mutableListOf<String>()
    override fun ensureConnected() {
        calls += "ensureConnected"
        isConnected = true
    }
    override fun disconnect() {
        calls += "disconnect"
        isConnected = false
    }
    override fun close() {
        calls += "close"
        isConnected = false
    }
}
