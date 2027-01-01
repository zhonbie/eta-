package io.github.mangi.eta.agent.ssh

import java.security.MessageDigest
import java.util.Base64

/** SSH 主机的认证方式：一期只支持密码与粘贴导入的私钥。 */
internal enum class SshAuthType {
    PASSWORD,
    PRIVATE_KEY,
}

/**
 * 连接方式（添加/编辑主机页三段选择），语义都是真实执行的：
 * - [TERMINAL_ONLY] 只打开远程 shell（填了工作目录则连接后先 cd 过去）；
 * - [STARTUP_COMMAND] 打开 shell 后自动执行用户填的启动命令；
 * - [EXISTING_SESSION] 接入远程已有的 tmux 会话（`tmux new-session -A`，没有就新建，
 *   会话名取启动命令栏填写的名字，留空用 baize；远程没装 tmux 时停留在普通终端并提示）。
 */
internal enum class SshConnectionMode {
    TERMINAL_ONLY,
    STARTUP_COMMAND,
    EXISTING_SESSION,
}

/**
 * SSH 主机的公开元数据（不含任何凭据）。
 *
 * [knownHostKeyType] / [knownHostFingerprint] 是 TOFU 首次连接时用户确认后保存的
 * 服务器主机公钥指纹；后续连接 presented 指纹与之不一致时强警告并阻止默认连接。
 */
internal data class SshHost(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val authType: SshAuthType,
    val connectionMode: SshConnectionMode = SshConnectionMode.TERMINAL_ONLY,
    /** 启动命令；[SshConnectionMode.EXISTING_SESSION] 时这里填的是 tmux 会话名。 */
    val startupCommand: String = "",
    /** 连接后自动 cd 的远程工作目录，留空不切换。 */
    val workingDirectory: String = "",
    /** SSH 压缩协商开关；服务器不支持时自动回退为不压缩重试。 */
    val compressionEnabled: Boolean = false,
    val knownHostKeyType: String? = null,
    val knownHostFingerprint: String? = null,
    /**
     * 已确认指纹绑定的目标（host:port）。指纹只对这个目标有效：改地址/端口后
     * 旧指纹作废、必须重新确认，绝不能把对 A 服务器的信任套到 B 上。
     * 旧存档没有绑定字段时为 null，存储层读出时按记录当时的 host:port 补齐；
     * 直接构造且绑定为空时视为绑定当前 [host]:[port]（兼容旧调用方）。
     */
    val knownHostBoundHost: String? = null,
    val knownHostBoundPort: Int? = null,
    val updatedAt: Long = 0L,
) {
    /** 列表副标题用的连接目标，如 `root@example.com:22`。不含凭据。 */
    val target: String get() = "$username@$host:$port"

    /** 已保存指纹是否仍绑定当前目标；不绑定时调用方必须当作未确认处理。 */
    val knownFingerprintMatchesTarget: Boolean
        get() = !knownHostFingerprint.isNullOrBlank() &&
            sshHostTargetEquals(
                knownHostBoundHost ?: host,
                knownHostBoundPort ?: port,
                host,
                port,
            )

    /** 对当前目标有效的已信任指纹；绑定不匹配时返回 null（重新走 TOFU）。 */
    val effectiveKnownFingerprint: String?
        get() = knownHostFingerprint?.takeIf { knownFingerprintMatchesTarget }

    /** 对当前目标有效的已信任密钥类型；绑定不匹配时返回 null（不钉死协商类型）。 */
    val effectiveKnownHostKeyType: String?
        get() = knownHostKeyType?.takeIf { knownFingerprintMatchesTarget }
}

/** 主机名规范化：去空白、去尾点、转小写。仅用于目标相等比较，不改展示值。 */
internal fun normalizeSshHostName(host: String): String =
    host.trim().trimEnd('.').lowercase()

/** 两个 host:port 是否同一目标（主机名大小写/尾点不敏感，IPv6 方括号不敏感）。 */
internal fun sshHostTargetEquals(
    hostA: String,
    portA: Int,
    hostB: String,
    portB: Int,
): Boolean = portA == portB &&
    normalizeSshHostName(hostA).removeSurrounding("[", "]") ==
    normalizeSshHostName(hostB).removeSurrounding("[", "]")

