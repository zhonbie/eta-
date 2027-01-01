package io.github.mangi.eta.data.repository.backup

import android.content.Context
import androidx.room.withTransaction
import io.github.mangi.eta.data.db.ConversationContextCheckpointEntity
import io.github.mangi.eta.data.db.ConversationEntity
import io.github.mangi.eta.data.db.ConversationMessageEntity
import io.github.mangi.eta.data.db.ConversationStateEntity
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.ProjectEntity
import io.github.mangi.eta.data.db.ProviderEntity
import io.github.mangi.eta.data.db.ProviderModelEntity
import io.github.mangi.eta.data.db.ProviderWithModelsSeed
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.core.safeStackTrace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import java.io.InputStream
import java.io.OutputStream
import io.github.mangi.eta.data.repository.AgentMemoryRepository
import io.github.mangi.eta.data.repository.CharacterMemoryRepository
import io.github.mangi.eta.data.repository.CharacterRepository
import io.github.mangi.eta.data.repository.ProviderCredentialRepository
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.agent.ssh.SshAuthType
import io.github.mangi.eta.agent.ssh.SshConnectionMode
import io.github.mangi.eta.agent.ssh.SshHost
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.ui.screens.ssh.SshConnectionManager

/** Eta 用户数据备份；旧备份没有角色字段时保留设备上的角色库。 */
@Serializable
internal data class EtaBackupDocument(
    val format: String = FORMAT,
    val schemaVersion: Int = SCHEMA_VERSION,
    val exportedAt: Long,
    val providers: List<EtaBackupProvider> = emptyList(),
    val catalogRevision: Int = 0,
    val selectedProviderId: String? = null,
    val selectedModelId: String? = null,
    val conversations: List<ConversationEntity> = emptyList(),
    val messages: List<ConversationMessageEntity> = emptyList(),
    val contextCheckpoints: List<ConversationContextCheckpointEntity> = emptyList(),
    val conversationState: ConversationStateEntity? = null,
    val memoryMd: String = "",
    val roleplay: CharacterBackupData? = null,
    val projects: List<ProjectEntity> = emptyList(),
    /**
     * 远程主机公开元数据（地址/用户名明文，不含任何凭据与已确认指纹）。
     * schema 保持 4：旧版靠 ignoreUnknownKeys 跳过这两个未知字段，
     * 旧备份没有这两个字段时靠默认值读入（主机不合并、选中回本机）。
     */
    val sshHosts: List<EtaBackupSshHost> = emptyList(),
    val selectedSshHostId: String? = null,
) {
    companion object {
        const val FORMAT = "eta-backup"
        // 旧版会把未知原生 Provider 当作 OpenAI-compatible，必须通过备份版本阻止错误恢复。
        const val SCHEMA_VERSION = 4
    }
}

/**
 * 备份里的远程主机：只映射 [SshHost] 的公开字段。
 * 凭据（密码/私钥/口令/证书）与已确认指纹（knownHost*）绝不进备份；
 * 恢复后新主机待补凭据、重新确认指纹。认证/连接方式存枚举名，
 * 未知值读入时回退默认，避免新版备份让旧版整份导入失败。
 */
@Serializable
internal data class EtaBackupSshHost(
    val id: String,
    val name: String = "",
    val host: String = "",
    val port: Int = 22,
    val username: String = "",
    val authType: String = SshAuthType.PASSWORD.name,
    val connectionMode: String = SshConnectionMode.TERMINAL_ONLY.name,
    val startupCommand: String = "",
    val workingDirectory: String = "",
    val compressionEnabled: Boolean = false,
    val autoConnect: Boolean = false,
    val localForwardPort: Int = 0,
    val remoteForwardHost: String = "127.0.0.1",
    val remoteForwardPort: Int = 0,
    val updatedAt: Long = 0L,
) {
    fun toSshHost(): SshHost {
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
            localForwardPort = localForwardPort,
            remoteForwardHost = remoteForwardHost,
            remoteForwardPort = remoteForwardPort,
            // 指纹不随备份恢复，恢复后重新走 TOFU 确认。
            updatedAt = updatedAt,
            hasCredential = parsedAuthType == SshAuthType.NONE,
        )
    }
}

internal fun SshHost.toBackupSshHost(): EtaBackupSshHost = EtaBackupSshHost(
    id = id,
    name = name,
    host = host,
    port = port,
    username = username,
    authType = authType.name,
    connectionMode = connectionMode.name,
    startupCommand = startupCommand,
    workingDirectory = workingDirectory,
    compressionEnabled = compressionEnabled,
    autoConnect = autoConnect,
    localForwardPort = localForwardPort,
    remoteForwardHost = remoteForwardHost,
    remoteForwardPort = remoteForwardPort,
    updatedAt = updatedAt,
)

