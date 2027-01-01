package io.github.mangi.eta.agent.ssh

import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** 首次连接或指纹变更时交给界面确认的主机指纹信息。 */
internal data class SshHostKeyPrompt(
    val keyType: String?,
    val fingerprint: String,
    /** 非空表示与此前确认过的指纹不一致（强警告）；为空表示首次连接（TOFU）。 */
    val previousFingerprint: String?,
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
    GENERIC,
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
 * - [connect] 与 [hostKeyDecision] 在调用方线程阻塞执行，界面应在 IO 线程调用，
 *   并在决策回调里等待用户在弹窗中选择。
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

    @Volatile
    private var hostKeyAcceptedByUser = false

    /** 用户在本实例内已确认过的指纹；压缩回退重试时同一指纹不再重复弹窗。 */
    @Volatile
    private var acceptedFingerprint: String? = null

    val isConnected: Boolean
        get() = !closed.get() && session?.isConnected == true && channel?.isConnected == true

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
    ) {
        check(session == null) { "session already started" }
        try {
            attemptConnect(cols, rows, onOutput, onClosed, timeoutMs, host.compressionEnabled)
        } catch (failure: SshConnectException) {
            if (!host.compressionEnabled ||
                failure.kind != SshConnectError.ALGORITHM_NEGOTIATION
            ) {
                throw failure
            }
            // 服务器不支持压缩算法：清掉本次尝试后不压缩重试，指纹已确认过的不再弹窗。
            cleanupAttempt()
            hostKeyPromptRejected = null
            attemptConnect(cols, rows, onOutput, onClosed, timeoutMs, compression = false)
        }
    }

    /**
     * 测试连接：真实完成 TCP + SSH 握手 + 认证（含指纹确认），但不打开终端通道，
     * 成功后立即断开。阻塞调用，须在后台线程执行；失败抛分类异常。
     */
    fun testConnection(timeoutMs: Int = DEFAULT_TIMEOUT_MS) {
        check(session == null) { "session already started" }
        try {
            attemptTest(timeoutMs, host.compressionEnabled)
        } catch (failure: SshConnectException) {
            if (!host.compressionEnabled ||
                failure.kind != SshConnectError.ALGORITHM_NEGOTIATION
            ) {
                throw failure
            }
            cleanupAttempt()
            hostKeyPromptRejected = null
            attemptTest(timeoutMs, compression = false)
        } finally {
            close()
        }
    }

    private fun attemptTest(timeoutMs: Int, compression: Boolean) {
        try {
            val sshSession = buildSession(compression)
            sshSession.connect(timeoutMs)
            if (hostKeyAcceptedByUser) {
                presentedFingerprint?.let { fingerprint ->
                    onHostKeyAccepted(presentedKeyType, fingerprint)
                }
            }
            sshSession.disconnect()
        } catch (error: SshConnectException) {
            cleanupAttempt()
            throw error
        } catch (error: Exception) {
            val kind = classifySshConnectError(error.message, hostKeyPromptRejected)
            cleanupAttempt()
            throw SshConnectException(kind)
        }
    }

    private fun attemptConnect(
        cols: Int,
        rows: Int,
        onOutput: (ByteArray) -> Unit,
        onClosed: () -> Unit,
        timeoutMs: Int,
        compression: Boolean,
    ) {
        try {
            val sshSession = buildSession(compression)
            sshSession.connect(timeoutMs)

            // 用户刚确认的新/变更指纹在连接成功后才落盘，连接失败不保存信任。
            if (hostKeyAcceptedByUser) {
                presentedFingerprint?.let { fingerprint ->
                    onHostKeyAccepted(presentedKeyType, fingerprint)
                }
            }

            val shell = sshSession.openChannel("shell") as ChannelShell
            channel = shell
            shell.setPtyType("xterm-256color", cols.coerceAtLeast(1), rows.coerceAtLeast(1), 0, 0)
            shell.setEnv("TERM", "xterm-256color")
            val input = shell.inputStream
            val extInput = shell.extInputStream
            stdin = shell.outputStream
            shell.connect(timeoutMs)
            startReader(input, onOutput, onClosed)
            startReader(extInput, onOutput, onClosed)
            // 连接后自动动作：工作目录 cd、启动命令或接入已有 tmux 会话。
            sshStartupInput(host)?.let { startup -> write(startup) }
        } catch (error: SshConnectException) {
            cleanupAttempt()
            throw error
        } catch (error: Exception) {
            val kind = classifySshConnectError(error.message, hostKeyPromptRejected)
            cleanupAttempt()
            throw SshConnectException(kind)
        }
    }

    /** 组装 JSch 会话：身份、TOFU 指纹仓库、认证方式、压缩与保活配置。 */
    private fun buildSession(compression: Boolean): Session {
        val client = JSch()
        jsch = client
        when (host.authType) {
            SshAuthType.PASSWORD -> Unit
            SshAuthType.PRIVATE_KEY -> {
                val keyText = credential.privateKey?.trim().orEmpty()
                if (keyText.isEmpty()) throw SshConnectException(SshConnectError.PRIVATE_KEY_INVALID)
                try {
                    client.addIdentity(
                        "eta-ssh-${host.id}",
                        keyText.toByteArray(Charsets.UTF_8),
                        null,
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
                SshAuthType.PRIVATE_KEY -> "publickey"
            },
        )
        // 已确认过某种主机密钥类型时只协商该类型，避免服务器换一种密钥类型
        // 被误报成指纹变更；类型本身被移除时协商失败，用户可清除指纹后重连。
        host.knownHostKeyType?.takeIf { it.isNotBlank() }?.let { knownType ->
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
                if (closeNotified.compareAndSet(false, true)) onClosed()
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
            val known = host.knownHostFingerprint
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
            val fingerprint = presentedFingerprint ?: return false
            val known = host.knownHostFingerprint?.takeIf { it.isNotBlank() }
            if (known == fingerprint) return true
            if (acceptedFingerprint == fingerprint) return true
            val prompt = SshHostKeyPrompt(
                keyType = presentedKeyType,
                fingerprint = fingerprint,
                previousFingerprint = known,
            )
            val accepted = runCatching { hostKeyDecision(prompt) }.getOrDefault(false)
            if (accepted) {
                hostKeyAcceptedByUser = true
                acceptedFingerprint = fingerprint
            } else {
                hostKeyPromptRejected = prompt
            }
            return accepted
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
    }
}

/** 把 JSch/网络异常信息归类；只看关键词，不把原文带进界面或日志。 */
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
        "auth fail" in text || "authentication" in text -> SshConnectError.AUTH_FAILED
        "unknownhostkey" in text || "hostkey" in text || "host key" in text ->
            SshConnectError.HOST_KEY_REJECTED
        "unknownhost" in text || "no address associated" in text -> SshConnectError.DNS_FAILED
        "sockettimeout" in text || "timed out" in text || "timeout" in text ->
            SshConnectError.TIMEOUT
        "connection refused" in text || "connectexception" in text ->
            SshConnectError.CONNECTION_REFUSED
        "algorithm negotiation" in text || "no matching" in text ->
            SshConnectError.ALGORITHM_NEGOTIATION
        "invalid privatekey" in text || "invalid private key" in text ->
            SshConnectError.PRIVATE_KEY_INVALID
        else -> SshConnectError.GENERIC
    }
}
