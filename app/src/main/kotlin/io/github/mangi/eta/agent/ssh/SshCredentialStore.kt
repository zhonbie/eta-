package io.github.mangi.eta.agent.ssh

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** SSH 主机存储失败。信息固定脱敏，不携带主机、用户名或凭据内容。 */
internal class SshStoreException(message: String) : Exception(message)

/**
 * SSH 主机与凭据的本机加密存储。
 *
 * 复用 ProviderCredentialStorage 的模式：Android Keystore 里的 AES-256 密钥 +
 * AES-GCM 加密整份 JSON，落在 noBackupFilesDir（不进云备份），AtomicFile 原子写入。
 * 主机元数据与凭据在同一份密文里，磁盘上不留明文主机清单；凭据绝不写日志。
 */
internal class SshHostStore(context: Context) {
    private val directory = File(context.applicationContext.noBackupFilesDir, "ssh")
    private val file = AtomicFile(File(directory, "hosts.bin"))
    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized
    fun list(): List<SshHost> = readRecords().map { it.toHost() }
        .sortedWith(compareByDescending<SshHost> { it.updatedAt }.thenBy { it.name.lowercase() })

    @Synchronized
    fun get(id: String): Pair<SshHost, SshCredential>? =
        readRecords().firstOrNull { it.id == id }?.let { it.toHost() to it.toCredential() }

    /**
     * 新增或更新主机。[id] 为 null 时新建并返回新 id。
     * [credential] 为 null 表示保留已存凭据（编辑时密码/私钥留空）；新建时必须提供凭据。
     * 编辑主机时保留已确认的主机指纹；地址或端口变化则清掉指纹，重新走 TOFU 确认，
     * 避免把旧服务器的信任带到新目标上。
     */
    @Synchronized
    fun upsert(
        id: String?,
        name: String,
        host: String,
        port: Int,
        username: String,
        authType: SshAuthType,
        credential: SshCredential?,
        connectionMode: SshConnectionMode = SshConnectionMode.TERMINAL_ONLY,
        startupCommand: String = "",
        workingDirectory: String = "",
        compressionEnabled: Boolean = false,
        autoConnect: Boolean = false,
        localForwardPort: Int = 0,
        remoteForwardHost: String = "127.0.0.1",
        remoteForwardPort: Int = 0,
        autoJoinHive: Boolean = false,
    ): String {
        val records = readRecords().toMutableList()
        val existing = id?.let { target -> records.firstOrNull { it.id == target } }
        val now = System.currentTimeMillis()
        val record = if (existing == null) {
            // 免凭据主机不需要任何凭据；其余认证新建时必须提供。
            val required = if (authType == SshAuthType.NONE) {
                SshCredential()
            } else {
                credential?.takeIf { !it.isEmpty }
                    ?: throw SshStoreException("credential_required")
            }
            SshHostRecord(
                id = UUID.randomUUID().toString(),
                name = name.trim(),
                host = host.trim(),
                port = port,
                username = username.trim(),
                authType = authType.name,
                connectionMode = connectionMode.name,
                startupCommand = startupCommand.trim(),
                workingDirectory = workingDirectory.trim(),
                compressionEnabled = compressionEnabled,
                autoConnect = autoConnect,
                autoJoinHive = autoJoinHive,
                localForwardPort = localForwardPort,
                remoteForwardHost = remoteForwardHost.trim().ifEmpty { "127.0.0.1" },
                remoteForwardPort = remoteForwardPort,
                password = required.password,
                privateKey = required.privateKey,
                passphrase = required.passphrase,
                certificate = required.certificate,
                updatedAt = now,
            )
        } else {
            // 目标比较对主机名大小写/尾点不敏感：只改大小写不作废已信任指纹。
            val targetChanged = !sshHostTargetEquals(existing.host, existing.port, host, port)
            existing.copy(
                name = name.trim(),
                host = host.trim(),
                port = port,
                username = username.trim(),
                authType = authType.name,
                connectionMode = connectionMode.name,
                startupCommand = startupCommand.trim(),
                workingDirectory = workingDirectory.trim(),
                compressionEnabled = compressionEnabled,
                autoConnect = autoConnect,
                autoJoinHive = autoJoinHive,
                localForwardPort = localForwardPort,
                remoteForwardHost = remoteForwardHost.trim().ifEmpty { "127.0.0.1" },
                remoteForwardPort = remoteForwardPort,
                // 免凭据时清掉旧凭据；提供了新凭据则整体替换（切换认证方式不残留旧秘密）；
                // credential 为 null 表示编辑时留空，保留已存凭据。
                password = when {
                    authType == SshAuthType.NONE -> null
                    credential != null -> credential.password
                    else -> existing.password
                },
                privateKey = when {
                    authType == SshAuthType.NONE -> null
                    credential != null -> credential.privateKey
                    else -> existing.privateKey
                },
                passphrase = when {
                    authType == SshAuthType.NONE -> null
                    credential != null -> credential.passphrase
                    else -> existing.passphrase
                },
                certificate = when {
                    authType == SshAuthType.NONE -> null
                    credential != null -> credential.certificate
                    else -> existing.certificate
                },
                knownHostKeyType = if (targetChanged) null else existing.knownHostKeyType,
                knownHostFingerprint = if (targetChanged) null else existing.knownHostFingerprint,
                knownHostBoundHost = if (targetChanged) null else existing.knownHostBoundHost,
                knownHostBoundPort = if (targetChanged) null else existing.knownHostBoundPort,
                updatedAt = now,
            )
        }
        records.removeAll { it.id == record.id }
        records += record
        writeRecords(records)
        return record.id
    }

