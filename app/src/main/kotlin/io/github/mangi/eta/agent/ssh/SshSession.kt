package io.github.mangi.eta.agent.ssh

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.InetSocketAddress
import java.net.PortUnreachableException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.Security
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.bouncycastle.jce.provider.BouncyCastleProvider

/** 首次连接或指纹变更时交给界面确认的主机指纹信息。 */
internal data class SshHostKeyPrompt(
    val keyType: String?,
    val fingerprint: String,
    /** 非空表示与此前确认过的指纹不一致（强警告）；为空表示首次连接（TOFU）。 */
    val previousFingerprint: String?,
    /** 弹窗必须同时显示主机名与地址，避免用户对错目标点信任。 */
    val hostName: String = "",
    val host: String = "",
    val port: Int = 22,
) {
    val changed: Boolean get() = previousFingerprint != null
}

/** 连接失败分类；界面按分类显示本地化文案，原始异常信息不直接展示，避免带出目标细节。 */
internal enum class SshConnectError {
    AUTH_FAILED,
    HOST_KEY_REJECTED,
    HOST_KEY_CHANGED_REJECTED,
    TIMEOUT,
    DNS_FAILED,
    CONNECTION_REFUSED,
    ALGORITHM_NEGOTIATION,
    PRIVATE_KEY_INVALID,
    /** 网络不可达（无路由/端口不可达），与连接拒绝分开提示。 */
    NETWORK_UNREACHABLE,
    /** 握手/认证途中服务器提前断开（EOF、被远端关闭）。 */
    CONNECTION_CLOSED,
    /** 指纹尚未被用户信任（工具调用不弹窗，直接拒绝并提示先在界面连接确认）。 */
    HOST_KEY_UNTRUSTED,
    /** 托管实例启动或已有实例隧道建立失败。 */
    MODE_SETUP_FAILED,
    /** 本机还没存这台主机的凭据（多为备份恢复后待补填），连接前直接拒绝。 */
    CREDENTIAL_PENDING,
    GENERIC,
}

/** 测试连接实测延迟：TCP 建连与 SSH 握手+认证分别计时（毫秒）。 */
internal data class SshLatency(val tcpMs: Long, val handshakeMs: Long) {
    val totalMs: Long get() = tcpMs + handshakeMs
}

/** 一条远程 exec 命令的结果；输出已按字节上限截断，[truncated] 标记是否丢弃过。 */
internal data class SshExecResult(
    val stdout: String,
    val stderr: String,
    val exitCode: Int?,
    val timedOut: Boolean,
    val truncated: Boolean,
)

/** SFTP 目录条目（不含凭据与内容）。 */
internal data class SshSftpEntry(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedAtSeconds: Long,
)

/** 一条本地端口转发（绑 127.0.0.1）的描述。 */
internal data class SshForward(
    val localPort: Int,
    val remoteHost: String,
    val remotePort: Int,
) {
    val localAddress: String get() = "127.0.0.1:$localPort"
}

internal class SshConnectException(val kind: SshConnectError) : Exception(kind.name)

/**
 * 一条 SSH 远程终端会话（mwiede/jsch，BSD 许可）：PTY shell 通道 + 窗口尺寸同步。
 *
 * 安全约束：
 * - 主机指纹 TOFU：首次连接把指纹交给 [hostKeyDecision] 让用户确认，确认后经
 *   [onHostKeyAccepted] 保存；指纹变更同样走确认但标记 changed，界面强警告且默认取消，
 *   用户不确认绝不继续连接（StrictHostKeyChecking=ask，不做静默接受）。
 * - 凭据只传给 JSch 本身，不写日志、不进异常信息；失败只抛分类枚举。
 * - 指纹确认与连接超时解耦：首次/变更指纹时先以探针连接拿到指纹并立即断开，
 *   在没有任何打开的 socket 时等用户确认（不占 15 秒握手超时、服务器也不会
 *   因登录宽限期掐断），确认后再以完整超时重新连接并核对指纹未被中途替换。
 * - [connect] 与 [hostKeyDecision] 在调用方线程阻塞执行，界面应在 IO 线程调用。
 */
