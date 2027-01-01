package io.github.mangi.eta.agent.ssh

import java.security.MessageDigest
import java.util.Base64

/** SSH 主机的认证方式：一期只支持密码与粘贴导入的私钥。 */
internal enum class SshAuthType {
    PASSWORD,
    PRIVATE_KEY,
    /** 免凭据：只走 SSH none 认证（服务器须允许，如内网跳板/已授权通道）。 */
    NONE,
    /** 证书：私钥 + OpenSSH 证书（*-cert.pub 内容），以证书身份认证。 */
    CERTIFICATE,
}

/**
 * 连接方式（添加/编辑主机页三段选择），语义都是真实执行的：
 * - [TERMINAL_ONLY] 仅 Agent：只建 SSH 连接供终端与 ssh_exec 等工具使用，
 *   不启动任何远程进程（填了工作目录则 shell 连接后先 cd 过去）；
 * - [STARTUP_COMMAND] 托管实例：连接时经 exec 通道确保启动命令在远程后台运行
 *   （优先 tmux 会话复用，无 tmux 时 pid 文件 + nohup），已在运行则复用不重复启动；
 * - [EXISTING_SESSION] 已有实例：远程服务已在运行，连接时建立本地端口转发隧道
 *   （127.0.0.1:本地端口 -> 远程主机:远程端口）并显示本地地址，不启动进程；
 * - [CODEX_AGENT] Codex Agent：远程主机上装有 Codex CLI，连接时经 exec 通道
 *   探测 `codex --version` 与工作目录并如实显示状态（未装/目录不存在/已就绪）；
 *   对话归属这台主机时消息直接交远程 Codex 执行（ssh_codex，工作目录为
 *   [SshHost.workingDirectory]，同一对话复用 Codex 会话），不经本机模型转发。
 * 枚举名沿用一期存档值，避免旧主机记录失效；界面文案为「仅 Agent/托管实例/已有实例/Codex Agent」。
 */
internal enum class SshConnectionMode {
    TERMINAL_ONLY,
    STARTUP_COMMAND,
    EXISTING_SESSION,
    CODEX_AGENT,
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
    /** 打开应用时自动连接这台主机（与「连接上次主机」相互独立，可多台）。 */
    val autoConnect: Boolean = false,
    /** 已有实例模式的本地转发端口（绑 127.0.0.1）；0 表示未配置。 */
    val localForwardPort: Int = 0,
    /** 已有实例模式转发到的远程地址（从 SSH 服务器视角解析），默认本机回环。 */
    val remoteForwardHost: String = "127.0.0.1",
    /** 已有实例模式转发到的远程端口；0 表示未配置。 */
    val remoteForwardPort: Int = 0,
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
    /**
     * 本机是否已存有与 [authType] 匹配的凭据（存储层读出时按凭据完整性计算，
     * 不落盘、不进备份）。备份恢复的新主机没有凭据，为 false，界面标「待补凭据」；
     * 直接构造的主机（表单草稿、测试连接）默认 true。
     */
    val hasCredential: Boolean = true,
    /** 保存后自动成为蜂巢席位（添加/编辑主机页开关，蜂巢页可被拉进来一起做事）。 */
    val autoJoinHive: Boolean = false,
) {
    /** 需要凭据但本机还没存（多为备份恢复后待补填）；免凭据主机恒为 false。 */
    val credentialPending: Boolean
        get() = authType != SshAuthType.NONE && !hasCredential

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
    /** OpenSSH 证书文本（*-cert.pub 一行内容）；仅证书认证使用，同样只进加密存储。 */
    val certificate: String? = null,
) {
    val isEmpty: Boolean
        get() = password.isNullOrEmpty() && privateKey.isNullOrBlank() &&
            passphrase.isNullOrEmpty() && certificate.isNullOrBlank()

    override fun toString(): String = "SshCredential(redacted)"
}

