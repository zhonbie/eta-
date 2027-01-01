package io.github.mangi.eta.agent.hive

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 蜂巢状态的本机加密存储：与 SSH 主机存储同一模式——Android Keystore
 * AES-256 密钥 + AES-GCM 加密整份 JSON，落在 noBackupFilesDir（不进云备份），
 * AtomicFile 原子写入。任务命令与输出可能含敏感内容，磁盘上不留明文；
 * 任何异常对外只给固定脱敏错误，不带命令/输出内容。
 */
internal class HiveStore(context: Context) {
    private val directory = File(context.applicationContext.noBackupFilesDir, "hive")
    private val file = AtomicFile(File(directory, "hive.bin"))
    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized
    fun load(): HivePersistedState {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) {
            return HivePersistedState()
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
                json.decodeFromString<HivePersistedState>(plaintext.toString(Charsets.UTF_8))
            } finally {
                plaintext.fill(0)
            }
        }
    }

    @Synchronized
    fun save(state: HivePersistedState) = storageOperation {
        // 任务板只留最近若干条，防止密文无限膨胀；待审批条目永远保留。
        val trimmed = state.copy(
            tasks = state.tasks.takeLast(MAX_TASKS),
            approvals = (
                state.approvals.filter { it.status == HiveApprovalStatus.PENDING } +
                    state.approvals.filter { it.status != HiveApprovalStatus.PENDING }
                        .takeLast(MAX_DECIDED_APPROVALS)
                ).sortedBy { it.createdAt },
        )
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        cipher.updateAAD(AAD)
        val plaintext = json.encodeToString(trimmed).toByteArray(Charsets.UTF_8)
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
        if (!create) throw IllegalStateException("hive_key_unavailable")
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
        throw IllegalStateException("hive_storage_failed")
    }

    private companion object {
        const val KEY_ALIAS = "eta_hive_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val MAX_BYTES = 4_194_304
        const val MAX_TASKS = 50
        const val MAX_DECIDED_APPROVALS = 100
        val AAD = "hive-v1".toByteArray(Charsets.UTF_8)
    }
}