internal class SshSession(
    private val host: SshHost,
    private val credential: SshCredential,
    private val hostKeyDecision: (SshHostKeyPrompt) -> Boolean,
    private val onHostKeyAccepted: (keyType: String?, fingerprint: String) -> Unit,
) : AutoCloseable {

    @Volatile
    private var jsch: JSch? = null

    @Volatile
    private var session: Session? = null

    @Volatile
    private var channel: ChannelShell? = null

    @Volatile
    private var stdin: OutputStream? = null

    private val closed = AtomicBoolean(false)
    private val closeNotified = AtomicBoolean(false)

    /** 本次连接服务器实际出示的主机公钥（类型 + 指纹），由 HostKeyRepository 记录。 */
    @Volatile
    private var presentedKeyType: String? = null

    @Volatile
    private var presentedFingerprint: String? = null

    @Volatile
    private var hostKeyPromptRejected: SshHostKeyPrompt? = null

    /** 探针连接捕获、等待在 socket 关闭后询问用户的指纹确认。 */
    @Volatile
    private var pendingHostKeyPrompt: SshHostKeyPrompt? = null

    @Volatile
    private var hostKeyAcceptedByUser = false

    /** 用户在本实例内已确认过的指纹；压缩回退重试时同一指纹不再重复弹窗。 */
    @Volatile
    private var acceptedFingerprint: String? = null

    @Volatile
    private var acceptedKeyType: String? = null

    val isConnected: Boolean
        get() = !closed.get() && session?.isConnected == true && channel?.isConnected == true

    /** 底层 SSH 会话是否已连（exec/SFTP/转发不依赖 shell 通道）。 */
    val isSessionConnected: Boolean
        get() = !closed.get() && session?.isConnected == true

    /** 托管实例确保运行后远程回的状态行（如 running:tmux:baize-xxx）；未托管为 null。 */
    @Volatile
    var managedStatus: String? = null
        private set

    /** 已有实例隧道实际绑定的本地地址（如 127.0.0.1:18080）；未建隧道为 null。 */
    @Volatile
    var activeForward: SshForward? = null
        private set

    /**
     * 建立连接并打开 PTY shell。阻塞调用（含等待用户确认指纹），须在后台线程执行。
     * [onOutput] 在读取线程回调原始字节；[onClosed] 在连接结束时回调一次。
     * 开了 SSH 压缩但协商失败时，自动回退为不压缩重试一次（认证/指纹失败不重试）。
     */
    fun connect(
        cols: Int,
        rows: Int,
        onOutput: (ByteArray) -> Unit,
        onClosed: () -> Unit,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        includeStartupCommand: Boolean = true,
    ) {
        check(session == null) { "session already started" }
        requireCredential()
        withHostKeyConfirmation {
            try {
                attemptConnect(
                    cols, rows, onOutput, onClosed, timeoutMs,
                    host.compressionEnabled, includeStartupCommand,
                )
            } catch (failure: SshConnectException) {
                if (!host.compressionEnabled ||
                    failure.kind != SshConnectError.ALGORITHM_NEGOTIATION ||
                    pendingHostKeyPrompt != null
                ) {
                    throw failure
                }
                // 服务器不支持压缩算法：清掉本次尝试后不压缩重试，指纹已确认过的不再弹窗。
                cleanupAttempt()
                hostKeyPromptRejected = null
                attemptConnect(
                    cols, rows, onOutput, onClosed, timeoutMs,
                    compression = false, includeStartupCommand = includeStartupCommand,
                )
            }
        }
    }

    /**
     * 测试连接：真实完成 TCP + SSH 握手 + 认证（含指纹确认），但不打开终端通道，
     * 成功后立即断开。阻塞调用，须在后台线程执行；失败抛分类异常。
     */
    fun testConnection(timeoutMs: Int = DEFAULT_TIMEOUT_MS): SshLatency {
        check(session == null) { "session already started" }
        requireCredential()
        // 先单独测 TCP 建连耗时（连上立刻关），再测 SSH 握手+认证，
        // 两段都是实测，不拿总时长冒充分段数据。
        val tcpStarted = System.nanoTime()
        try {
            Socket().use { socket ->
                socket.connect(
                    InetSocketAddress(host.host, host.port),
                    timeoutMs.coerceAtMost(10_000),
                )
            }
        } catch (error: Exception) {
            throw SshConnectException(classifySshConnectThrowable(error, null))
        }
        val tcpMs = (System.nanoTime() - tcpStarted) / 1_000_000
        val handshakeStarted = System.nanoTime()
        try {
            withHostKeyConfirmation {
                try {
                    attemptTest(timeoutMs, host.compressionEnabled)
                } catch (failure: SshConnectException) {
                    if (!host.compressionEnabled ||
                        failure.kind != SshConnectError.ALGORITHM_NEGOTIATION ||
                        pendingHostKeyPrompt != null
                    ) {
                        throw failure
                    }
                    cleanupAttempt()
                    hostKeyPromptRejected = null
                    attemptTest(timeoutMs, compression = false)
                }
            }
        } finally {
            close()
        }
        val handshakeMs = (System.nanoTime() - handshakeStarted) / 1_000_000
        return SshLatency(tcpMs = tcpMs, handshakeMs = handshakeMs)
    }

    /**
     * 只建立 SSH 会话（不打开 shell），供 exec/SFTP/端口转发与 ssh_exec 工具使用。
     * [prepareMode] 为真时按连接方式做真实准备：托管实例确保启动命令在远程运行、
     * 已有实例建立本地转发隧道；准备失败抛 [SshConnectError.MODE_SETUP_FAILED]。
     * 阻塞调用，须在后台线程执行；用完必须 [close]。
     */
    fun connectSessionOnly(
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        prepareMode: Boolean = true,
        includeStartupCommand: Boolean = true,
    ) {
        check(session == null) { "session already started" }
        requireCredential()
        withHostKeyConfirmation {
            try {
                openSessionAttempt(timeoutMs, host.compressionEnabled, prepareMode, includeStartupCommand)
            } catch (failure: SshConnectException) {
                if (!host.compressionEnabled ||
                    failure.kind != SshConnectError.ALGORITHM_NEGOTIATION ||
                    pendingHostKeyPrompt != null
                ) {
                    throw failure
                }
                cleanupAttempt()
                hostKeyPromptRejected = null
                openSessionAttempt(timeoutMs, false, prepareMode, includeStartupCommand)
            }
        }
    }

    /** 在已连会话上执行一条远程命令（exec 通道），收集 stdout/stderr/退出码。 */
    fun exec(command: String, timeoutMs: Long, cwd: String? = null, onStdoutLine: ((String) -> Unit)? = null): SshExecResult {
        val sshSession = session?.takeIf { it.isConnected }
            ?: throw SshConnectException(SshConnectError.CONNECTION_CLOSED)
        val execChannel = sshSession.openChannel("exec") as ChannelExec
        try {
            execChannel.setCommand(buildSshExecCommand(command, cwd))
            val stdout = execChannel.inputStream
            val stderr = execChannel.errStream
            execChannel.connect(10_000)
            val outBuffer = BoundedBuffer(EXEC_OUTPUT_BYTE_LIMIT)
            val errBuffer = BoundedBuffer(EXEC_OUTPUT_BYTE_LIMIT)
            val outThread = thread(name = "ssh-exec-out", isDaemon = true) {
                outBuffer.readFrom(stdout, onStdoutLine)
            }
            val errThread = thread(name = "ssh-exec-err", isDaemon = true) {
                errBuffer.readFrom(stderr)
            }
            val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(1_000)
            var timedOut = false
            while (!execChannel.isClosed) {
                if (System.currentTimeMillis() >= deadline) {
                    timedOut = true
                    break
                }
                Thread.sleep(25)
            }
            if (timedOut) {
                runCatching { execChannel.disconnect() }
            }
            outThread.join(2_000)
            errThread.join(2_000)
            return SshExecResult(
                stdout = outBuffer.text(),
                stderr = errBuffer.text(),
                exitCode = if (timedOut) null else execChannel.exitStatus.takeIf { it >= 0 },
                timedOut = timedOut,
                truncated = outBuffer.truncated || errBuffer.truncated,
            )
        } catch (error: SshConnectException) {
            throw error
        } catch (error: Exception) {
            throw SshConnectException(classifySshConnectThrowable(error, null))
        } finally {
            runCatching { execChannel.disconnect() }
        }
    }

    /** 打开 SFTP 通道（调用方负责 disconnect）；目录浏览/上传/下载都走流式传输。 */
    fun openSftp(): ChannelSftp {
        val sshSession = session?.takeIf { it.isConnected }
            ?: throw SshConnectException(SshConnectError.CONNECTION_CLOSED)
        val sftp = sshSession.openChannel("sftp") as ChannelSftp
        try {
            sftp.connect(15_000)
        } catch (error: Exception) {
            runCatching { sftp.disconnect() }
            throw SshConnectException(classifySshConnectThrowable(error, null))
        }
        return sftp
    }

    /** 列远程目录（跳过 . 与 ..），目录在前、名称排序。 */
    fun sftpList(path: String): List<SshSftpEntry> {
        val sftp = openSftp()
        try {
            @Suppress("UNCHECKED_CAST")
            val entries = sftp.ls(path) as java.util.Vector<ChannelSftp.LsEntry>
            return entries
                .filter { it.filename != "." && it.filename != ".." }
                .map { entry ->
                    SshSftpEntry(
                        name = entry.filename,
                        isDirectory = entry.attrs.isDir,
                        sizeBytes = entry.attrs.size,
                        modifiedAtSeconds = entry.attrs.mTime.toLong(),
                    )
                }
                .sortedWith(compareByDescending<SshSftpEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
        } catch (error: SshConnectException) {
            throw error
        } catch (error: Exception) {
            throw SshConnectException(classifySshConnectThrowable(error, null))
        } finally {
            runCatching { sftp.disconnect() }
        }
    }

    /** 流式下载远程文件到 [output]（SAF 输出流）；返回传输字节数。 */
    fun sftpDownload(remotePath: String, output: OutputStream): Long {
        val sftp = openSftp()
        try {
            var total = 0L
            sftp.get(remotePath).use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    total += read
                }
            }
            output.flush()
            return total
        } catch (error: SshConnectException) {
            throw error
        } catch (error: Exception) {
            throw SshConnectException(classifySshConnectThrowable(error, null))
        } finally {
            runCatching { sftp.disconnect() }
        }
    }

    /** 流式上传 [input]（SAF 输入流）到远程路径；返回传输字节数。 */
    fun sftpUpload(input: InputStream, remotePath: String): Long {
        val sftp = openSftp()
        try {
            var total = 0L
            val counting = object : InputStream() {
                override fun read(): Int = input.read().also { if (it >= 0) total += 1 }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    input.read(buffer, offset, length).also { if (it > 0) total += it }
            }
            sftp.put(counting, remotePath)
            return total
        } catch (error: SshConnectException) {
            throw error
        } catch (error: Exception) {
            throw SshConnectException(classifySshConnectThrowable(error, null))
        } finally {
            runCatching { sftp.disconnect() }
        }
    }

    /**
     * 建立本地端口转发：只绑 127.0.0.1（不对外暴露），返回实际绑定端口。
     * 本地端口被占时抛 [SshConnectError.MODE_SETUP_FAILED]。
     */
    fun addLocalForward(forward: SshForward): SshForward {
        val sshSession = session?.takeIf { it.isConnected }
            ?: throw SshConnectException(SshConnectError.CONNECTION_CLOSED)
        val assigned = try {
            sshSession.setPortForwardingL(
                "127.0.0.1",
                forward.localPort,
                forward.remoteHost,
                forward.remotePort,
            )
        } catch (_: Exception) {
            throw SshConnectException(SshConnectError.MODE_SETUP_FAILED)
        }
        return forward.copy(localPort = assigned)
    }

    fun removeLocalForward(localPort: Int) {
        runCatching { session?.delPortForwardingL("127.0.0.1", localPort) }
    }

    /**
     * 指纹确认外置循环：探针尝试在 promptYesNo 里只记录待确认指纹并立即拒绝
     * （socket 随即关闭），这里才调用 [hostKeyDecision] 等用户选择——等待期间
     * 没有打开的连接，15 秒连接超时与服务器登录宽限期都不消耗。用户确认后
     * 重新发起完整连接；重连时服务器若换了另一把钥匙，会再次走确认（上限
     * [MAX_HOST_KEY_PROMPTS] 次），不会静默信任中途替换的指纹。
     */
    private fun withHostKeyConfirmation(block: () -> Unit) {
        var prompts = 0
        while (true) {
            pendingHostKeyPrompt = null
            try {
                block()
                return
            } catch (failure: SshConnectException) {
                val prompt = pendingHostKeyPrompt ?: throw failure
                pendingHostKeyPrompt = null
                cleanupAttempt()
                prompts += 1
                if (prompts > MAX_HOST_KEY_PROMPTS) {
                    hostKeyPromptRejected = prompt
                    throw SshConnectException(
                        if (prompt.changed) {
                            SshConnectError.HOST_KEY_CHANGED_REJECTED
                        } else {
                            SshConnectError.HOST_KEY_REJECTED
                        },
                    )
                }
                val accepted = runCatching { hostKeyDecision(prompt) }.getOrDefault(false)
                if (!accepted) {
                    hostKeyPromptRejected = prompt
                    throw SshConnectException(
                        if (prompt.changed) {
                            SshConnectError.HOST_KEY_CHANGED_REJECTED
                        } else {
                            SshConnectError.HOST_KEY_REJECTED
                        },
                    )
                }
                hostKeyAcceptedByUser = true
                acceptedFingerprint = prompt.fingerprint
                acceptedKeyType = prompt.keyType
                hostKeyPromptRejected = null
                // 继续循环：以完整超时重新连接，check() 会核对指纹与刚确认的一致。
            }
        }
    }

    private fun attemptTest(timeoutMs: Int, compression: Boolean) {
        try {
            val sshSession = buildSession(compression)
            sshSession.connect(timeoutMs)
            notifyHostKeyAccepted()
            sshSession.disconnect()
        } catch (error: SshConnectException) {
            cleanupAttempt()
            throw error
        } catch (error: Exception) {
            val kind = classifySshConnectThrowable(error, hostKeyPromptRejected)
            cleanupAttempt()
            throw SshConnectException(kind)
        }
    }

    /** 用户确认的新指纹只在连接成功、且实际出示指纹与确认一致时才通知落盘。 */
    private fun notifyHostKeyAccepted() {
        if (!hostKeyAcceptedByUser) return
        val fingerprint = presentedFingerprint ?: return
        if (fingerprint != acceptedFingerprint) return
        onHostKeyAccepted(presentedKeyType, fingerprint)
    }

    private fun attemptConnect(
        cols: Int,
        rows: Int,
        onOutput: (ByteArray) -> Unit,
        onClosed: () -> Unit,
        timeoutMs: Int,
        compression: Boolean,
        includeStartupCommand: Boolean,
    ) {
        try {
            val sshSession = openSessionAttempt(
                timeoutMs, compression,
                prepareMode = true,
                includeStartupCommand = includeStartupCommand,
            )
            val shell = sshSession.openChannel("shell") as ChannelShell
            channel = shell
            shell.setPtyType("xterm-256color", cols.coerceAtLeast(1), rows.coerceAtLeast(1), 0, 0)
            shell.setEnv("TERM", "xterm-256color")
            val input = shell.inputStream
            val extInput = shell.extInputStream
            stdin = shell.outputStream
            shell.connect(timeoutMs)
            startReader(input, onOutput, onClosed, notifyClosed = true)
            // 扩展流（stderr）在 shell 通道上常立即 EOF：只转发输出，绝不能当会话关闭，
            // 否则会误触发自动重连、欢迎信息重复刷、输入写进已被替换的旧会话。
            startReader(extInput, onOutput, onClosed, notifyClosed = false)
            // shell 只做工作目录 cd；托管启动/已有隧道已在 openSessionAttempt 完成。
            sshStartupInput(host, includeStartupCommand)?.let { startup -> write(startup) }
        } catch (error: SshConnectException) {
            cleanupAttempt()
            throw error
        } catch (error: Exception) {
            val kind = classifySshConnectThrowable(error, hostKeyPromptRejected)
            cleanupAttempt()
            throw SshConnectException(kind)
        }
    }

    /**
     * 建立并认证 SSH 会话，按连接方式做真实准备后返回会话：
     * - 托管实例：exec 确保启动命令在远程后台运行（tmux 复用或 pid+nohup），
     *   状态行记入 [managedStatus]；确保失败抛 MODE_SETUP_FAILED，不假装已启动。
     * - 已有实例：建立本地端口转发隧道，实际地址记入 [activeForward]；
     *   未配置转发端口时不建隧道（表单校验会拦，这里只做防御）。
     * - Codex Agent：exec 探测远程 codex 是否已装、工作目录是否存在，
     *   状态行记入 [managedStatus]（codex:ready/not-installed/...）；
     *   未装不阻断 SSH 连接本身（用户还要进终端安装），状态如实显示。
     * - 仅 Agent：什么都不启动。
     */
    private fun openSessionAttempt(
        timeoutMs: Int,
        compression: Boolean,
        prepareMode: Boolean,
        includeStartupCommand: Boolean,
    ): Session {
        try {
            val sshSession = buildSession(compression)
            sshSession.connect(timeoutMs)
            // 用户刚确认的新/变更指纹在连接成功后才落盘，连接失败不保存信任。
            notifyHostKeyAccepted()
            if (prepareMode) {
                when (host.connectionMode) {
                    SshConnectionMode.TERMINAL_ONLY -> Unit
                    SshConnectionMode.STARTUP_COMMAND -> {
                        val ensure = sshManagedEnsureCommand(host)
                        if (ensure != null) {
                            val result = exec(ensure, timeoutMs = 30_000)
                            val statusLine = result.stdout.lineSequence()
                                .map { it.trim() }
                                .firstOrNull { it.isNotEmpty() }
                            if (result.timedOut || statusLine == null ||
                                !(statusLine.startsWith("running:") || statusLine.startsWith("started:"))
                            ) {
                                throw SshConnectException(SshConnectError.MODE_SETUP_FAILED)
                            }
                            managedStatus = statusLine
                        }
                    }
                    SshConnectionMode.CODEX_AGENT -> {
                        // 探测失败只记状态、不抛错：SSH 本身已连上，终端/SFTP 照常可用，
                        // 界面按状态行显示未装/目录不存在，用户可进终端处理后重连复检。
                        managedStatus = runCatching {
                            val result = exec(sshCodexProbeCommand(host), timeoutMs = 30_000)
                            result.stdout.lineSequence()
                                .map { it.trim() }
                                .firstOrNull { it.startsWith("codex:") }
                                ?: "codex:probe-failed"
                        }.getOrDefault("codex:probe-failed")
                    }
                    SshConnectionMode.EXISTING_SESSION -> {
                        if (host.localForwardPort > 0 && host.remoteForwardPort > 0) {
                            activeForward = addLocalForward(
                                SshForward(
                                    localPort = host.localForwardPort,
                                    remoteHost = host.remoteForwardHost.ifBlank { "127.0.0.1" },
                                    remotePort = host.remoteForwardPort,
                                ),
                            )
                        }
                    }
                }
            }
            return sshSession
        } catch (error: SshConnectException) {
            cleanupAttempt()
            throw error
        } catch (error: Exception) {
            val kind = classifySshConnectThrowable(error, hostKeyPromptRejected)
            cleanupAttempt()
            throw SshConnectException(kind)
        }
    }

    /**
     * 待补凭据主机（备份恢复后未补填）在任何网络动作与指纹确认前直接明确报错，
     * 不拿空凭据去试认证、也不让用户先确认指纹才发现连不上。
     */
    private fun requireCredential() {
        if (!credential.isCompleteFor(host.authType)) {
            throw SshConnectException(SshConnectError.CREDENTIAL_PENDING)
        }
    }

    /** 组装 JSch 会话：身份、TOFU 指纹仓库、认证方式、压缩与保活配置。 */
    private fun buildSession(compression: Boolean): Session {
        // 必须在创建 JSch / 解析私钥之前注册：Android 无 Java 15 的 EdDSA，
        // ed25519、curve25519、chacha20-poly1305 都靠随包的 BouncyCastle。
        registerSshBouncyCastleProvider()
        val client = JSch()
        jsch = client
        when (host.authType) {
            SshAuthType.PASSWORD, SshAuthType.NONE -> Unit
            SshAuthType.PRIVATE_KEY, SshAuthType.CERTIFICATE -> {
                val keyText = credential.privateKey?.trim().orEmpty()
                if (keyText.isEmpty()) throw SshConnectException(SshConnectError.PRIVATE_KEY_INVALID)
                // 证书认证把证书 blob 作为公钥字节一并交给 JSch，服务器按证书授权；
                // 证书文本解析不出 blob 时直接报私钥/证书无效，不降级成普通公钥。
                val certBlob = if (host.authType == SshAuthType.CERTIFICATE) {
                    decodeCertificateBlob(credential.certificate.orEmpty())
                        ?: throw SshConnectException(SshConnectError.PRIVATE_KEY_INVALID)
                } else {
                    null
                }
                try {
                    client.addIdentity(
                        "eta-ssh-${host.id}",
                        keyText.toByteArray(Charsets.UTF_8),
                        certBlob,
                        credential.passphrase?.takeIf { it.isNotEmpty() }
                            ?.toByteArray(Charsets.UTF_8),
                    )
                } catch (_: JSchException) {
                    throw SshConnectException(SshConnectError.PRIVATE_KEY_INVALID)
                }
            }
        }
        client.setHostKeyRepository(TofuHostKeyRepository())
        val sshSession = client.getSession(host.username, host.host, host.port)
        session = sshSession
        sshSession.setUserInfo(CredentialUserInfo())
        if (host.authType == SshAuthType.PASSWORD) {
            credential.password?.let { sshSession.setPassword(it.toByteArray(Charsets.UTF_8)) }
        }
        sshSession.setConfig("StrictHostKeyChecking", "ask")
        sshSession.setConfig(
            "PreferredAuthentications",
            when (host.authType) {
                SshAuthType.PASSWORD -> "password,keyboard-interactive"
                SshAuthType.PRIVATE_KEY, SshAuthType.CERTIFICATE -> "publickey"
                SshAuthType.NONE -> "none"
            },
        )
        // 已确认过某种主机密钥类型时只协商该类型，避免服务器换一种密钥类型
        // 被误报成指纹变更；类型本身被移除时协商失败，用户可清除指纹后重连。
        // 只钉绑定当前目标的已信任类型；改过地址/端口后旧类型不钉，
        // 新目标用什么类型由协商决定，再走指纹确认。刚确认的类型同样钉住，
        // 保证确认后重连核对的是同一把钥匙。
        val pinnedType = acceptedKeyType?.takeIf { it.isNotBlank() }
            ?: host.effectiveKnownHostKeyType?.takeIf { it.isNotBlank() }
        pinnedType?.let { knownType ->
            sshSession.setConfig("server_host_key", knownType)
        }
        // SSH 压缩：开则优先协商 zlib（服务器不支持时由调用方回退重试），关则明确 none。
        val compressionAlgorithms =
            if (compression) "zlib@openssh.com,zlib,none" else "none"
        sshSession.setConfig("compression.s2c", compressionAlgorithms)
        sshSession.setConfig("compression.c2s", compressionAlgorithms)
        sshSession.setServerAliveInterval(SERVER_ALIVE_INTERVAL_MS)
        sshSession.setServerAliveCountMax(SERVER_ALIVE_COUNT_MAX)
        return sshSession
    }

    /** 清理一次失败尝试的通道/会话/身份，但不标记整体关闭，允许回退重试。 */
    private fun cleanupAttempt() {
        runCatching { channel?.disconnect() }
        runCatching { session?.disconnect() }
        runCatching { jsch?.removeAllIdentity() }
        channel = null
        session = null
        stdin = null
        jsch = null
        managedStatus = null
        activeForward = null
    }

    /** 向远程 PTY 写入输入字节；断开后静默丢弃，由界面断线状态提示用户。 */
    fun write(bytes: ByteArray) {
        if (bytes.isEmpty() || closed.get()) return
        val output = stdin ?: return
        runCatching {
            synchronized(output) {
                output.write(bytes)
                output.flush()
            }
        }
    }

    fun write(text: String) = write(text.toByteArray(Charsets.UTF_8))

    /** 同步窗口尺寸到远程 PTY（window-change 请求），远程程序据此重绘。 */
    fun resize(cols: Int, rows: Int) {
        if (closed.get()) return
        runCatching {
            channel?.setPtySize(cols.coerceAtLeast(1), rows.coerceAtLeast(1), 0, 0)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        cleanupAttempt()
    }

    private fun startReader(
        input: InputStream,
        onOutput: (ByteArray) -> Unit,
        onClosed: () -> Unit,
        notifyClosed: Boolean,
    ) {
        thread(name = "ssh-terminal-reader", isDaemon = true) {
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            try {
                while (!closed.get()) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > 0) onOutput(buffer.copyOf(read))
                }
            } catch (_: Exception) {
                // 断线或主动关闭时读端抛错，统一走 onClosed 上报。
            } finally {
                if (notifyClosed && closeNotified.compareAndSet(false, true)) onClosed()
            }
        }
    }

    /**
     * TOFU 主机密钥仓库：只比对本机已确认的指纹，不读写 known_hosts 文件。
     * 未确认过返回 NOT_INCLUDED、指纹不一致返回 CHANGED，两者都会让 JSch 在
     * StrictHostKeyChecking=ask 下回调 [CredentialUserInfo.promptYesNo] 等用户决定。
     */
    private inner class TofuHostKeyRepository : HostKeyRepository {
        override fun check(hostName: String?, key: ByteArray?): Int {
            if (key == null) return HostKeyRepository.CHANGED
            val fingerprint = sshSha256Fingerprint(key)
            presentedKeyType = sshHostKeyType(key)
            presentedFingerprint = fingerprint
            // 已信任指纹只对绑定的 host:port 有效；目标改过则当作首次连接。
            val known = acceptedFingerprint ?: host.effectiveKnownFingerprint
            return when {
                known.isNullOrBlank() -> HostKeyRepository.NOT_INCLUDED
                known == fingerprint -> HostKeyRepository.OK
                else -> HostKeyRepository.CHANGED
            }
        }

        override fun add(hostKey: HostKey?, userInfo: UserInfo?) = Unit

        override fun remove(hostName: String?, type: String?) = Unit

        override fun remove(hostName: String?, type: String?, key: ByteArray?) = Unit

        override fun getHostKey(): Array<HostKey> = emptyArray()

        override fun getHostKey(hostName: String?, type: String?): Array<HostKey> = emptyArray()

        override fun getKnownHostsRepositoryID(): String = "eta-ssh-tofu"
    }

    private inner class CredentialUserInfo : UserInfo, UIKeyboardInteractive {
        override fun getPassphrase(): String? = credential.passphrase

        override fun getPassword(): String? = credential.password

        override fun promptPassword(message: String?): Boolean =
            !credential.password.isNullOrEmpty()

        override fun promptPassphrase(message: String?): Boolean =
            !credential.passphrase.isNullOrEmpty()

        override fun promptYesNo(message: String?): Boolean {
            // 只处理主机指纹确认；拿不到出示指纹时一律拒绝，绝不默认放行。
            // 这里绝不等用户：记录待确认信息后立即拒绝、关闭探针连接，
            // 由 withHostKeyConfirmation 在无 socket 时弹窗，确认后再重连。
            val fingerprint = presentedFingerprint ?: return false
            val known = acceptedFingerprint ?: host.effectiveKnownFingerprint
            if (known == fingerprint) return true
            pendingHostKeyPrompt = SshHostKeyPrompt(
                keyType = presentedKeyType,
                fingerprint = fingerprint,
                previousFingerprint = known,
                hostName = host.name,
                host = host.host,
                port = host.port,
            )
            return false
        }

        override fun showMessage(message: String?) = Unit

        override fun promptKeyboardInteractive(
            destination: String?,
            name: String?,
            instruction: String?,
            prompt: Array<out String>?,
            echo: BooleanArray?,
        ): Array<String>? {
            val password = credential.password?.takeIf { it.isNotEmpty() } ?: return null
            if (prompt.isNullOrEmpty()) return emptyArray()
            // 只回答不回显的密码提示；出现其它问题（如 OTP）时放弃，避免把密码填进错误字段。
            if (echo != null && echo.any { it }) return null
            return Array(prompt.size) { password }
        }
    }

    private companion object {
        const val DEFAULT_TIMEOUT_MS = 15_000
        // 保活探测：30 秒一次、连续 3 次无响应判定断线，界面提示重连。
        const val SERVER_ALIVE_INTERVAL_MS = 30_000
        const val SERVER_ALIVE_COUNT_MAX = 3
        // 单次连接最多弹两次指纹确认（首次 + 重连时钥匙又被换），防弹窗循环。
        const val MAX_HOST_KEY_PROMPTS = 2
        // exec 单路输出字节上限，超出丢弃并标记 truncated，防远程刷屏撑爆内存。
        const val EXEC_OUTPUT_BYTE_LIMIT = 262_144
    }
}

