package io.github.mangi.eta.agent.devicepair

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 设备配对与已登录设备管理（clean-room 自研）。
 *
 * 安全模型：
 * - 配对码一次性、10 分钟过期：本机只存 SHA-256 哈希，明文只在生成时
 *   显示一次；兑换成功立即作废，连续输错 5 次也作废防爆破；
 * - 每台已配对设备发一个随机设备令牌，只存哈希，明文只显示/下发一次；
 * - 撤销设备真实生效：撤销即清掉令牌哈希，网页控制台每次请求都校验，
 *   已撤销设备的令牌立刻 401；
 * - 全部状态 Keystore AES-GCM 加密落盘（noBackupFilesDir），令牌与配对码
 *   不进日志、不进备份。
 *
 * 仓库现有依赖没有扫码/二维码库、也没有相机权限，因此配对走文本码：
 * 在另一台设备打开本机网页控制台的配对页输入文本码，或在本页手动输入
 * 兑换。没有假装能扫码。
 */

internal const val PAIRING_CODE_TTL_MS = 10 * 60 * 1000L
internal const val PAIRING_MAX_ATTEMPTS = 5

@Serializable
internal data class PairedDevice(
    val id: String,
    val name: String,
    /** 设备令牌的 SHA-256 哈希；撤销后清空，令牌立即失效。 */
    val tokenHash: String,
    val createdAt: Long,
    val lastSeenAt: Long = 0L,
    val revokedAt: Long = 0L,
) {
    val revoked: Boolean get() = revokedAt > 0L
}

@Serializable
internal data class PairedDevicesState(
    val devices: List<PairedDevice> = emptyList(),
    /** 待兑换配对码的哈希；明文不落盘。 */
    val pendingCodeHash: String = "",
    val pendingExpiresAt: Long = 0L,
    val pendingAttempts: Int = 0,
)

/** 配对码规范化：去空白/连字符、转大写，输入时大小写与分隔不敏感。 */
internal fun normalizePairingCode(raw: String): String =
    raw.trim().uppercase().filter { it.isLetterOrDigit() }