/**
 * 测试连接时用户确认的指纹，连同它绑定的目标一起保存。
 * 保存主机前必须用 [matches] 核对当前表单目标，改过地址/端口就丢弃，
 * 不能把测试 A 时确认的指纹写到改后的 B 上。
 */
internal data class SshTestedFingerprint(
    val host: String,
    val port: Int,
    val keyType: String?,
    val fingerprint: String,
) {
    fun matches(currentHost: String, currentPort: Int): Boolean =
        sshHostTargetEquals(host, port, currentHost, currentPort)
}

/**
 * SSH 凭据。只在内存与本机加密存储之间流转，绝不进入日志、错误信息或仓库。
 * [toString] 固定脱敏，避免误打日志时泄漏。
 */
internal class SshCredential(
    val password: String? = null,
    val privateKey: String? = null,
    val passphrase: String? = null,
) {
    val isEmpty: Boolean
        get() = password.isNullOrEmpty() && privateKey.isNullOrBlank() && passphrase.isNullOrEmpty()

    override fun toString(): String = "SshCredential(redacted)"
}

/** 主机表单校验错误；界面按枚举映射本地化文案。 */
internal enum class SshHostInputError {
    NAME_BLANK,
    HOST_BLANK,
    HOST_INVALID,
    PORT_INVALID,
    USERNAME_BLANK,
    USERNAME_INVALID,
    PASSWORD_BLANK,
    PRIVATE_KEY_BLANK,
    PRIVATE_KEY_INVALID,
}

/**
 * 校验主机表单。编辑已有主机时 [hasStoredCredential] 为真，密码/私钥留空表示保留原凭据。
 * 返回第一个错误；全部通过返回 null。
 */
internal fun validateSshHostInput(
    name: String,
    host: String,
    portText: String,
    username: String,
    authType: SshAuthType,
    password: String,
    privateKey: String,
    hasStoredCredential: Boolean,
): SshHostInputError? {
    if (name.isBlank()) return SshHostInputError.NAME_BLANK
    val trimmedHost = host.trim()
    if (trimmedHost.isBlank()) return SshHostInputError.HOST_BLANK
    // 地址只接受主机名或 IP：不接受带 scheme、路径、空格或 user@ 的粘贴内容，避免连错目标。
    // 粘贴的 ssh://…、user@host:port、ssh -p … 应先经 parseSshTargetInput 拆分填充，
    // 拆不开的整串在这里被拒绝，绝不把整串当主机名保存。
    if (!isValidSshHostName(trimmedHost)) {
        return SshHostInputError.HOST_INVALID
    }
    val port = portText.trim().toIntOrNull()
    if (port == null || port !in 1..65535) return SshHostInputError.PORT_INVALID
    val trimmedUser = username.trim()
    if (trimmedUser.isBlank()) return SshHostInputError.USERNAME_BLANK
    if (!isValidSshUsername(trimmedUser)) return SshHostInputError.USERNAME_INVALID
    when (authType) {
        SshAuthType.PASSWORD -> {
            if (password.isEmpty() && !hasStoredCredential) return SshHostInputError.PASSWORD_BLANK
        }
        SshAuthType.PRIVATE_KEY -> {
            val key = privateKey.trim()
            if (key.isBlank()) {
                if (!hasStoredCredential) return SshHostInputError.PRIVATE_KEY_BLANK
            } else if (!looksLikePrivateKey(key)) {
                return SshHostInputError.PRIVATE_KEY_INVALID
            }
        }
    }
    return null
}

/** 粗检粘贴的私钥文本：OpenSSH / PEM 头尾齐全即可，真正的解析交给 JSch 连接时验证。 */
internal fun looksLikePrivateKey(text: String): Boolean {
    val trimmed = text.trim()
    return (trimmed.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----") &&
        trimmed.endsWith("-----END OPENSSH PRIVATE KEY-----")) ||
        (trimmed.startsWith("-----BEGIN ") &&
            trimmed.contains("PRIVATE KEY-----") &&
            trimmed.endsWith("PRIVATE KEY-----"))
}