/** 有界收集 exec 输出：超过上限后继续读（防管道堵死）但不再保存。 */
private class BoundedBuffer(private val limit: Int) {
    private val buffer = ByteArrayOutputStream()
    var truncated: Boolean = false
        private set

    fun readFrom(input: InputStream, onLine: ((String) -> Unit)? = null) {
        val chunk = ByteArray(8192)
        val lines = onLine?.let { SshExecLines(it) }
        try {
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                lines?.append(chunk, read)
                synchronized(buffer) {
                    val room = limit - buffer.size()
                    if (room >= read) {
                        buffer.write(chunk, 0, read)
                    } else {
                        if (room > 0) buffer.write(chunk, 0, room)
                        truncated = true
                    }
                }
            }
        } catch (_: Exception) {
            // 通道关闭/超时断开时读端抛错，已收集部分照常返回。
        } finally {
            lines?.finish()
        }
    }

    fun text(): String = synchronized(buffer) { buffer.toString(Charsets.UTF_8.name()) }
}

/**
 * 注册随包的 BouncyCastle 为 JCA provider（进程内只做一次）。
 *
 * Android 系统自带一个同名 "BC" provider（精简版，缺 ed25519/curve25519/
 * chacha20 所需实现）；同名 provider 已存在时 Security.addProvider 会直接
 * 返回 -1、新 provider 不生效，所以必须先 removeProvider("BC") 再加入。
 * 加入位置放在末尾（addProvider 而非 insertProviderAt(1)）：不抢 Conscrypt/
 * AndroidKeyStore 的优先级，只补齐系统没有的算法，避免影响 TLS 与 Keystore。
 * JSch 的 bc 实现多走 BC 轻量 API，但私钥解析等路径会查 JCA provider，
 * 两边都指向随包版本才一致。已注册的正是随包版本时直接返回（幂等）。
 */