/** 配对码/令牌哈希（带域分隔前缀，避免与其它哈希混用）。 */
internal fun pairingSecretHash(secret: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(("baize-pairing-v1:" + secret).toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

internal fun pairingCodeExpired(expiresAt: Long, now: Long): Boolean =
    expiresAt <= 0L || now >= expiresAt

/** 常量时间比较两个哈希，避免时序侧信道。 */
internal fun pairingHashEquals(a: String, b: String): Boolean =
    a.isNotEmpty() && b.isNotEmpty() &&
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

/** 生成一次性配对码明文（BZ-XXXX-XXXX-XXXX，易读字母表去掉易混字符）。 */
internal fun newPairingCodePlaintext(random: SecureRandom = SecureRandom()): String {
    val alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    fun group(): String = buildString {
        repeat(4) { append(alphabet[random.nextInt(alphabet.length)]) }
    }
    return "BZ-" + group() + "-" + group() + "-" + group()
}

/** 生成设备令牌明文（32 字节随机，URL 安全 Base64）。 */
internal fun newDeviceTokenPlaintext(random: SecureRandom = SecureRandom()): String {
    val bytes = ByteArray(32)
    random.nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

internal object PairedDeviceManager {
    private val lock = Any()
    private var store: PairedDeviceStore? = null
    private var state = PairedDevicesState()

    private val _devices = MutableStateFlow<List<PairedDevice>>(emptyList())
    val devices: StateFlow<List<PairedDevice>> = _devices.asStateFlow()

    private val _pendingExpiresAt = MutableStateFlow(0L)
    /** 当前待兑换配对码的过期时间；0 表示没有待兑换的码。 */
    val pendingExpiresAt: StateFlow<Long> = _pendingExpiresAt.asStateFlow()

    fun initialize(context: Context) {
        if (store != null) return
        synchronized(lock) {
            if (store != null) return
            val deviceStore = PairedDeviceStore(context.applicationContext)
            store = deviceStore
            state = runCatching { deviceStore.load() }.getOrDefault(PairedDevicesState())
            // 过期的待兑换码直接清掉，不留可试的尾巴。
            if (pairingCodeExpired(state.pendingExpiresAt, System.currentTimeMillis())) {
                state = state.copy(pendingCodeHash = "", pendingExpiresAt = 0L, pendingAttempts = 0)
                persistLocked()
            }
            publishLocked()
        }
    }

    /**
     * 生成新的一次性配对码并返回明文（只此一次）。旧码立即作废。
     * 调用方只在内存里展示，绝不写日志。
     */
    fun generatePairingCode(): String {
        val code = newPairingCodePlaintext()
        synchronized(lock) {
            state = state.copy(
                pendingCodeHash = pairingSecretHash(normalizePairingCode(code)),
                pendingExpiresAt = System.currentTimeMillis() + PAIRING_CODE_TTL_MS,
                pendingAttempts = 0,
            )
            publishLocked()
            persistLocked()
        }
        return code
    }

    /** 主动作废当前配对码。 */
    fun cancelPairingCode() {
        synchronized(lock) {
            state = state.copy(pendingCodeHash = "", pendingExpiresAt = 0L, pendingAttempts = 0)
            publishLocked()
            persistLocked()
        }
    }

    sealed interface RedeemResult {
        data class Success(val device: PairedDevice, val token: String) : RedeemResult
        data object InvalidOrExpired : RedeemResult
    }

    /**
     * 兑换配对码添加设备：校验哈希+过期+尝试次数，成功即作废配对码，
     * 返回新设备与只显示一次的设备令牌明文。
     */
    fun redeemPairingCode(code: String, deviceName: String): RedeemResult {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val pendingHash = state.pendingCodeHash
            if (pendingHash.isEmpty() || pairingCodeExpired(state.pendingExpiresAt, now)) {
                state = state.copy(pendingCodeHash = "", pendingExpiresAt = 0L, pendingAttempts = 0)
                publishLocked()
                persistLocked()
                return RedeemResult.InvalidOrExpired
            }
            val candidate = pairingSecretHash(normalizePairingCode(code))
            if (!pairingHashEquals(candidate, pendingHash)) {
                val attempts = state.pendingAttempts + 1
                state = if (attempts >= PAIRING_MAX_ATTEMPTS) {
                    state.copy(pendingCodeHash = "", pendingExpiresAt = 0L, pendingAttempts = 0)
                } else {
                    state.copy(pendingAttempts = attempts)
                }
                publishLocked()
                persistLocked()
                return RedeemResult.InvalidOrExpired
            }
            val token = newDeviceTokenPlaintext()
            val device = PairedDevice(
                id = UUID.randomUUID().toString(),
                name = deviceName.trim().ifEmpty { "未命名设备" }.take(40),
                tokenHash = pairingSecretHash(token),
                createdAt = now,
                lastSeenAt = now,
            )
            state = state.copy(
                devices = state.devices + device,
                pendingCodeHash = "",
                pendingExpiresAt = 0L,
                pendingAttempts = 0,
            )
            publishLocked()
            persistLocked()
            return RedeemResult.Success(device, token)
        }
    }

    /**
     * 校验设备令牌（网页控制台每次请求调用）：命中未撤销设备返回它并
     * 更新最近活跃；撤销/未知令牌返回 null。
     */
    fun authenticateToken(token: String): PairedDevice? {
        if (token.isBlank()) return null
        val candidate = pairingSecretHash(token.trim())
        synchronized(lock) {
            val device = state.devices.firstOrNull {
                !it.revoked && pairingHashEquals(candidate, it.tokenHash)
            } ?: return null
            val now = System.currentTimeMillis()
            if (now - device.lastSeenAt > 60_000L) {
                state = state.copy(
                    devices = state.devices.map {
                        if (it.id == device.id) it.copy(lastSeenAt = now) else it
                    },
                )
                publishLocked()
                persistLocked()
            }
            return device.copy(lastSeenAt = maxOf(device.lastSeenAt, now))
        }
    }

    /** 撤销设备：清令牌哈希并记撤销时间，令牌立即失效（真实生效）。 */
    fun revokeDevice(deviceId: String) {
        synchronized(lock) {
            state = state.copy(
                devices = state.devices.map {
                    if (it.id == deviceId && !it.revoked) {
                        it.copy(tokenHash = "", revokedAt = System.currentTimeMillis())
                    } else {
                        it
                    }
                },
            )
            publishLocked()
            persistLocked()
        }
    }

    /** 删除一条设备记录（已撤销的清理用；未撤销的先撤销再删）。 */
    fun deleteDevice(deviceId: String) {
        synchronized(lock) {
            state = state.copy(
                devices = state.devices.filterNot { it.id == deviceId && it.revoked },
            )
            publishLocked()
            persistLocked()
        }
    }

    private fun publishLocked() {
        _devices.value = state.devices
        _pendingExpiresAt.value =
            if (state.pendingCodeHash.isEmpty()) 0L else state.pendingExpiresAt
    }

    private fun persistLocked() {
        val deviceStore = store ?: return
        runCatching { deviceStore.save(state) }
    }
}

/** 配对状态加密存储：与 SSH/蜂巢同一模式（Keystore AES-GCM + AtomicFile）。 */
internal class PairedDeviceStore(context: Context) {
    private val directory = File(context.applicationContext.noBackupFilesDir, "devices")
    private val file = AtomicFile(File(directory, "pairing.bin"))
    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized
    fun load(): PairedDevicesState {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) {
            return PairedDevicesState()
        }
        return storageOperation {
            val payload = readBounded(MAX_BYTES)
            check(payload.size in (IV_SIZE + 1)..MAX_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(create = false),
                GCMParameterSpec(128, payload, 0, IV_SIZE),
            )
            cipher.updateAAD(AAD)
            val plaintext = cipher.doFinal(payload, IV_SIZE, payload.size - IV_SIZE)
            try {
                json.decodeFromString<PairedDevicesState>(plaintext.toString(Charsets.UTF_8))
            } finally {
                plaintext.fill(0)
            }
        }
    }

    @Synchronized
    fun save(state: PairedDevicesState) = storageOperation {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        cipher.updateAAD(AAD)
        val plaintext = json.encodeToString(state).toByteArray(Charsets.UTF_8)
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
        if (!create) throw IllegalStateException("device_key_unavailable")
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
    } catch (error: IllegalStateException) {
        throw error
    } catch (_: Exception) {
        throw IllegalStateException("device_storage_failed")
    }

    private companion object {
        const val KEY_ALIAS = "eta_devices_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val MAX_BYTES = 1_048_576
        val AAD = "devices-v1".toByteArray(Charsets.UTF_8)
    }
}