/** 从 SSH 主机公钥 blob（RFC 4253 wire 格式）解析密钥类型，如 `ssh-ed25519`。解析失败返回 null。 */
internal fun sshHostKeyType(keyBlob: ByteArray): String? {
    if (keyBlob.size < 4) return null
    val length = ((keyBlob[0].toInt() and 0xFF) shl 24) or
        ((keyBlob[1].toInt() and 0xFF) shl 16) or
        ((keyBlob[2].toInt() and 0xFF) shl 8) or
        (keyBlob[3].toInt() and 0xFF)
    if (length <= 0 || length > 64 || 4 + length > keyBlob.size) return null
    val type = String(keyBlob, 4, length, Charsets.US_ASCII)
    return type.takeIf { candidate -> candidate.all { it.code in 33..126 } }
}

/** OpenSSH 风格的 SHA256 指纹：`SHA256:<base64 无填充>`，与 `ssh-keygen -lf` 输出一致。 */
internal fun sshSha256Fingerprint(keyBlob: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(keyBlob)
    return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
}

/** 把文本包成 shell 单引号字面量，内部单引号按 '\'' 规则转义。 */
internal fun sshShellQuote(value: String): String =
    "'" + value.replace("'", "'\\''") + "'"

/** tmux 会话名只保留字母、数字、下划线、连字符；清洗后为空时用默认名。 */
internal fun sshTmuxSessionName(raw: String): String {
    val cleaned = raw.trim().filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        .take(64)
    return cleaned.ifEmpty { "baize" }
}

/**
 * 连接 shell 打开后要自动发送的输入（工作目录 cd + 按连接方式的启动动作）。
 * 没有可执行内容时返回 null。启动命令是用户自己填的、发往他自己的服务器，
 * 原样发送（含多行）；工作目录与会话名经引用/清洗，避免拼进多余命令。
 */
internal fun sshStartupInput(
    host: SshHost,
    includeStartupCommand: Boolean = true,
): String? {
    val lines = mutableListOf<String>()
    val workDir = host.workingDirectory.trim()
    if (workDir.isNotEmpty()) {
        lines += "cd -- " + sshShellQuote(workDir)
    }
    when (host.connectionMode) {
        SshConnectionMode.TERMINAL_ONLY -> Unit
        SshConnectionMode.STARTUP_COMMAND -> {
            // 自动重连时不重复执行启动命令（可能有副作用，如启动服务/写文件）；
            // cd 与 tmux 接入是幂等的，重连时仍执行。手动连接才执行启动命令。
            if (includeStartupCommand) {
                val command = host.startupCommand.trim()
                if (command.isNotEmpty()) lines += command
            }
        }
        SshConnectionMode.EXISTING_SESSION -> {
            val sessionName = sshShellQuote(sshTmuxSessionName(host.startupCommand))
            lines += "command -v tmux >/dev/null 2>&1 && tmux new-session -A -s " +
                sessionName +
                " || echo '[白泽] 远程未安装 tmux，无法接入已有会话，已停留在普通终端'"
        }
    }
    if (lines.isEmpty()) return null
    return lines.joinToString(separator = "\n", postfix = "\n")
}


/** 主机名/IP 是否合法：主机名、IPv4、裸 IPv6 或 [IPv6]。单冒号 host:port 不合法（须先拆分）。 */
internal fun isValidSshHostName(raw: String): Boolean {
    val host = raw.trim()
    if (host.isEmpty() || host.length > 253) return false
    // 拒绝空白与 URL/命令分隔符，避免整串误存；下划线允许（个别内网主机名在用）。
    if (host.any { it.isWhitespace() || it in "/@\\?#%!~*'();&=+$,<>" }) return false
    if (host.startsWith("[") || host.endsWith("]")) {
        if (!host.startsWith("[") || !host.endsWith("]")) return false
        return isValidIpv6Literal(host.substring(1, host.length - 1))
    }
    if (':' in host) {
        // 含冒号只接受裸 IPv6；host:port（单冒号）必须经解析拆到端口栏。
        return isValidIpv6Literal(host)
    }
    if (host.startsWith(".") || host.endsWith("..") || ".." in host) return false
    val labels = host.trimEnd('.').split('.')
    if (labels.any { it.isEmpty() || it.length > 63 }) return false
    if (labels.any { label ->
            label.startsWith("-") || label.endsWith("-") ||
                !label.all { it.isLetterOrDigit() || it == '-' || it == '_' }
        }
    ) {
        return false
    }
    // 全数字加点按 IPv4 校验，避免 999.1.1.1 这类误填被当主机名。
    if (labels.size == 4 && labels.all { label -> label.all { it.isDigit() } }) {
        return labels.all { (it.toIntOrNull() ?: 256) in 0..255 }
    }
    return true
}