/** 凭据是否足以按 [authType] 发起认证；不足即「待补凭据」，连接前直接明确报错。 */
internal fun SshCredential.isCompleteFor(authType: SshAuthType): Boolean = when (authType) {
    SshAuthType.PASSWORD -> !password.isNullOrEmpty()
    SshAuthType.PRIVATE_KEY -> !privateKey.isNullOrBlank()
    SshAuthType.CERTIFICATE -> !privateKey.isNullOrBlank() && !certificate.isNullOrBlank()
    SshAuthType.NONE -> true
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
    CERTIFICATE_BLANK,
    CERTIFICATE_INVALID,
    FORWARD_PORT_INVALID,
    FORWARD_HOST_INVALID,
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
    certificate: String = "",
    connectionMode: SshConnectionMode = SshConnectionMode.TERMINAL_ONLY,
    localForwardPort: Int = 0,
    remoteForwardHost: String = "127.0.0.1",
    remoteForwardPort: Int = 0,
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
        SshAuthType.NONE -> Unit
        SshAuthType.CERTIFICATE -> {
            val key = privateKey.trim()
            if (key.isNotBlank() && !looksLikePrivateKey(key)) {
                return SshHostInputError.PRIVATE_KEY_INVALID
            }
            if (key.isBlank() && !hasStoredCredential) {
                return SshHostInputError.PRIVATE_KEY_BLANK
            }
            val cert = certificate.trim()
            if (cert.isBlank()) {
                if (!hasStoredCredential) return SshHostInputError.CERTIFICATE_BLANK
            } else if (!looksLikeCertificate(cert)) {
                return SshHostInputError.CERTIFICATE_INVALID
            }
        }
    }
    // 已有实例模式必须给出可用的转发目标，否则隧道建不起来、模式就是假的。
    if (connectionMode == SshConnectionMode.EXISTING_SESSION) {
        validateSshForward(localForwardPort, remoteForwardHost, remoteForwardPort)
            ?.let { return it }
    }
    return null
}

/** 粗检 OpenSSH 证书文本：`<type>-cert-v01@openssh.com <base64> [注释]`。 */
internal fun looksLikeCertificate(text: String): Boolean {
    val parts = text.trim().split(Regex("\\s+"))
    if (parts.size < 2) return false
    if (!parts[0].endsWith("-cert-v01@openssh.com")) return false
    return decodeCertificateBlob(text) != null
}

/** 解码证书的 base64 blob（传给 JSch addIdentity 的公钥/证书字节）；失败返回 null。 */
internal fun decodeCertificateBlob(text: String): ByteArray? {
    val parts = text.trim().split(Regex("\\s+"))
    if (parts.size < 2) return null
    return runCatching { Base64.getDecoder().decode(parts[1]) }
        .getOrNull()
        ?.takeIf { it.isNotEmpty() }
}

/**
 * 校验本地端口转发参数。本地端口只绑 127.0.0.1；1024 以下在 Android 上
 * 普通应用通常绑不了，直接拒绝并提示换高端口，避免连接时才失败。
 */