    /**
     * 备份恢复时按原 id 合并导入主机元数据（不替换本机清单）：
     * - id 不存在：以空凭据、无指纹落入，待用户补填凭据并重新确认指纹；
     * - id 存在且目标（用户名@主机:端口）相同：更新元数据，保留本机凭据与已确认指纹
     *   （导入为免凭据时清掉旧凭据，与 [upsert] 一致）；
     * - id 存在但目标不同：跳过并计数，绝不把本机凭据/指纹套到另一台机器上。
     */
    @Synchronized
    fun importHostMetadata(hosts: List<SshHost>): SshHostImportResult {
        val (records, result) = mergeSshHostRecords(readRecords(), hosts, System.currentTimeMillis())
        if (result.insertedCount > 0 || result.updatedCount > 0) writeRecords(records)
        return result
    }

    @Synchronized
    fun delete(id: String) {
        val records = readRecords().filterNot { it.id == id }
        writeRecords(records)
    }

    /**
     * TOFU 确认通过后保存主机指纹，并绑定确认时的目标 [boundHost]:[boundPort]。
     * 记录当前目标与绑定不一致（确认后地址被改过）时拒绝写入并返回 false，
     * 绝不把对旧目标的信任套到新目标上；下次连接新目标会重新确认。
     */
    @Synchronized
    fun updateKnownHostKey(
        id: String,
        keyType: String?,
        fingerprint: String,
        boundHost: String,
        boundPort: Int,
    ): Boolean {
        var applied = false
        val records = readRecords().map { record ->
            if (record.id == id &&
                sshHostTargetEquals(record.host, record.port, boundHost, boundPort)
            ) {
                applied = true
                record.copy(
                    knownHostKeyType = keyType,
                    knownHostFingerprint = fingerprint,
                    knownHostBoundHost = boundHost.trim(),
                    knownHostBoundPort = boundPort,
                )
            } else {
                record
            }
        }
        if (applied) writeRecords(records)
        return applied
    }

    /** 清除已保存指纹，下次连接重新走首次确认。 */
    @Synchronized
    fun clearKnownHostKey(id: String) {
        val records = readRecords().map { record ->
            if (record.id == id) {
                record.copy(
                    knownHostKeyType = null,
                    knownHostFingerprint = null,
                    knownHostBoundHost = null,
                    knownHostBoundPort = null,
                )
            } else {
                record
            }
        }
        writeRecords(records)
    }