private fun isValidIpv6Literal(value: String): Boolean {
    if (value.isEmpty() || ':' !in value) return false
    // 去掉 zone id（fe80::1%eth0）后校验；zone 本身只允许字母数字。
    val address = value.substringBefore('%')
    if ('%' in value && !value.substringAfter('%').all { it.isLetterOrDigit() }) return false
    if (address.count { it == ':' } < 2 && "::" !in address) return false
    if (":::" in address) return false
    val halves = address.split("::")
    if (halves.size > 2) return false
    fun groups(part: String): List<String> =
        if (part.isEmpty()) emptyList() else part.split(':')
    val all = halves.flatMap { groups(it) }
    if (halves.size == 1 && all.size != 8) {
        // 末组可为 IPv4 形式（::ffff:1.2.3.4 在无 :: 时共 7 组）。
        val last = all.lastOrNull().orEmpty()
        if (!('.' in last && all.size == 7)) return false
    }
    if (all.size > 8) return false
    return all.withIndex().all { (index, group) ->
        when {
            group.isEmpty() -> false
            '.' in group -> index == all.lastIndex && isValidSshHostName(group) &&
                group.split('.').size == 4
            else -> group.length <= 4 && group.all { it in "0123456789abcdefABCDEF" }
        }
    }
}

/** 用户名是否合法：字母、数字、点、下划线、连字符（可带域分隔的反斜杠）。 */
internal fun isValidSshUsername(raw: String): Boolean {
    val user = raw.trim()
    if (user.isEmpty() || user.length > 64) return false
    if (user.startsWith("-")) return false
    return user.all { it.isLetterOrDigit() || it in "._-\\" }
}

/**
 * 从主机栏粘贴内容解析出的连接目标。[username]/[port] 为 null 表示粘贴内容没带，
 * 界面应保留原填写；[suggestedName] 供名称为空时填充。
 */
internal data class SshTargetParse(
    val host: String,
    val username: String?,
    val port: Int?,
    val suggestedName: String,
)

/**
 * 解析用户粘贴到主机栏的常见形式，拆不开返回 null（界面保留原文、校验会拒绝整串）：
 * - `ssh://user@host:port`、`ssh://host`（可带尾随 `/`，拒绝带密码与路径）
 * - `user@host`、`user@host:port`、`host:port`、`[IPv6]:port`、`user@[IPv6]:port`
 * - `ssh -p 25966 user@host`、`ssh -l user -p25966 host`（及 -i/-o/-J 等常见选项）
 * - 纯主机名/IP（只回 host，用户名/端口不覆盖已填内容）
 */
internal fun parseSshTargetInput(rawInput: String): SshTargetParse? {
    val raw = rawInput.trim().trim('`').trim()
    if (raw.isEmpty() || raw.length > 512) return null
    val lower = raw.lowercase()
    return when {
        lower.startsWith("ssh://") -> parseSshUri(raw)
        lower == "ssh" || lower.startsWith("ssh ") || lower.startsWith("ssh\t") ->
            parseSshCommand(raw)
        raw.any { it.isWhitespace() } -> null
        "://" in raw -> null
        else -> parseSshAuthority(raw)
    }
}