internal fun registerSshBouncyCastleProvider() {
    synchronized(SshSession::class.java) {
        val existing = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME)
        if (existing is BouncyCastleProvider) return
        if (existing != null) {
            Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        }
        Security.addProvider(BouncyCastleProvider())
    }
}

/** 把 JSch/网络异常归类；先看 cause 链的异常类型，再看关键词，不把原文带进界面或日志。 */
internal fun classifySshConnectThrowable(
    error: Throwable?,
    rejectedPrompt: SshHostKeyPrompt?,
): SshConnectError {
    if (rejectedPrompt != null) {
        return if (rejectedPrompt.changed) {
            SshConnectError.HOST_KEY_CHANGED_REJECTED
        } else {
            SshConnectError.HOST_KEY_REJECTED
        }
    }
    // cause 链类型最可靠：JSch 常把网络异常包进 JSchException 的 message 里，
    // 只看顶层 message 会把 DNS/拒绝/超时混成一类。
    var cause: Throwable? = error
    var depth = 0
    while (cause != null && depth < 8) {
        when (cause) {
            is UnknownHostException -> return SshConnectError.DNS_FAILED
            is SocketTimeoutException -> return SshConnectError.TIMEOUT
            is NoRouteToHostException, is PortUnreachableException ->
                return SshConnectError.NETWORK_UNREACHABLE
            is ConnectException -> return SshConnectError.CONNECTION_REFUSED
        }
        cause = cause.cause
        depth += 1
    }
    return classifySshConnectError(error?.message, null)
}