@Serializable
internal data class EtaBackupProvider(
    val provider: ProviderEntity,
    val models: List<ProviderModelEntity> = emptyList(),
)

internal data class EtaBackupSummary(
    val providerCount: Int,
    val modelCount: Int,
    val conversationCount: Int,
    val messageCount: Int,
    val memoryBytes: Int,
    val characterCount: Int = 0,
    val projectCount: Int = 0,
    val sshHostCount: Int = 0,
)

internal class EtaBackupException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)

internal object EtaBackupRepository {
    private const val EXPORT_PAGE_SIZE = 64

    suspend fun export(context: Context, output: OutputStream): EtaBackupSummary = withContext(Dispatchers.IO) {
        var phase = "prepare_export"
        try {
            val appContext = context.applicationContext
            CharacterRepository.initialize(appContext)
            val database = EtaDatabase.get(appContext)
            val settings = SettingsDataStore.settings()
            val catalogRevision = SettingsDataStore.officialModelCatalogRevision()
            // 远程主机只导出公开元数据；选中主机随备份走，恢复时不自动连接。
            SshConnectionManager.initialize(appContext)
            val sshHosts = SshHostStore(appContext).list().map { it.toBackupSshHost() }
            val selectedSshHostId = SshConnectionManager.selectedHostId.value
                ?.takeIf { id -> sshHosts.any { it.id == id } }
            EtaBackupJsonStreams.export(appContext, output, onPhase = { phase = it }) { writer ->
                database.withTransaction {
                    val dao = database.conversationDao()
                    val providers = database.providerDao().providers().map {
                        EtaBackupProvider(it.provider.withoutOAuthSecrets(), it.models)
                    }
                    val memory = AgentMemoryRepository.snapshot().content
                    val projects = database.projectDao().projects()
                    writer.value("format", String.serializer(), EtaBackupDocument.FORMAT)
                    writer.value("schemaVersion", Int.serializer(), EtaBackupDocument.SCHEMA_VERSION)
                    writer.value("exportedAt", Long.serializer(), System.currentTimeMillis())
                    writer.value("providers", ListSerializer(EtaBackupProvider.serializer()), providers)
                    writer.value("catalogRevision", Int.serializer(), catalogRevision)
                    writer.value("selectedProviderId", String.serializer().nullable, settings.selectedProviderId)
                    writer.value("selectedModelId", String.serializer().nullable, settings.selectedModelId)
                    writer.value("conversationState", ConversationStateEntity.serializer().nullable, dao.state())
                    writer.value("memoryMd", String.serializer(), memory)
                    writer.value("projects", ListSerializer(ProjectEntity.serializer()), projects)
                    writer.value("sshHosts", ListSerializer(EtaBackupSshHost.serializer()), sshHosts)
                    writer.value("selectedSshHostId", String.serializer().nullable, selectedSshHostId)
                    val boundAvatars = linkedMapOf<String, String?>()
                    var conversationCount = 0
                    var messageCount = 0
                    phase = "export_conversations"
                    writer.beginArray(EtaBackupJsonStreams.CONVERSATIONS)
                    exportRows({ dao.conversationEntityRowsPage(EXPORT_PAGE_SIZE, it) }) { raw ->
                        val row = dao.restoreConversation(raw)
                        writer.record(ConversationEntity.serializer(), row)
                        CharacterBackupTransfer.avatarReference(row)?.let { (id, avatar) ->
                            if (id !in boundAvatars) boundAvatars[id] = avatar
                        }
                        conversationCount++
                    }
                    writer.endArray()
                    phase = "export_messages"
                    writer.beginArray(EtaBackupJsonStreams.MESSAGES)
                    exportRows({ dao.allMessageRowsPage(EXPORT_PAGE_SIZE, it) }) { raw ->
                        writer.record(ConversationMessageEntity.serializer(), dao.restoreMessage(raw))
                        messageCount++
                    }
                    writer.endArray()
                    phase = "export_checkpoints"
                    writer.beginArray(EtaBackupJsonStreams.CHECKPOINTS)
                    exportRows({ dao.contextCheckpointRowsPage(EXPORT_PAGE_SIZE, it) }) { raw ->
                        writer.record(ConversationContextCheckpointEntity.serializer(), dao.restoreCheckpoint(raw))
                    }
                    writer.endArray()
                    phase = "export_roleplay"
                    val roleplay = CharacterBackupTransfer.snapshot(appContext, boundAvatars)
                    writer.value("roleplay", CharacterBackupData.serializer().nullable, roleplay)
                    EtaBackupSummary(providers.size, providers.sumOf { it.models.size }, conversationCount,
                        messageCount, memory.toByteArray(Charsets.UTF_8).size, roleplay.characters.size, projects.size,
                        sshHosts.size)
                }
            }
        } catch (failure: Throwable) {
            logFailure("export", phase, failure)
            throw failure
        }
    }