    private fun readRecords(): List<SshHostRecord> {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return emptyList()
        return storageOperation {
            val payload = readBounded(MAX_BYTES)
            check(payload.size in (IV_SIZE + 1)..MAX_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, payload, 0, IV_SIZE))
            cipher.updateAAD(AAD)
            val plaintext = cipher.doFinal(payload, IV_SIZE, payload.size - IV_SIZE)
            try {
                json.decodeFromString<List<SshHostRecord>>(plaintext.toString(Charsets.UTF_8))
            } finally {
                plaintext.fill(0)
            }
        }
    }

    private fun writeRecords(records: List<SshHostRecord>) = storageOperation {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        cipher.updateAAD(AAD)
        val plaintext = json.encodeToString(records).toByteArray(Charsets.UTF_8)
        try {
            val payload = cipher.iv + cipher.doFinal(plaintext)
            check(payload.size <= MAX_BYTES)
            check(directory.isDirectory || directory.mkdirs())
            val stream = file.startWrite()
            try {
                stream.write(payload)
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
        } finally {
            plaintext.fill(0)
        }
    }

    private fun readBounded(maxBytes: Int): ByteArray = file.openRead().use { input ->
        val buffer = ByteArray(maxBytes + 1)
        var size = 0
        while (size < buffer.size) {
            val count = input.read(buffer, size, buffer.size - size)
            if (count < 0) break
            size += count
        }
        check(size <= maxBytes)
        buffer.copyOf(size)
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) throw SshStoreException("credential_key_unavailable")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generateKey()
        }
    }

    private inline fun <T> storageOperation(block: () -> T): T = try {
        block()
    } catch (error: SshStoreException) {
        throw error
    } catch (_: Exception) {
        // 底层异常信息可能带路径或内容细节，对外只给固定脱敏错误。
        throw SshStoreException("credential_storage_failed")
    }

    private companion object {
        const val KEY_ALIAS = "eta_ssh_hosts_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val MAX_BYTES = 1_048_576
        val AAD = "ssh-hosts-v1".toByteArray(Charsets.UTF_8)
    }
}

@Serializable
internal data class SshHostRecord(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val authType: String,
    // 二期字段：旧版本存档没有这些键，靠默认值兼容读取。
    val connectionMode: String = SshConnectionMode.TERMINAL_ONLY.name,
    val startupCommand: String = "",
    val workingDirectory: String = "",
    val compressionEnabled: Boolean = false,
    // 二期字段：自动连接、已有实例转发、证书；旧存档缺键靠默认值兼容。
    val autoConnect: Boolean = false,
    // 蜂巢字段：旧存档没有这个键，靠默认值兼容读取。
    val autoJoinHive: Boolean = false,
    val localForwardPort: Int = 0,
    val remoteForwardHost: String = "127.0.0.1",
    val remoteForwardPort: Int = 0,
    val password: String? = null,
    val privateKey: String? = null,
    val passphrase: String? = null,
    val certificate: String? = null,
    val knownHostKeyType: String? = null,
    val knownHostFingerprint: String? = null,
    // 指纹绑定目标：旧存档没有这两个键，读出时按记录当时目标补齐（见 toHost）。
    val knownHostBoundHost: String? = null,
    val knownHostBoundPort: Int? = null,
    val updatedAt: Long = 0L,
) {
    fun toHost(): SshHost {
        val parsedAuthType = runCatching { SshAuthType.valueOf(authType) }
            .getOrDefault(SshAuthType.PASSWORD)
        return SshHost(
            id = id,
            name = name,
            host = host,
            port = port,
            username = username,
            authType = parsedAuthType,
            connectionMode = runCatching { SshConnectionMode.valueOf(connectionMode) }
                .getOrDefault(SshConnectionMode.TERMINAL_ONLY),
            startupCommand = startupCommand,
            workingDirectory = workingDirectory,
            compressionEnabled = compressionEnabled,
            autoConnect = autoConnect,
            autoJoinHive = autoJoinHive,
            localForwardPort = localForwardPort,
            remoteForwardHost = remoteForwardHost,
            remoteForwardPort = remoteForwardPort,
            knownHostKeyType = knownHostKeyType,
            knownHostFingerprint = knownHostFingerprint,
            // 旧存档的指纹是在当时目标上确认的、且改目标时已被清掉，
            // 因此缺绑定字段时按记录当前 host:port 补齐是安全的。
            knownHostBoundHost = knownHostBoundHost
                ?: host.takeIf { !knownHostFingerprint.isNullOrBlank() },
            knownHostBoundPort = knownHostBoundPort
                ?: port.takeIf { !knownHostFingerprint.isNullOrBlank() },
            updatedAt = updatedAt,
            hasCredential = toCredential().isCompleteFor(parsedAuthType),
        )
    }

    fun toCredential(): SshCredential = SshCredential(
        password = password,
        privateKey = privateKey,
        passphrase = passphrase,
        certificate = certificate,
    )

    // 防止误打日志时把凭据带出来。
    override fun toString(): String = "SshHostRecord(id=$id, redacted)"
}