private fun parseSshUri(raw: String): SshTargetParse? {
    val rest = raw.substring("ssh://".length)
    if (rest.isEmpty() || rest.any { it.isWhitespace() }) return null
    // 只允许空路径或单个尾随斜杠；带路径多半粘错了链接。
    val authority = when {
        '/' !in rest -> rest
        rest.endsWith("/") && rest.count { it == '/' } == 1 -> rest.dropLast(1)
        else -> return null
    }
    if ('?' in authority || '#' in authority) return null
    // URI 里带密码（user:pass@）绝不接受，避免把凭据粘进主机栏落盘。
    val userInfo = authority.substringBefore('@', missingDelimiterValue = "")
    if ('@' in authority && ':' in userInfo) return null
    return parseSshAuthority(authority)
}

private fun parseSshCommand(raw: String): SshTargetParse? {
    val tokens = splitShellLike(raw) ?: return null
    if (tokens.isEmpty() || !tokens.first().equals("ssh", ignoreCase = true)) return null
    var username: String? = null
    var port: Int? = null
    var destination: String? = null
    var index = 1
    // 需要参数的常见选项：解析 -p/-l，其余跳过参数；未知带参选项一律拒绝，
    // 避免把选项参数误认成目标主机。
    val optionsWithArg = setOf('b', 'c', 'D', 'E', 'e', 'F', 'I', 'i', 'J', 'L', 'm', 'O', 'o', 'Q', 'R', 'S', 'W', 'w')
    val flagOptions = setOf('4', '6', 'A', 'a', 'C', 'f', 'G', 'g', 'K', 'k', 'M', 'N', 'n', 'q', 's', 'T', 't', 'V', 'v', 'X', 'x', 'Y', 'y')
    while (index < tokens.size) {
        val token = tokens[index]
        when {
            destination != null -> return null // 目标后还有远程命令：拒绝整串误填
            token == "--" -> {
                index += 1
                if (index >= tokens.size) return null
                destination = tokens[index]
            }
            token.startsWith("-") && token.length > 1 -> {
                var cursor = 1
                var consumedNext = false
                while (cursor < token.length) {
                    val option = token[cursor]
                    when {
                        option == 'p' || option == 'l' -> {
                            val inlineValue = token.substring(cursor + 1)
                            val value = if (inlineValue.isNotEmpty()) {
                                inlineValue
                            } else {
                                consumedNext = true
                                tokens.getOrNull(index + 1) ?: return null
                            }
                            if (option == 'p') {
                                port = value.toIntOrNull()?.takeIf { it in 1..65535 }
                                    ?: return null
                            } else {
                                if (!isValidSshUsername(value)) return null
                                username = value
                            }
                            cursor = token.length
                        }
                        option in optionsWithArg -> {
                            if (cursor + 1 >= token.length) {
                                if (index + 1 >= tokens.size) return null
                                consumedNext = true
                            }
                            cursor = token.length
                        }
                        option in flagOptions -> cursor += 1
                        else -> return null
                    }
                }
                if (consumedNext) index += 1
            }
            else -> destination = token
        }
        index += 1
    }
    val target = destination ?: return null
    val parsed = parseSshAuthority(target) ?: return null
    // 命令行 -l/-p 优先于 destination 里的 user@ / :port（与 OpenSSH 一致地以后者为准会混淆，
    // 这里取显式选项；两者冲突时仍以选项为准并在界面上可见）。
    return parsed.copy(
        username = username ?: parsed.username,
        port = port ?: parsed.port,
    )
}

/** 简易 shell 分词：支持单/双引号与反斜杠转义；引号不闭合返回 null。 */
private fun splitShellLike(raw: String): List<String>? {
    val tokens = mutableListOf<String>()
    val current = StringBuilder()
    var quote: Char? = null
    var escaped = false
    var hasToken = false
    for (char in raw) {
        when {
            escaped -> {
                current.append(char)
                escaped = false
            }
            char == '\\' && quote != '\'' -> escaped = true
            quote != null -> {
                if (char == quote) quote = null else current.append(char)
            }
            char == '\'' || char == '"' -> {
                quote = char
                hasToken = true
            }
            char.isWhitespace() -> {
                if (hasToken || current.isNotEmpty()) {
                    tokens += current.toString()
                    current.clear()
                    hasToken = false
                }
            }
            else -> {
                current.append(char)
                hasToken = true
            }
        }
    }
    if (escaped || quote != null) return null
    if (hasToken || current.isNotEmpty()) tokens += current.toString()
    return tokens
}