    suspend fun import(
        context: Context,
        input: InputStream,
        onCommitted: () -> Unit = {},
        forgetCredentials: (String) -> Unit = ProviderCredentialRepository::forget,
    ): EtaBackupSummary = withContext(Dispatchers.IO) {
        var phase = "stage_import"
        try {
            val appContext = context.applicationContext
            EtaBackupJsonStreams.stage(appContext, input) { phase = it }.use { staged ->
                phase = "validate_import"
                val summary = EtaBackupValidation.validate(staged)
                val document = staged.header
                val database = EtaDatabase.get(appContext)
                val previousMemory = AgentMemoryRepository.snapshot().content
                val previousRoleMemories = document.roleplay?.assets.orEmpty().associate {
                    it.characterId to CharacterMemoryRepository.snapshot(appContext, it.characterId).content
                }
                phase = "restore_assets"
                val avatarPaths = document.roleplay?.let { CharacterBackupTransfer.restoreAssets(appContext, it) }.orEmpty()
                val cancellation = currentCoroutineContext()
                val oauthProviders = document.providers.map { it.provider }
                    .filter { ProviderAuthModes.isOAuth(it.authMode) }
                val credentialIds = document.providers.mapTo(linkedSetOf()) { it.provider.id }
                // 显式检查原任务取消，使 Room 提交到凭据清理之间不留下被取消打断的空隙。
                withContext(NonCancellable) {
                    // 远程主机合并导入（非替换）：在替换对话数据前完成，合并失败则整份
                    // 导入中止、本机数据未动；合并本身是增量的，重复导入幂等。
                    phase = "restore_ssh_hosts"
                    val sshStore = SshHostStore(appContext)
                    val validHostIds: Set<String> = if (document.sshHosts.isNotEmpty()) {
                        val result = sshStore.importHostMetadata(
                            document.sshHosts.map { it.toSshHost() },
                        )
                        SshConnectionManager.initialize(appContext)
                        SshConnectionManager.notifyHostsChanged()
                        result.hostIds
                    } else {
                        // 旧备份没有主机字段：本机主机原样保留，对话归属按本机清单归一化；
                        // 清单读不出时归属一律回本机，不阻断其余数据导入。
                        runCatching { sshStore.list().mapTo(mutableSetOf()) { it.id } }
                            .getOrDefault(emptySet())
                    }
                    var memoryWriteStarted = false
                    try {
                        database.withTransaction {
                            cancellation.ensureActive()
                            phase = "restore_providers"
                            credentialIds += database.providerDao().providers().map { it.provider.id }
                            database.providerDao().replaceAll(document.providers.map {
                                ProviderWithModelsSeed(it.provider.awaitingCredentialCleanup(), it.models)
                            })
                            val dao = database.conversationDao()
                            val projectDao = database.projectDao()
                            phase = "clear_conversations"
                            dao.deleteMessages()
                            dao.deleteContextCheckpoints()
                            dao.deleteConversations()
                            dao.deleteState()
                            projectDao.deleteAll()
                            if (document.projects.isNotEmpty()) {
                                phase = "restore_projects"
                                projectDao.insertAll(document.projects)
                            }
                            val validProjectIds = document.projects.mapTo(mutableSetOf()) { it.id }
                            phase = "restore_conversations"
                            staged.conversations { row ->
                                cancellation.ensureActive()
                                // 项目/主机归属悬空（备份里有、本机恢复后没有）一律归一化为
                                // 独立对话/本机对话，不留指向不存在对象的 id。
                                var normalized = row
                                if (normalized.projectId != null &&
                                    normalized.projectId !in validProjectIds
                                ) {
                                    normalized = normalized.copy(projectId = null)
                                }
                                if (normalized.hostId != null &&
                                    normalized.hostId !in validHostIds
                                ) {
                                    normalized = normalized.copy(hostId = null)
                                }
                                dao.insertConversations(listOf(CharacterBackupTransfer.remapConversation(normalized, avatarPaths)))
                            }
                            phase = "restore_messages"
                            staged.messages {
                                cancellation.ensureActive()
                                dao.insertMessages(listOf(it))
                            }
                            phase = "restore_checkpoints"
                            staged.checkpoints {
                                cancellation.ensureActive()
                                dao.insertContextCheckpoints(listOf(it))
                            }
                            document.conversationState?.let { dao.insertState(it) }
                            phase = "fast_forward_mind_watermarks"
                            database.mindDao().fastForwardRestoredConversations(System.currentTimeMillis())
                            phase = "restore_roleplay"
                            document.roleplay?.let { roleplay ->
                                database.characterDao().replaceAll(
                                    roleplay.characters.map { it.copy(avatarPath = avatarPaths[it.id]) }, roleplay.persona,
                                )
                            }
                            phase = "restore_memory"
                            cancellation.ensureActive()
                            memoryWriteStarted = true
                            AgentMemoryRepository.replaceAll(document.memoryMd)
                            document.roleplay?.let { CharacterBackupTransfer.restoreMemories(appContext, it) }
                            cancellation.ensureActive()
                        }
                    } catch (failure: Throwable) {
                        if (memoryWriteStarted) {
                            try { AgentMemoryRepository.replaceAll(previousMemory) } catch (restoreFailure: Throwable) {
                                failure.addSuppressed(restoreFailure)
                            }
                            previousRoleMemories.forEach { (id, content) ->
                                try { CharacterMemoryRepository.replaceAll(appContext, id, content) } catch (restoreFailure: Throwable) {
                                    failure.addSuppressed(restoreFailure)
                                }
                            }
                        }
                        CharacterBackupTransfer.discardAssets(avatarPaths, failure)
                        throw failure
                    }
                    onCommitted()
                    try {
                        phase = "clear_provider_credentials"
                        credentialIds.forEach(forgetCredentials)
                        phase = "activate_provider_connections"
                        database.withTransaction {
                            oauthProviders.forEach { provider ->
                                check(database.providerDao().activateRestoredOAuthProvider(
                                    provider.id, provider.authMode, provider.isEnabled,
                                ) == 1)
                            }
                        }
                    } catch (failure: Exception) {
                        throw IllegalStateException(
                            AppStrings.get(
                                R.string.backup_err_import_oauth_cleanup_incomplete,
                                "数据已导入，但订阅登录清理未完成。订阅连接保持停用，请重新选择登录方式并登录。",
                            ),
                            failure,
                        )
                    }
                    try {
                        phase = "restore_ssh_host_selection"
                        SshConnectionManager.initialize(appContext)
                        SshConnectionManager.notifyHostsChanged()
                        val selectedHostId = document.selectedSshHostId
                        if (selectedHostId != null && selectedHostId in validHostIds) {
                            // 只恢复选中，不自动连接：恢复的主机可能待补凭据/待确认指纹。
                            SshConnectionManager.selectHost(selectedHostId, connect = false)
                        } else {
                            SshConnectionManager.selectLocal()
                        }
                    } catch (failure: Exception) {
                        throw IllegalStateException(
                            AppStrings.get(
                                R.string.backup_err_import_ssh_selection_incomplete,
                                "数据已导入，但远程主机选中状态未恢复，请在远程主机页重新选择。",
                            ),
                            failure,
                        )
                    }
                    try {
                        phase = "restore_settings"
                        SettingsDataStore.setSelection(document.selectedProviderId, document.selectedModelId)
                        SettingsDataStore.setOfficialModelCatalogRevision(document.catalogRevision)
                        ProviderRepository.ensureBuiltInsMerged()
                        ProviderRepository.repairSelection()
                    } catch (failure: Exception) {
                        throw IllegalStateException(
                            AppStrings.get(
                                R.string.backup_err_import_default_model_incomplete,
                                "数据已导入，但默认模型设置未完全恢复，请重新选择服务商和模型。",
                            ),
                            failure,
                        )
                    }
                }
                summary
            }
        } catch (failure: Throwable) {
            logFailure("import", phase, failure)
            throw failure
        }
    }