/** 备份合并导入的结果计数；[hostIds] 为合并后本机全部主机 id（供对话归属归一化）。 */
internal data class SshHostImportResult(
    val insertedCount: Int,
    val updatedCount: Int,
    val skippedCount: Int,
    val hostIds: Set<String>,
)

/**
 * 主机元数据合并的纯逻辑（与加密落盘分离，便于单测）：
 * 保留 id 合并、目标不同跳过，凭据与指纹只保留本机已有的，导入侧一律不带。
 */
internal fun mergeSshHostRecords(
    existing: List<SshHostRecord>,
    imported: List<SshHost>,
    now: Long,
): Pair<List<SshHostRecord>, SshHostImportResult> {
    val records = existing.toMutableList()
    var inserted = 0
    var updated = 0
    var skipped = 0
    for (host in imported) {
        val index = records.indexOfFirst { it.id == host.id }
        if (index < 0) {
            records += SshHostRecord(
                id = host.id,
                name = host.name.trim(),
                host = host.host.trim(),
                port = host.port,
                username = host.username.trim(),
                authType = host.authType.name,
                connectionMode = host.connectionMode.name,
                startupCommand = host.startupCommand.trim(),
                workingDirectory = host.workingDirectory.trim(),
                compressionEnabled = host.compressionEnabled,
                autoConnect = host.autoConnect,
                autoJoinHive = host.autoJoinHive,
                localForwardPort = host.localForwardPort,
                remoteForwardHost = host.remoteForwardHost.trim().ifEmpty { "127.0.0.1" },
                remoteForwardPort = host.remoteForwardPort,
                // 凭据与指纹绝不随备份恢复：新主机待补凭据、重新走 TOFU 确认。
                updatedAt = host.updatedAt.takeIf { it > 0 } ?: now,
            )
            inserted++
            continue
        }
        val current = records[index]
        val sameTarget = current.username == host.username.trim() &&
            sshHostTargetEquals(current.host, current.port, host.host, host.port)
        if (!sameTarget) {
            skipped++
            continue
        }
        records[index] = current.copy(
            name = host.name.trim(),
            host = host.host.trim(),
            port = host.port,
            username = host.username.trim(),
            authType = host.authType.name,
            connectionMode = host.connectionMode.name,
            startupCommand = host.startupCommand.trim(),
            workingDirectory = host.workingDirectory.trim(),
            compressionEnabled = host.compressionEnabled,
            autoConnect = host.autoConnect,
            // 蜂巢自动加入是本机偏好：备份未必带这个字段，合并时保留本机设置。
            autoJoinHive = current.autoJoinHive || host.autoJoinHive,
            localForwardPort = host.localForwardPort,
            remoteForwardHost = host.remoteForwardHost.trim().ifEmpty { "127.0.0.1" },
            remoteForwardPort = host.remoteForwardPort,
            // 保留本机凭据与已确认指纹；改为免凭据时清掉旧秘密。
            password = if (host.authType == SshAuthType.NONE) null else current.password,
            privateKey = if (host.authType == SshAuthType.NONE) null else current.privateKey,
            passphrase = if (host.authType == SshAuthType.NONE) null else current.passphrase,
            certificate = if (host.authType == SshAuthType.NONE) null else current.certificate,
            updatedAt = now,
        )
        updated++
    }
    return records to SshHostImportResult(
        insertedCount = inserted,
        updatedCount = updated,
        skippedCount = skipped,
        hostIds = records.mapTo(mutableSetOf()) { it.id },
    )
}
