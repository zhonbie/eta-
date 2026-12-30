package io.github.mangi.eta.agent.connector

import android.content.Context
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.repository.BalanceCredential
import io.github.mangi.eta.data.repository.BalanceCredentialStore

/**
 * GitHub 连接器的启用状态与 Token 存储。
 *
 * - 启用状态走 [Prefs] 本地 Agent 开关（默认关），与指挥官/教学模式等开关同一套持久化，
 *   并 reconcile 到 RemotePreferences，让 Hook 进程组装请求时也能看到。
 * - Token 复用余额凭据的加密存储 [BalanceCredentialStore]：Android Keystore 中的
 *   AES-256-GCM 密钥加密，密文落在 noBackupFilesDir，providerId 作 AAD 绑定。
 *   Token 只在内存与加密文件中存在，绝不写入日志、代码或提交记录；
 *   [BalanceCredential.account] 复用为测试连接成功后缓存的 GitHub 登录名（非敏感）。
 */
internal object GitHubConnectorStore {

    /** 与任何模型供应商 id 不冲突的固定凭据槽位名。 */
    private const val CREDENTIAL_ID = "eta_connector_github_v1"
    private const val API_BASE_URL = "https://api.github.com"

    fun isEnabled(): Boolean = Prefs.isEnabled(Prefs.Keys.AGENT_GITHUB_CONNECTOR_ENABLED)

    fun setEnabled(enabled: Boolean): Boolean {
        val committed = Prefs.setLocalAgentEnabled(
            Prefs.Keys.AGENT_GITHUB_CONNECTOR_ENABLED,
            enabled,
        )
        if (committed) {
            runCatching { Prefs.reconcileAgentPreferences(EtaApp.serviceInstance) }
        }
        return committed
    }

    /** 已保存的 Token；未保存或解密失败返回空串。调用方不得记录该值。 */
    fun readToken(context: Context): String =
        BalanceCredentialStore(context.applicationContext).read(CREDENTIAL_ID)?.secret.orEmpty()

    fun hasToken(context: Context): Boolean = readToken(context).isNotBlank()

    /** 测试连接成功后缓存的登录名；未测试过返回空串。 */
    fun savedLogin(context: Context): String =
        BalanceCredentialStore(context.applicationContext).read(CREDENTIAL_ID)?.account.orEmpty()

    /**
     * 保存 Token。[login] 为空时保留此前缓存的登录名（仅保存、未测试的场景）。
     * 返回 false 表示加密存储不可用，UI 必须明确提示，不得假装成功。
     */
    fun saveToken(context: Context, token: String, login: String = ""): Boolean {
        val trimmed = token.trim()
        if (trimmed.isBlank()) return false
        val store = BalanceCredentialStore(context.applicationContext)
        val account = login.trim().ifBlank { store.read(CREDENTIAL_ID)?.account.orEmpty() }
        return store.write(
            BalanceCredential(
                providerId = CREDENTIAL_ID,
                baseUrl = API_BASE_URL,
                account = account,
                secret = trimmed,
            ),
        )
    }

    fun clearToken(context: Context): Boolean =
        BalanceCredentialStore(context.applicationContext).delete(CREDENTIAL_ID)
}