    suspend fun inspect(context: Context, input: InputStream): EtaBackupSummary = withContext(Dispatchers.IO) {
        EtaBackupJsonStreams.stage(context.applicationContext, input).use { EtaBackupValidation.validate(it) }
    }

    private suspend fun <T> exportRows(load: suspend (Int) -> List<T>, write: suspend (T) -> Unit) {
        var offset = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = load(offset)
            for (row in page) {
                currentCoroutineContext().ensureActive()
                write(row)
            }
            if (page.size < EXPORT_PAGE_SIZE) return
            offset += page.size
        }
    }

    private fun ProviderEntity.withoutOAuthSecrets(): ProviderEntity =
        if (authMode == ProviderAuthModes.API_KEY) this else copy(apiKey = "")

    private fun ProviderEntity.awaitingCredentialCleanup(): ProviderEntity =
        if (ProviderAuthModes.isOAuth(authMode)) {
            // 即使提交后进程中断，导入的相同 ID 也不能接上设备中尚未清除的旧授权。
            copy(authMode = ProviderAuthModes.API_KEY, apiKey = "", isEnabled = false)
        } else withoutOAuthSecrets()

    private fun logFailure(operation: String, phase: String, failure: Throwable) {
        if (failure is CancellationException) return
        AndroidAgentLogger.error("Agent backup failed: operation=$operation phase=$phase " +
            "type=${failure.safeLogType()}\n${failure.safeStackTrace()}")
    }
}