internal fun validateSshForward(
    localPort: Int,
    remoteHost: String,
    remotePort: Int,
): SshHostInputError? {
    if (localPort !in 1024..65535 || remotePort !in 1..65535) {
        return SshHostInputError.FORWARD_PORT_INVALID
    }
    if (!isValidSshHostName(remoteHost.trim())) {
        return SshHostInputError.FORWARD_HOST_INVALID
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
 * 连接 shell 打开后要自动发送的输入：只有工作目录 cd。
 * 托管实例的启动与已有实例的隧道在建连阶段经 exec/转发完成，不占用 shell。
 */
internal fun sshStartupInput(
    host: SshHost,
    includeStartupCommand: Boolean = true,
): String? {
    // 托管实例的启动命令经 exec 通道在后台确保运行（见 sshManagedEnsureCommand），
    // 已有实例只建端口转发隧道；两者都不再往 shell 里塞命令，shell 只做 cd。
    // includeStartupCommand 保留参数兼容旧调用方（自动重连语义由 exec 确保逻辑保证幂等）。
    val workDir = host.workingDirectory.trim()
    if (workDir.isEmpty()) return null
    return "cd -- " + sshShellQuote(workDir) + "\n"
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

/** ssh_exec 输出截断上限（字符）；超出部分丢弃并在结果里标记 truncated。 */
internal const val SSH_EXEC_OUTPUT_LIMIT = 16_000

/** ssh_exec 超时上限（秒）；模型传再大也钳到这里，避免一条命令挂死整个运行。 */
internal const val SSH_EXEC_TIMEOUT_MAX_SECONDS = 180

/** 截断远程输出；返回 (文本, 是否截断)。按字符截，不切坏代理对的概率可接受。 */
internal fun truncateSshOutput(text: String, limit: Int = SSH_EXEC_OUTPUT_LIMIT): Pair<String, Boolean> =
    if (text.length <= limit) text to false else text.take(limit) to true

/** 把模型给的超时（秒，可空/非法）钳到 1..180，缺省 60。 */
internal fun clampSshExecTimeoutSeconds(raw: Int?): Int =
    (raw ?: 60).coerceIn(1, SSH_EXEC_TIMEOUT_MAX_SECONDS)

/**
 * 组装 exec 通道实际执行的命令：有工作目录先 cd（引用防拼命令），
 * 再 exec 用户命令本身，使退出码就是命令的退出码。
 */
internal fun buildSshExecCommand(command: String, cwd: String?): String {
    val dir = cwd?.trim().orEmpty()
    return if (dir.isEmpty()) command else "cd -- " + sshShellQuote(dir) + " && exec sh -c " +
        sshShellQuote(command)
}

/** 托管实例的 tmux 会话名：由主机 id 派生，同一主机多次连接复用同一会话。 */
internal fun sshManagedSessionName(hostId: String): String =
    "baize-" + hostId.filter { it.isLetterOrDigit() }.take(12).ifEmpty { "host" }

/**
 * 托管实例「确保运行」命令（经 exec 通道执行，幂等）：
 * 远程有 tmux 时用 tmux 会话复用（已存在直接报 running）；
 * 没有 tmux 时退到 pid 文件 + nohup 后台进程，pid 存活则复用。
 * 输出一行状态：`running:tmux:<name>` / `started:tmux:<name>` /
 * `running:pid:<pid>` / `started:pid:<pid>`，供界面与工具如实显示。
 * 启动命令为空时返回 null（托管模式没填命令等于仅 Agent，不假装启动了什么）。
 */
internal fun sshManagedEnsureCommand(host: SshHost): String? {
    val command = host.startupCommand.trim()
    if (command.isEmpty()) return null
    val session = sshShellQuote(sshManagedSessionName(host.id))
    val workDir = host.workingDirectory.trim()
    val cdPart = if (workDir.isEmpty()) "" else "cd -- " + sshShellQuote(workDir) + " && "
    val inner = sshShellQuote(cdPart + command)
    val pidDir = "\"\$HOME/.baize-ssh\""
    val pidFile = "\"\$HOME/.baize-ssh/" + sshManagedSessionName(host.id) + ".pid\""
    val logFile = "\"\$HOME/.baize-ssh/" + sshManagedSessionName(host.id) + ".log\""
    return listOf(
        "if command -v tmux >/dev/null 2>&1; then",
        "  if tmux has-session -t $session 2>/dev/null; then echo \"running:tmux:\"$session;",
        "  else tmux new-session -d -s $session sh -c $inner && echo \"started:tmux:\"$session; fi;",
        "else",
        "  mkdir -p $pidDir;",
        "  if [ -f $pidFile ] && kill -0 \"\$(cat $pidFile)\" 2>/dev/null; then",
        "    echo \"running:pid:\$(cat $pidFile)\";",
        "  else",
        "    nohup sh -c $inner >$logFile 2>&1 & echo \$! > $pidFile;",
        "    echo \"started:pid:\$(cat $pidFile)\";",
        "  fi;",
        "fi",
    ).joinToString("\n")
}

/** 托管实例停止命令：杀 tmux 会话或 pid 文件进程；没在运行也返回成功状态行。 */
internal fun sshManagedStopCommand(host: SshHost): String {
    val session = sshShellQuote(sshManagedSessionName(host.id))
    val pidFile = "\"\$HOME/.baize-ssh/" + sshManagedSessionName(host.id) + ".pid\""
    return listOf(
        "if command -v tmux >/dev/null 2>&1 && tmux has-session -t $session 2>/dev/null; then",
        "  tmux kill-session -t $session && echo \"stopped:tmux:\"$session;",
        "elif [ -f $pidFile ]; then",
        "  kill \"\$(cat $pidFile)\" 2>/dev/null; rm -f $pidFile; echo \"stopped:pid\";",
        "else echo \"not-running\"; fi",
    ).joinToString("\n")
}


/** ssh_codex 单次执行超时上限（秒）；Codex 任务常跑数分钟，上限放宽但仍有界。 */
internal const val SSH_CODEX_TIMEOUT_MAX_SECONDS = 1_800

/** 把模型/调用方给的 Codex 超时（秒，可空/非法）钳到 30..1800，缺省 600。 */
internal fun clampSshCodexTimeoutSeconds(raw: Int?): Int =
    (raw ?: 600).coerceIn(30, SSH_CODEX_TIMEOUT_MAX_SECONDS)

/**
 * 非交互 SSH exec 的 PATH 补齐：远程登录 shell 的 PATH 常不含用户级安装目录
 * （~/.local/bin、npm 全局 bin），不补齐会把装了的 Codex 误报成未安装。
 */
internal const val SSH_CODEX_PATH_PREFIX =
    "export PATH=\"\$HOME/.local/bin:\$HOME/.npm-global/bin:/usr/local/bin:\$PATH\"; "

/**
 * Codex Agent 连接探测命令（经 exec 通道，幂等只读）：输出一行状态
 * `codex:ready:<版本>` / `codex:not-installed` / `codex:workdir-missing` /
 * `codex:probe-failed`，供界面与工具如实显示，绝不假装已就绪。
 */
internal fun sshCodexProbeCommand(host: SshHost): String {
    val workDir = host.workingDirectory.trim()
    val workDirCheck = if (workDir.isEmpty()) {
        ""
    } else {
        "if [ ! -d " + sshShellQuote(workDir) + " ]; then echo 'codex:workdir-missing'; exit 0; fi; "
    }
    return SSH_CODEX_PATH_PREFIX +
        "if ! command -v codex >/dev/null 2>&1; then echo 'codex:not-installed'; exit 0; fi; " +
        workDirCheck +
        "v=\"\$(codex --version 2>/dev/null | head -n 1)\"; " +
        "if [ -n \"\$v\" ]; then echo \"codex:ready:\$v\"; else echo 'codex:probe-failed'; fi"
}

/**
 * 组装远程 Codex 非交互执行命令：提示词经 stdin 传入（`codex exec -`），
 * 避免提示词被 shell/参数解析误读；`--json` 输出 JSONL 事件供解析最终回复、
 * 会话 id（thread_id）与用量。[resumeSessionId] 非空时复用该 Codex 会话续跑，
 * 否则新开会话。工作目录由 exec 通道的 cwd 参数切入，不在此重复 cd。
 * 沙箱固定 workspace-write：可在工作目录内改文件，越界写入被 Codex 自身拦截。
 */
internal fun buildSshCodexCommand(prompt: String, resumeSessionId: String?): String {
    val quotedPrompt = sshShellQuote(prompt)
    val sessionId = resumeSessionId?.trim().orEmpty()
    return if (sessionId.isEmpty()) {
        SSH_CODEX_PATH_PREFIX +
            "printf %s $quotedPrompt | codex exec --json --skip-git-repo-check " +
            "--sandbox workspace-write -"
    } else {
        SSH_CODEX_PATH_PREFIX +
            "printf %s $quotedPrompt | codex exec resume --json " +
            sshShellQuote(sessionId) + " -"
    }
}

/** Codex 状态行的人话展示；未知状态原样返回，不编造。 */
internal fun sshCodexStatusLabel(status: String): String = when {
    status.startsWith("codex:ready:") ->
        "Codex Agent 已就绪（" + status.removePrefix("codex:ready:") + "）"
    status == "codex:not-installed" -> "Codex Agent 未安装（远程未找到 codex 命令）"
    status == "codex:workdir-missing" -> "Codex Agent 工作目录不存在"
    status == "codex:probe-failed" -> "Codex Agent 探测失败（codex --version 无输出）"
    status == "codex:running" -> "Codex Agent 运行中"
    else -> status
}

/** SFTP 路径拼接：远程路径一律用 `/`，处理根目录与尾斜杠。 */
internal fun sftpJoinPath(parent: String, name: String): String {
    val cleanName = name.trim().trim('/')
    if (cleanName.isEmpty()) return parent.ifEmpty { "/" }
    val cleanParent = parent.trim().trimEnd('/')
    return if (cleanParent.isEmpty()) "/$cleanName" else "$cleanParent/$cleanName"
}

/** SFTP 上级目录；根目录的上级仍是根目录。 */
internal fun sftpParentPath(path: String): String {
    val clean = path.trim().trimEnd('/')
    if (clean.isEmpty() || clean == "/") return "/"
    val index = clean.lastIndexOf('/')
    return if (index <= 0) "/" else clean.substring(0, index)
}

/** 延迟展示：TCP 建连 + SSH 握手/认证两段实测毫秒。 */
internal fun formatSshLatency(tcpMs: Long, handshakeMs: Long): String =
    "TCP ${tcpMs}ms · SSH ${handshakeMs}ms · 合计 ${tcpMs + handshakeMs}ms"
