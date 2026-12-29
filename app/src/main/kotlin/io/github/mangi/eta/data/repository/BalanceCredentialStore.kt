package io.github.mangi.eta.data.repository

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 单个供应商的中转站登录配置：地址、账号与密码/Token。
 *
 * [secret] 既可能是中转站登录密码，也可能是访问令牌（access token）；
 * 余额查询时优先把它当 Bearer Token 使用，账号+密码则用于 new-api 风格的登录换取会话。
 * 该结构只在内存与加密文件中存在，绝不写入日志。
 */
@Serializable
internal data class BalanceCredential(
    val providerId: String,
    val baseUrl: String,
    val account: String = "",
    val secret: String = "",
)

/**
 * 中转站登录凭据的加密存储，模式与 ProviderCredentialStorage 一致：
 * Android Keystore 中的 AES-256-GCM 密钥加密，密文落在 noBackupFilesDir，
 * providerId 作为 AAD 绑定，文件名是 providerId 的 SHA-256，避免明文 id 落盘。
 *
 * 与登录凭据存储不同，这里所有操作失败都以 null/false 返回而不抛异常，
 * 由设置页把「保存失败/读取失败」明确展示给用户，不假装成功。
 */
internal class BalanceCredentialStore(context: Context) {
    private val directory = File(context.applicationContext.noBackupFilesDir, "balance_credentials")
    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized
    fun read(providerId: String): BalanceCredential? {
        if (providerId.isBlank()) return null
        val file = file(providerId)
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return null
        return runCatching {
            val payload = readBounded(file, MAX_BYTES)
            check(payload.size in (IV_SIZE + 1)..MAX_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, payload, 0, IV_SIZE))
            cipher.updateAAD(providerId.toByteArray(Charsets.UTF_8))
            val plaintext = cipher.doFinal(payload, IV_SIZE, payload.size - IV_SIZE)
            try {
                json.decodeFromString<BalanceCredential>(plaintext.toString(Charsets.UTF_8))
            } finally {
                plaintext.fill(0)
            }
        }.getOrNull()
    }

    @Synchronized
    fun write(credential: BalanceCredential): Boolean {
        if (credential.providerId.isBlank()) return false
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
            cipher.updateAAD(credential.providerId.toByteArray(Charsets.UTF_8))
            val plaintext = json.encodeToString(credential).toByteArray(Charsets.UTF_8)
            try {
                val payload = cipher.iv + cipher.doFinal(plaintext)
                check(payload.size <= MAX_BYTES)
                writeAtomically(file(credential.providerId), payload)
            } finally {
                plaintext.fill(0)
            }
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun delete(providerId: String): Boolean {
        if (providerId.isBlank()) return false
        return runCatching {
            val file = file(providerId)
            file.delete()
            listOf(file.baseFile, File(file.baseFile.path + ".bak"), File(file.baseFile.path + ".new"))
                .none(File::exists)
        }.getOrDefault(false)
    }

    private fun file(providerId: String): AtomicFile {
        val hash = MessageDigest.getInstance("SHA-256").digest(providerId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(directory, "$hash.bin"))
    }

    private fun writeAtomically(file: AtomicFile, bytes: ByteArray) {
        check(directory.isDirectory || directory.mkdirs())
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
    }

    private fun readBounded(file: AtomicFile, maxBytes: Int): ByteArray = file.openRead().use { input ->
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
        check(create) { "balance credential key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val KEY_ALIAS = "eta_balance_credentials_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val MAX_BYTES = 65_536
    }
}
