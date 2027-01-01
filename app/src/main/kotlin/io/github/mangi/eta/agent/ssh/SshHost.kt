package io.github.mangi.eta.agent.ssh

import java.security.MessageDigest
import java.util.Base64

/** SSH 主机的认证方式：一期只支持密码与粘贴导入的私钥。 */
internal enum class SshAuthType {
    PASSWORD,
    PRIVATE_KEY,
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
    val knownHostKeyType: String? = null,
    val knownHostFingerprint: String? = null,
    val updatedAt: Long = 0L,
) {
    /** 列表副标题用的连接目标，如 `root@example.com:22`。不含凭据。 */
    val target: String get() = "$username@$host:$port"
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
    if (trimmedHost.any { it.isWhitespace() } ||
        trimmedHost.contains("://") ||
        trimmedHost.contains('/') ||
        trimmedHost.contains('@')
    ) {
        return SshHostInputError.HOST_INVALID
    }
    val port = portText.trim().toIntOrNull()
    if (port == null || port !in 1..65535) return SshHostInputError.PORT_INVALID
    val trimmedUser = username.trim()
    if (trimmedUser.isBlank()) return SshHostInputError.USERNAME_BLANK
    if (trimmedUser.any { it.isWhitespace() || it == '@' }) return SshHostInputError.USERNAME_INVALID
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