/** 解析 [user@]host[:port] / [user@][IPv6][:port] / 纯主机名。 */
private fun parseSshAuthority(authority: String): SshTargetParse? {
    if (authority.isEmpty()) return null
    val username: String?
    val hostPort: String
    if ('@' in authority) {
        if (authority.count { it == '@' } != 1) return null
        username = authority.substringBefore('@')
        hostPort = authority.substringAfter('@')
        if (!isValidSshUsername(username)) return null
    } else {
        username = null
        hostPort = authority
    }
    if (hostPort.isEmpty()) return null
    val host: String
    val port: Int?
    when {
        hostPort.startsWith("[") -> {
            val close = hostPort.indexOf(']')
            if (close < 0) return null
            host = hostPort.substring(1, close)
            val rest = hostPort.substring(close + 1)
            port = when {
                rest.isEmpty() -> null
                rest.startsWith(":") -> rest.substring(1).toIntOrNull()
                    ?.takeIf { it in 1..65535 } ?: return null
                else -> return null
            }
            if (!isValidIpv6Literal(host)) return null
        }
        hostPort.count { it == ':' } == 1 -> {
            host = hostPort.substringBefore(':')
            port = hostPort.substringAfter(':').toIntOrNull()
                ?.takeIf { it in 1..65535 } ?: return null
            if (!isValidSshHostName(host)) return null
        }
        else -> {
            // 无冒号是主机名/IPv4；多冒号是裸 IPv6（不带端口）。
            host = hostPort
            port = null
            if (!isValidSshHostName(host)) return null
        }
    }
    return SshTargetParse(
        host = host,
        username = username,
        port = port,
        suggestedName = host,
    )
}

/**
 * 自动重连总上限策略（纯逻辑，可单测）：
 * - 一个窗口内最多自动重连 [maxAttempts] 次；连接成功本身不清零计数，
 *   只有稳定连接达到 [stableMs] 后断线、或窗口过期、或用户手动连接/断开才清零，
 *   因此「连上立刻退出」的循环也会在上限处停下，不会无限重连；
 * - 自动重连尝试本身连接失败同样受同一上限约束。
 */
internal class SshAutoReconnectPolicy(
    private val maxAttempts: Int = 3,
    private val windowMs: Long = 5 * 60_000L,
    private val stableMs: Long = 60_000L,
) {
    var attempts: Int = 0
        private set
    private var windowStartedAtMs: Long? = null
    private var connectedAtMs: Long? = null

    fun reset() {
        attempts = 0
        windowStartedAtMs = null
        connectedAtMs = null
    }

    /** 连接建立时记录时刻；不清零计数（防立即退出循环绕过上限）。 */
    fun onConnected(nowMs: Long) {
        connectedAtMs = nowMs
    }

    /** 已连接会话断开：返回是否应安排一次自动重连。 */
    fun onSessionClosed(nowMs: Long): Boolean {
        val connectedAt = connectedAtMs
        connectedAtMs = null
        if (connectedAt != null && nowMs - connectedAt >= stableMs) {
            // 稳定运行足够久才断：视为一次新故障，给满新的重连窗口。
            attempts = 0
            windowStartedAtMs = null
        }
        return schedule(nowMs)
    }

    /** 自动重连尝试连接失败：返回是否还可再试（同一窗口上限）。 */
    fun onAutoConnectFailure(nowMs: Long): Boolean {
        connectedAtMs = null
        return schedule(nowMs)
    }

    private fun schedule(nowMs: Long): Boolean {
        val started = windowStartedAtMs
        if (started != null && nowMs - started > windowMs) {
            attempts = 0
            windowStartedAtMs = null
        }
        if (attempts >= maxAttempts) return false
        if (windowStartedAtMs == null) windowStartedAtMs = nowMs
        attempts += 1
        return true
    }
}