/** 按异常信息关键词归类（保留给无异常对象时使用）；顺序避免 host key 误吞协商失败。 */
internal fun classifySshConnectError(
    message: String?,
    rejectedPrompt: SshHostKeyPrompt?,
): SshConnectError {
    if (rejectedPrompt != null) {
        return if (rejectedPrompt.changed) {
            SshConnectError.HOST_KEY_CHANGED_REJECTED
        } else {
            SshConnectError.HOST_KEY_REJECTED
        }
    }
    val text = message?.lowercase().orEmpty()
    return when {
        // 协商失败先判：「no matching host key type found」含 host key 字样，
        // 若先判指纹会被误报成指纹问题，实际是算法谈不拢。
        "algorithm negotiation" in text || "no matching" in text ||
            "invalid algorithm" in text || "unknown cipher" in text ||
            "compression" in text && "fail" in text ->
            SshConnectError.ALGORITHM_NEGOTIATION
        "invalid privatekey" in text || "invalid private key" in text ||
            "key format" in text ->
            SshConnectError.PRIVATE_KEY_INVALID
        "auth fail" in text || "authentication" in text ||
            "permission denied" in text ->
            SshConnectError.AUTH_FAILED
        "unknownhostkey" in text || "hostkey" in text || "host key" in text ->
            SshConnectError.HOST_KEY_REJECTED
        "unknownhost" in text || "no address associated" in text ||
            "unable to resolve" in text || "name or service not known" in text ->
            SshConnectError.DNS_FAILED
        "sockettimeout" in text || "timed out" in text || "timeout" in text ->
            SshConnectError.TIMEOUT
        "no route to host" in text || "network is unreachable" in text ||
            "host is unreachable" in text ->
            SshConnectError.NETWORK_UNREACHABLE
        "connection refused" in text || "connectexception" in text ||
            "econnrefused" in text ->
            SshConnectError.CONNECTION_REFUSED
        "connection is closed" in text || "connection reset" in text ||
            "broken pipe" in text || "end of file" in text || "eof" in text ->
            SshConnectError.CONNECTION_CLOSED
        else -> SshConnectError.GENERIC
    }
}
