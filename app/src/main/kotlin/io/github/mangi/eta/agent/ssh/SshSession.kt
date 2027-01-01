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
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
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
    fun testConnection(timeoutMs: Int = DEFAULT_TIMEOUT_MS) {
        check(session == null) { "session already started" }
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
            val sshSession = buildSession(compression)
            sshSession.connect(timeoutMs)

            // 用户刚确认的新/变更指纹在连接成功后才落盘，连接失败不保存信任。
            notifyHostKeyAccepted()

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

    /** 组装 JSch 会话：身份、TOFU 指纹仓库、认证方式、压缩与保活配置。 */
    private fun buildSession(compression: Boolean): Session {
        // 必须在创建 JSch / 解析私钥之前注册：Android 无 Java 15 的 EdDSA，
        // ed25519、curve25519、chacha20-poly1305 都靠随包的 BouncyCastle。
        registerSshBouncyCastleProvider()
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
    }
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
