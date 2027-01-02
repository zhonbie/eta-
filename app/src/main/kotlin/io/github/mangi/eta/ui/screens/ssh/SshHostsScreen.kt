package io.github.mangi.eta.ui.screens.ssh

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.ssh.SshAuthType
import io.github.mangi.eta.agent.ssh.SshConnectError
import io.github.mangi.eta.agent.ssh.SshConnectionMode
import io.github.mangi.eta.agent.ssh.SshCredential
import io.github.mangi.eta.agent.ssh.SshHost
import io.github.mangi.eta.agent.ssh.SshHostInputError
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.agent.ssh.SshLatency
import io.github.mangi.eta.agent.ssh.SshTestedFingerprint
import io.github.mangi.eta.agent.ssh.formatSshLatency
import io.github.mangi.eta.agent.ssh.parseSshTargetInput
import io.github.mangi.eta.agent.ssh.sshHostTargetEquals
import io.github.mangi.eta.agent.ssh.validateSshHostInput
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SwitchPreference

/**
 * 远程主机页：正在使用卡片（切回本机/延迟/托管状态/隧道地址）、SSH 主机列表
 * （真实连接状态、文件/命令/转发入口）、添加/编辑主机大卡片（基本信息、
 * 登录方式四段、连接方式三段、启动命令、工作目录、自动连接/压缩、指纹卡、
 * 测试连接+保存）、连接设置（连接上次主机、精简历史）、更多（导出主机清单）。
 * 密码/私钥/证书只进本机 Keystore 加密存储；编辑时凭据留空表示保留，不回显。
 */
@Composable
internal fun SshHostsScreen(
    onBack: () -> Unit,
    onOpenTerminal: (String) -> Unit,
    onOpenHive: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenDevices: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { SshHostStore(context) }
    var hosts by remember { mutableStateOf(loadHosts(store)) }
    var loadFailed by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deletingId by remember { mutableStateOf<String?>(null) }
    var panelHost by remember { mutableStateOf<SshHost?>(null) }
    var panelKind by remember { mutableStateOf("") }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedHostIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { SshConnectionManager.initialize(context) }
    val selectedHostId by SshConnectionManager.selectedHostId.collectAsState()
    val connectionStates by SshConnectionManager.states.collectAsState()
    val hostsVersion by SshConnectionManager.hostsVersion.collectAsState()
    val autoConnectLast by SshConnectionManager.autoConnectLast.collectAsState()
    val compactHistory = LocalAppearanceSettings.current.compactHistoryEnabled

    fun refresh() {
        runCatching { store.list() }
            .onSuccess {
                hosts = it
                loadFailed = false
            }
            .onFailure { loadFailed = true }
    }

    LaunchedEffect(hostsVersion) {
        if (hostsVersion > 0) refresh()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            // 只导出公开元数据：名称/目标/认证与连接方式，绝不含密码、私钥、证书。
            val text = buildString {
                append("[\n")
                hosts.forEachIndexed { index, host ->
                    append("  {\"name\": \"").append(host.name.replace("\"", "'"))
                        .append("\", \"target\": \"").append(host.target)
                        .append("\", \"auth\": \"").append(host.authType.name)
                        .append("\", \"mode\": \"").append(host.connectionMode.name)
                        .append("\"}")
                    if (index < hosts.lastIndex) append(",")
                    append("\n")
                }
                append("]\n")
            }
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(text.toByteArray(Charsets.UTF_8))
                } != null
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    context.getString(
                        if (ok) R.string.ssh_export_done else R.string.ssh_store_failed,
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val currentHost = hosts.firstOrNull { it.id == selectedHostId }

    ScaffoldPage(title = stringResource(R.string.ssh_hosts_title), onBack = onBack) {
        item(key = "ssh_current_title") {
            SmallTitle(stringResource(R.string.ssh_current_host_title))
        }
        item(key = "ssh_current") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (currentHost == null) {
                    BasicComponent(
                        title = stringResource(R.string.ssh_current_local),
                        summary = stringResource(R.string.ssh_current_local_summary),
                    )
                } else {
                    val state = connectionStates[currentHost.id]
                        ?: SshHostConnectionState()
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        BasicComponent(
                            title = currentHost.name,
                            summary = sshStatusText(state) + " · SSH " + currentHost.target +
                                (if (currentHost.credentialPending) {
                                    " · " + stringResource(R.string.ssh_pending_credential)
                                } else {
                                    ""
                                }) +
                                (state.latencyMs?.let {
                                    " · " + stringResource(R.string.ssh_latency_label) + " ${it}ms"
                                } ?: ""),
                            onClick = { onOpenTerminal(currentHost.id) },
                        )
                        state.managedStatus?.let { managed ->
                            Text(
                                text = if (managed.startsWith("codex:")) {
                                    io.github.mangi.eta.agent.ssh.sshCodexStatusLabel(managed)
                                } else {
                                    stringResource(R.string.ssh_managed_status, managed)
                                },
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                            )
                        }
                        state.forwardAddress?.let { address ->
                            Text(
                                text = stringResource(R.string.ssh_forward_active, address),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            BasicComponent(
                                title = stringResource(R.string.ssh_open_terminal),
                                onClick = { onOpenTerminal(currentHost.id) },
                                modifier = Modifier.weight(1f),
                            )
                            if (state.status == SshConnectionStatus.CONNECTED ||
                                state.status == SshConnectionStatus.CONNECTING
                            ) {
                                BasicComponent(
                                    title = stringResource(R.string.ssh_disconnect),
                                    onClick = {
                                        SshConnectionManager.disconnect(currentHost.id)
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                BasicComponent(
                                    title = stringResource(R.string.ssh_connect),
                                    onClick = {
                                        SshConnectionManager.ensureConnected(currentHost.id)
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            BasicComponent(
                                title = stringResource(R.string.ssh_switch_to_local),
                                onClick = { SshConnectionManager.selectLocal() },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (currentHost.connectionMode == SshConnectionMode.STARTUP_COMMAND &&
                            state.status == SshConnectionStatus.CONNECTED
                        ) {
                            BasicComponent(
                                title = stringResource(R.string.ssh_managed_stop),
                                onClick = {
                                    SshConnectionManager.controllerFor(context, currentHost.id)
                                        .stopManagedInstance { }
                                },
                            )
                        }
                    }
                }
            }
        }
        item(key = "ssh_hint") {
            Text(
                text = stringResource(R.string.ssh_hosts_hint),
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (loadFailed) {
            item(key = "ssh_load_failed") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ssh_store_failed),
                        fontSize = 14.sp,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
        item(key = "ssh_list_title") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(end = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SmallTitle(stringResource(R.string.ssh_cloud_hosts))
                if (hosts.isNotEmpty()) {
                    ChoiceChip("多选", selectionMode, {
                        selectionMode = !selectionMode
                        selectedHostIds = emptySet()
                        confirmBatchDelete = false
                    })
                }
            }
        }
        if (selectionMode && hosts.isNotEmpty()) {
            item(key = "ssh_selection_bar") {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(
                        text = if (selectedHostIds.size == hosts.size) "取消全选" else "全选",
                        onClick = {
                            selectedHostIds = if (selectedHostIds.size == hosts.size) {
                                emptySet()
                            } else {
                                hosts.map { it.id }.toSet()
                            }
                            confirmBatchDelete = false
                        },
                    )
                    TextButton(
                        text = if (confirmBatchDelete) {
                            "确认删除（${selectedHostIds.size}）"
                        } else {
                            "删除（${selectedHostIds.size}）"
                        },
                        enabled = selectedHostIds.isNotEmpty(),
                        onClick = {
                            if (!confirmBatchDelete) {
                                confirmBatchDelete = true
                            } else {
                                val targets = selectedHostIds
                                var failed = false
                                targets.forEach { hostId ->
                                    runCatching { store.delete(hostId) }
                                        .onFailure { failed = true }
                                        .onSuccess { SshConnectionManager.onHostDeleted(hostId) }
                                }
                                loadFailed = failed
                                selectedHostIds = emptySet()
                                selectionMode = false
                                confirmBatchDelete = false
                                refresh()
                            }
                        },
                    )
                    TextButton(text = "退出", onClick = {
                        selectionMode = false
                        selectedHostIds = emptySet()
                        confirmBatchDelete = false
                    })
                }
            }
        }
        if (hosts.isEmpty() && !adding) {
            item(key = "ssh_empty") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ssh_hosts_empty),
                        fontSize = 14.sp,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
        hosts.forEach { host ->
            item(key = host.id) {
                val state = connectionStates[host.id] ?: SshHostConnectionState()
                val isCurrent = host.id == selectedHostId
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                      Row(modifier = Modifier.fillMaxWidth()) {
                        if (selectionMode) {
                            Checkbox(
                                checked = host.id in selectedHostIds,
                                onCheckedChange = null,
                                modifier = Modifier.padding(start = 12.dp, top = 12.dp),
                            )
                        }
                        BasicComponent(
                            modifier = Modifier.weight(1f),
                            title = host.name + if (isCurrent) {
                                " · " + stringResource(R.string.ssh_selected_current)
                            } else {
                                ""
                            },
                            summary = sshStatusText(state) + " · " + host.target + " · " +
                                stringResource(host.authType.labelRes()) + " · " +
                                stringResource(host.connectionMode.labelRes()) +
                                (if (host.credentialPending) {
                                    " · " + stringResource(R.string.ssh_pending_credential)
                                } else {
                                    ""
                                }),
                            onClick = {
                                if (selectionMode) {
                                    selectedHostIds = if (host.id in selectedHostIds) {
                                        selectedHostIds - host.id
                                    } else {
                                        selectedHostIds + host.id
                                    }
                                    confirmBatchDelete = false
                                } else {
                                    SshConnectionManager.selectHost(host.id, connect = false)
                                    onOpenTerminal(host.id)
                                }
                            },
                        )
                      }
                        if (!host.knownHostFingerprint.isNullOrBlank()) {
                            Text(
                                text = stringResource(
                                    R.string.ssh_known_fingerprint,
                                    host.knownHostKeyType.orEmpty(),
                                    host.knownHostFingerprint,
                                ),
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            BasicComponent(
                                title = stringResource(
                                    if (state.status == SshConnectionStatus.CONNECTED) {
                                        R.string.ssh_open_terminal
                                    } else {
                                        R.string.ssh_connect
                                    },
                                ),
                                onClick = {
                                    SshConnectionManager.selectHost(host.id, connect = false)
                                    onOpenTerminal(host.id)
                                },
                                modifier = Modifier.weight(1f),
                            )
                            BasicComponent(
                                title = stringResource(R.string.ssh_edit),
                                onClick = {
                                    editingId = if (editingId == host.id) null else host.id
                                    adding = false
                                    deletingId = null
                                },
                                modifier = Modifier.weight(1f),
                            )
                            BasicComponent(
                                title = stringResource(R.string.ssh_delete),
                                onClick = {
                                    deletingId = if (deletingId == host.id) null else host.id
                                    editingId = null
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            BasicComponent(
                                title = stringResource(R.string.ssh_sftp_title),
                                onClick = {
                                    panelHost = host
                                    panelKind = "sftp"
                                },
                                modifier = Modifier.weight(1f),
                            )
                            BasicComponent(
                                title = stringResource(R.string.ssh_exec_title),
                                onClick = {
                                    panelHost = host
                                    panelKind = "exec"
                                },
                                modifier = Modifier.weight(1f),
                            )
                            BasicComponent(
                                title = stringResource(R.string.ssh_forward_title),
                                onClick = {
                                    panelHost = host
                                    panelKind = "forward"
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (deletingId == host.id) {
                            BasicComponent(
                                title = stringResource(R.string.ssh_delete_confirm, host.name),
                                summary = stringResource(R.string.ssh_delete_confirm_summary),
                                onClick = {
                                    runCatching { store.delete(host.id) }
                                        .onFailure { loadFailed = true }
                                        .onSuccess { SshConnectionManager.onHostDeleted(host.id) }
                                    deletingId = null
                                    refresh()
                                },
                            )
                        }
                        if (editingId == host.id) {
                            key(host.id, "edit") {
                                SshHostForm(
                                    initial = host,
                                    store = store,
                                    onCancel = { editingId = null },
                                    onSave = { draft ->
                                        saveHost(store, host.id, draft)
                                            .onSuccess {
                                                editingId = null
                                                SshConnectionManager.notifyHostsChanged()
                                                refresh()
                                            }
                                            .onFailure { loadFailed = true }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        item(key = "ssh_add_title") {
            SmallTitle(stringResource(R.string.ssh_add_host))
        }
        item(key = "ssh_add") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (adding) {
                    key("new-host") {
                        SshHostForm(
                            initial = null,
                            store = store,
                            onCancel = { adding = false },
                            onSave = { draft ->
                                saveHost(store, null, draft)
                                    .onSuccess {
                                        adding = false
                                        SshConnectionManager.notifyHostsChanged()
                                        refresh()
                                    }
                                    .onFailure { loadFailed = true }
                            },
                        )
                    }
                } else {
                    BasicComponent(
                        title = stringResource(R.string.ssh_add_host),
                        summary = stringResource(R.string.ssh_add_host_summary),
                        onClick = {
                            adding = true
                            editingId = null
                            deletingId = null
                        },
                    )
                }
            }
        }
        item(key = "ssh_settings_title") {
            SmallTitle(stringResource(R.string.ssh_connection_settings))
        }
        item(key = "ssh_options") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column {
                    SwitchPreference(
                        title = stringResource(R.string.ssh_auto_connect_last),
                        summary = stringResource(R.string.ssh_auto_connect_last_summary),
                        checked = autoConnectLast,
                        onCheckedChange = { enabled ->
                            SshConnectionManager.setAutoConnectLast(enabled)
                        },
                    )
                    SwitchPreference(
                        title = stringResource(R.string.ssh_compact_history),
                        summary = stringResource(R.string.ssh_compact_history_summary),
                        checked = compactHistory,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                AppearanceSettingsRepository.update { current ->
                                    current.copy(compactHistoryEnabled = enabled)
                                }
                            }
                        },
                    )
                }
            }
        }
        item(key = "ssh_more_title") {
            SmallTitle(stringResource(R.string.ssh_more))
        }
        item(key = "ssh_more") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column {
                    BasicComponent(
                        title = stringResource(R.string.hive_entry),
                        summary = stringResource(R.string.hive_entry_summary),
                        onClick = onOpenHive,
                    )
                    BasicComponent(
                        title = stringResource(R.string.ssh_more_backup),
                        summary = stringResource(R.string.ssh_more_backup_summary),
                        onClick = onOpenBackup,
                    )
                    BasicComponent(
                        title = stringResource(R.string.ssh_more_devices),
                        summary = stringResource(R.string.ssh_more_devices_summary),
                        onClick = { onOpenDevices("devices") },
                    )
                    BasicComponent(
                        title = stringResource(R.string.ssh_more_web_console),
                        summary = stringResource(R.string.ssh_more_web_console_summary),
                        onClick = { onOpenDevices("web") },
                    )
                    BasicComponent(
                        title = stringResource(R.string.ssh_export_hosts),
                        summary = stringResource(R.string.ssh_export_hosts_summary),
                        onClick = { exportLauncher.launch("ssh-hosts.json") },
                    )
                    BasicComponent(
                        title = stringResource(R.string.ssh_remote_tools),
                        summary = "ssh_exec / ssh_hosts / ssh_codex",
                    )
                }
            }
        }
    }

    val panel = panelHost
    if (panel != null) {
        when (panelKind) {
            "sftp" -> SshSftpPanel(panel) { panelHost = null }
            "exec" -> SshExecPanel(panel) { panelHost = null }
            "forward" -> SshForwardPanel(panel) { panelHost = null }
        }
    }
}

/** 连接状态的本地化短文案（真实状态，失败时带分类原因）。 */
@Composable
internal fun sshStatusText(state: SshHostConnectionState): String = when (state.status) {
    SshConnectionStatus.DISCONNECTED -> stringResource(R.string.ssh_status_not_connected)
    SshConnectionStatus.CONNECTING -> stringResource(R.string.ssh_status_connecting)
    SshConnectionStatus.CONNECTED -> stringResource(R.string.ssh_status_connected_plain)
    SshConnectionStatus.FAILED -> stringResource(R.string.ssh_status_failed) +
        (state.error?.let { "：" + stringResource(it.messageRes()) } ?: "")
}

internal fun SshAuthType.labelRes(): Int = when (this) {
    SshAuthType.PASSWORD -> R.string.ssh_auth_password
    SshAuthType.PRIVATE_KEY -> R.string.ssh_auth_private_key
    SshAuthType.NONE -> R.string.ssh_auth_none
    SshAuthType.CERTIFICATE -> R.string.ssh_auth_certificate
}

internal fun SshConnectionMode.labelRes(): Int = when (this) {
    SshConnectionMode.TERMINAL_ONLY -> R.string.ssh_mode_terminal_only
    SshConnectionMode.STARTUP_COMMAND -> R.string.ssh_mode_startup_command
    SshConnectionMode.EXISTING_SESSION -> R.string.ssh_mode_existing_session
    SshConnectionMode.CODEX_AGENT -> R.string.ssh_mode_codex_agent
}

private fun loadHosts(store: SshHostStore): List<SshHost> =
    runCatching { store.list() }.getOrDefault(emptyList())

private data class SshHostDraft(
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val authType: SshAuthType,
    val credential: SshCredential?,
    val connectionMode: SshConnectionMode,
    val startupCommand: String,
    val workingDirectory: String,
    val compressionEnabled: Boolean,
    val autoConnect: Boolean,
    val autoJoinHive: Boolean,
    val localForwardPort: Int,
    val remoteForwardHost: String,
    val remoteForwardPort: Int,
    val clearFingerprint: Boolean,
    /** 测试连接时用户已确认的指纹（绑定测试目标），保存后一并落盘，避免再确认一次。 */
    val testedFingerprint: SshTestedFingerprint?,
)

private fun saveHost(store: SshHostStore, id: String?, draft: SshHostDraft): Result<String> =
    runCatching {
        // 编辑时只改了私钥或证书其中一项：与已存凭据合并，另一项保留；
        // 免凭据由存储层清掉旧秘密，密码认证只认新密码。
        val credential = if (id != null && draft.credential != null &&
            (draft.authType == SshAuthType.PRIVATE_KEY ||
                draft.authType == SshAuthType.CERTIFICATE)
        ) {
            val stored = runCatching { store.get(id)?.second }.getOrNull()
            if (stored == null) {
                draft.credential
            } else {
                SshCredential(
                    privateKey = draft.credential.privateKey ?: stored.privateKey,
                    passphrase = draft.credential.passphrase ?: stored.passphrase,
                    certificate = draft.credential.certificate ?: stored.certificate,
                )
            }
        } else {
            draft.credential
        }
        val savedId = store.upsert(
            id = id,
            name = draft.name,
            host = draft.host,
            port = draft.port,
            username = draft.username,
            authType = draft.authType,
            credential = credential,
            connectionMode = draft.connectionMode,
            startupCommand = draft.startupCommand,
            workingDirectory = draft.workingDirectory,
            compressionEnabled = draft.compressionEnabled,
            autoConnect = draft.autoConnect,
            autoJoinHive = draft.autoJoinHive,
            localForwardPort = draft.localForwardPort,
            remoteForwardHost = draft.remoteForwardHost,
            remoteForwardPort = draft.remoteForwardPort,
        )
        if (draft.clearFingerprint) {
            store.clearKnownHostKey(savedId)
        } else {
            draft.testedFingerprint
                ?.takeIf { it.matches(draft.host, draft.port) }
                ?.let { tested ->
                    store.updateKnownHostKey(
                        savedId, tested.keyType, tested.fingerprint,
                        tested.host, tested.port,
                    )
                }
        }
        savedId
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SshHostForm(
    initial: SshHost?,
    store: SshHostStore,
    onCancel: () -> Unit,
    onSave: (SshHostDraft) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var host by remember { mutableStateOf(initial?.host.orEmpty()) }
    var portText by remember { mutableStateOf((initial?.port ?: 22).toString()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var authType by remember { mutableStateOf(initial?.authType ?: SshAuthType.PASSWORD) }
    var connectionMode by remember {
        mutableStateOf(initial?.connectionMode ?: SshConnectionMode.TERMINAL_ONLY)
    }
    var startupCommand by remember { mutableStateOf(initial?.startupCommand.orEmpty()) }
    var workingDirectory by remember { mutableStateOf(initial?.workingDirectory.orEmpty()) }
    var compressionEnabled by remember { mutableStateOf(initial?.compressionEnabled ?: false) }
    var autoConnect by remember { mutableStateOf(initial?.autoConnect ?: false) }
    var autoJoinHive by remember { mutableStateOf(initial?.autoJoinHive ?: false) }
    var localForwardPortText by remember {
        mutableStateOf((initial?.localForwardPort?.takeIf { it > 0 } ?: 18080).toString())
    }
    var remoteForwardHost by remember {
        mutableStateOf(initial?.remoteForwardHost?.ifBlank { "127.0.0.1" } ?: "127.0.0.1")
    }
    var remoteForwardPortText by remember {
        mutableStateOf((initial?.remoteForwardPort?.takeIf { it > 0 } ?: 8080).toString())
    }
    // 凭据字段永远从空开始：已存凭据不回显，留空保存即保留。
    var password by remember { mutableStateOf("") }
    var privateKey by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var certificate by remember { mutableStateOf("") }
    var clearFingerprint by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<SshHostInputError?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testSucceeded by remember { mutableStateOf(false) }
    var testError by remember { mutableStateOf<SshConnectError?>(null) }
    var testLatency by remember { mutableStateOf<SshLatency?>(null) }
    var testedFingerprint by remember { mutableStateOf<SshTestedFingerprint?>(null) }
    // 待补凭据主机（备份恢复）没有已存凭据：编辑时必须补填，不能留空保存蒙混。
    val hasStoredCredential = initial?.hasCredential == true

    fun applyPastedTarget(raw: String): Boolean {
        val parsed = parseSshTargetInput(raw) ?: return false
        if (parsed.username == null && parsed.port == null &&
            parsed.host == raw.trim()
        ) {
            return false
        }
        host = parsed.host
        parsed.username?.let { username = it }
        parsed.port?.let { portText = it.toString() }
        if (name.isBlank()) name = parsed.suggestedName
        testedFingerprint = null
        testSucceeded = false
        testError = null
        testLatency = null
        return true
    }

    fun invalidateTestResult() {
        testedFingerprint = null
        testSucceeded = false
        testError = null
        testLatency = null
    }

    fun buildCredential(): SshCredential? = when (authType) {
        SshAuthType.PASSWORD ->
            password.takeIf { it.isNotEmpty() }?.let { SshCredential(password = it) }
        SshAuthType.PRIVATE_KEY ->
            privateKey.trim().takeIf { it.isNotEmpty() }?.let {
                SshCredential(
                    privateKey = it,
                    passphrase = passphrase.takeIf { value -> value.isNotEmpty() },
                )
            }
        SshAuthType.NONE -> SshCredential()
        SshAuthType.CERTIFICATE -> {
            val key = privateKey.trim().takeIf { it.isNotEmpty() }
            val cert = certificate.trim().takeIf { it.isNotEmpty() }
            if (key == null && cert == null && passphrase.isEmpty()) {
                null
            } else {
                SshCredential(
                    privateKey = key,
                    passphrase = passphrase.takeIf { it.isNotEmpty() },
                    certificate = cert,
                )
            }
        }
    }

    fun validate(): Boolean {
        applyPastedTarget(host)
        val validation = validateSshHostInput(
            name = name,
            host = host,
            portText = portText,
            username = username,
            authType = authType,
            password = password,
            privateKey = privateKey,
            hasStoredCredential = hasStoredCredential,
            certificate = certificate,
            connectionMode = connectionMode,
            localForwardPort = localForwardPortText.toIntOrNull() ?: 0,
            remoteForwardHost = remoteForwardHost,
            remoteForwardPort = remoteForwardPortText.toIntOrNull() ?: 0,
        )
        error = validation
        return validation == null
    }

    // 私钥/证书文件导入（SAF）：读文本填入对应字段，不落盘、不上传。
    var importTarget by remember { mutableStateOf("") }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val target = importTarget
        scope.launch(Dispatchers.IO) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val bytes = input.readBytes()
                    check(bytes.size <= 262_144) { "too large" }
                    bytes.toString(Charsets.UTF_8).trim()
                }
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (text.isNullOrBlank()) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.ssh_import_file_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                } else if (target == "certificate") {
                    certificate = text.lineSequence().firstOrNull { it.isNotBlank() }
                        ?.trim().orEmpty()
                } else {
                    privateKey = text
                }
            }
        }
    }

    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 基本信息卡：名称 / 主机 / 用户名+端口并排。
        Text(text = stringResource(R.string.ssh_basic_info), fontSize = 13.sp)
        SettingsTextField(
            label = stringResource(R.string.ssh_field_name),
            value = name,
            onChange = { name = it },
        )
        SettingsTextField(
            label = stringResource(R.string.ssh_field_host),
            value = host,
            onChange = { input ->
                val looksPasted = input.length - host.length > 1 ||
                    "://" in input || input.any { it.isWhitespace() }
                if (looksPasted && applyPastedTarget(input)) {
                    // 已拆分填充各栏，主机栏只留干净的主机名/IP。
                } else {
                    if (input.trim() != host.trim()) invalidateTestResult()
                    host = input
                }
            },
        )
        Text(
            text = stringResource(R.string.ssh_field_host_paste_hint),
            fontSize = 12.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.weight(2f)) {
                SettingsTextField(
                    label = stringResource(R.string.ssh_field_username),
                    value = username,
                    onChange = { username = it },
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                SettingsTextField(
                    label = stringResource(R.string.ssh_field_port),
                    value = portText,
                    onChange = { input ->
                        val filtered = input.filter(Char::isDigit).take(5)
                        if (filtered != portText) invalidateTestResult()
                        portText = filtered
                    },
                )
            }
        }

        // 登录方式四段：密码 / 私钥 / 免凭据 / 证书。
        Text(text = stringResource(R.string.ssh_login_method), fontSize = 13.sp)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SshAuthType.entries.forEach { type ->
                ChoiceChip(
                    text = stringResource(type.labelRes()),
                    selected = authType == type,
                    onClick = { authType = type },
                )
            }
        }
        when (authType) {
            SshAuthType.PASSWORD -> SettingsTextField(
                label = stringResource(
                    if (hasStoredCredential) R.string.ssh_field_password_keep else R.string.ssh_field_password,
                ),
                value = password,
                secret = true,
                inputTransformation = null,
                onChange = { password = it },
            )
            SshAuthType.PRIVATE_KEY, SshAuthType.CERTIFICATE -> {
                SettingsTextField(
                    label = stringResource(
                        if (hasStoredCredential) {
                            R.string.ssh_field_private_key_keep
                        } else {
                            R.string.ssh_field_private_key
                        },
                    ),
                    value = privateKey,
                    singleLine = false,
                    inputTransformation = null,
                    onChange = { privateKey = it },
                )
                BasicComponent(
                    title = stringResource(R.string.ssh_import_private_key_file),
                    onClick = {
                        importTarget = "private_key"
                        importLauncher.launch(arrayOf("*/*"))
                    },
                )
                SettingsTextField(
                    label = stringResource(R.string.ssh_field_passphrase),
                    value = passphrase,
                    secret = true,
                    inputTransformation = null,
                    onChange = { passphrase = it },
                )
                if (authType == SshAuthType.CERTIFICATE) {
                    SettingsTextField(
                        label = stringResource(
                            if (hasStoredCredential) {
                                R.string.ssh_field_certificate_keep
                            } else {
                                R.string.ssh_field_certificate
                            },
                        ),
                        value = certificate,
                        singleLine = false,
                        inputTransformation = null,
                        onChange = { certificate = it },
                    )
                    BasicComponent(
                        title = stringResource(R.string.ssh_import_certificate_file),
                        onClick = {
                            importTarget = "certificate"
                            importLauncher.launch(arrayOf("*/*"))
                        },
                    )
                }
            }
            SshAuthType.NONE -> Text(
                text = stringResource(R.string.ssh_auth_none_summary),
                fontSize = 12.sp,
            )
        }
        Text(
            text = stringResource(R.string.ssh_credential_encryption_note),
            fontSize = 12.sp,
        )

        // 连接方式三段：仅 Agent / 托管实例 / 已有实例，语义真实执行。
        Text(
            text = stringResource(R.string.ssh_connection_mode),
            fontSize = 13.sp,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SshConnectionMode.entries.forEach { mode ->
                ChoiceChip(
                    text = stringResource(mode.labelRes()),
                    selected = connectionMode == mode,
                    onClick = { connectionMode = mode },
                )
            }
        }
        Text(
            text = stringResource(
                when (connectionMode) {
                    SshConnectionMode.TERMINAL_ONLY -> R.string.ssh_mode_terminal_only_summary
                    SshConnectionMode.STARTUP_COMMAND -> R.string.ssh_mode_startup_summary
                    SshConnectionMode.EXISTING_SESSION -> R.string.ssh_mode_existing_summary
                    SshConnectionMode.CODEX_AGENT -> R.string.ssh_mode_codex_summary
                },
            ),
            fontSize = 12.sp,
        )
        if (connectionMode == SshConnectionMode.STARTUP_COMMAND) {
            SettingsTextField(
                label = stringResource(R.string.ssh_field_startup_command),
                value = startupCommand,
                singleLine = false,
                inputTransformation = null,
                onChange = { startupCommand = it },
            )
        }
        if (connectionMode == SshConnectionMode.EXISTING_SESSION) {
            Text(
                text = stringResource(R.string.ssh_forward_summary),
                fontSize = 12.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SettingsTextField(
                        label = stringResource(R.string.ssh_forward_local_port),
                        value = localForwardPortText,
                        onChange = {
                            localForwardPortText = it.filter(Char::isDigit).take(5)
                        },
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    SettingsTextField(
                        label = stringResource(R.string.ssh_forward_remote_port),
                        value = remoteForwardPortText,
                        onChange = {
                            remoteForwardPortText = it.filter(Char::isDigit).take(5)
                        },
                    )
                }
            }
            SettingsTextField(
                label = stringResource(R.string.ssh_forward_remote_host),
                value = remoteForwardHost,
                onChange = { remoteForwardHost = it },
            )
        }
        SettingsTextField(
            label = stringResource(R.string.ssh_field_working_directory),
            value = workingDirectory,
            inputTransformation = null,
            onChange = { workingDirectory = it },
        )
        SwitchPreference(
            title = stringResource(R.string.ssh_auto_connect_host),
            summary = stringResource(R.string.ssh_auto_connect_host_summary),
            checked = autoConnect,
            onCheckedChange = { autoConnect = it },
        )
        SwitchPreference(
            title = stringResource(R.string.ssh_auto_join_hive),
            summary = stringResource(R.string.ssh_auto_join_hive_summary),
            checked = autoJoinHive,
            onCheckedChange = { autoJoinHive = it },
        )
        SwitchPreference(
            title = stringResource(R.string.ssh_compression),
            summary = stringResource(R.string.ssh_compression_summary),
            checked = compressionEnabled,
            onCheckedChange = { compressionEnabled = it },
        )

        // 指纹卡：已信任/测试确认/未确认如实显示，目标改动后旧指纹作废。
        val targetUnchangedForFingerprint = initial != null &&
            sshHostTargetEquals(
                initial.host, initial.port,
                host.trim(), portText.trim().toIntOrNull() ?: -1,
            )
        val knownFingerprint = initial?.knownHostFingerprint
            ?.takeIf { it.isNotBlank() && targetUnchangedForFingerprint }
        val testedForCurrentTarget = testedFingerprint?.takeIf { tested ->
            tested.matches(host.trim(), portText.trim().toIntOrNull() ?: -1)
        }
        Text(
            text = stringResource(R.string.ssh_fingerprint_status_title) + "：" +
                when {
                    testedForCurrentTarget != null ->
                        (testedForCurrentTarget.keyType.orEmpty() + " " +
                            testedForCurrentTarget.fingerprint).trim()
                    knownFingerprint != null ->
                        (initial?.knownHostKeyType.orEmpty() + " " + knownFingerprint).trim()
                    else -> stringResource(R.string.ssh_fingerprint_not_confirmed)
                },
            fontSize = 12.sp,
        )
        if (initial != null && knownFingerprint != null) {
            BasicComponent(
                title = stringResource(R.string.ssh_clear_fingerprint),
                summary = stringResource(
                    if (clearFingerprint) {
                        R.string.ssh_clear_fingerprint_pending
                    } else {
                        R.string.ssh_clear_fingerprint_summary
                    },
                ),
                onClick = { clearFingerprint = !clearFingerprint },
            )
        }
        error?.let { current ->
            Text(
                text = stringResource(current.messageRes()),
                fontSize = 13.sp,
            )
        }
        if (testSucceeded) {
            Text(
                text = stringResource(R.string.ssh_test_success) +
                    (testLatency?.let {
                        " · " + stringResource(
                            R.string.ssh_test_latency,
                            formatSshLatency(it.tcpMs, it.handshakeMs),
                        )
                    } ?: ""),
                fontSize = 13.sp,
            )
        }
        testError?.let { failure ->
            Text(
                text = stringResource(
                    R.string.ssh_test_failed,
                    stringResource(failure.messageRes()),
                ),
                fontSize = 13.sp,
            )
        }
        // 测试连接 + 保存双按钮（取消在左）。
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BasicComponent(
                title = stringResource(R.string.action_cancel),
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            )
            BasicComponent(
                title = stringResource(
                    if (testing) R.string.ssh_test_testing else R.string.ssh_test_connection,
                ),
                onClick = {
                    if (testing || !validate()) return@BasicComponent
                    testing = true
                    testSucceeded = false
                    testError = null
                    testLatency = null
                    val stored = initial?.let {
                        runCatching { store.get(it.id)?.second }.getOrNull()
                    }
                    val entered = buildCredential()
                    val credential = when {
                        authType == SshAuthType.NONE -> SshCredential()
                        entered != null && stored != null -> SshCredential(
                            password = entered.password ?: stored.password,
                            privateKey = entered.privateKey ?: stored.privateKey,
                            passphrase = entered.passphrase ?: stored.passphrase,
                            certificate = entered.certificate ?: stored.certificate,
                        )
                        entered != null -> entered
                        stored != null -> stored
                        else -> SshCredential()
                    }
                    val targetUnchanged = initial != null &&
                        initial.host == host.trim() &&
                        initial.port == portText.trim().toIntOrNull()
                    val draftHost = SshHost(
                        id = initial?.id ?: "test-connection",
                        name = name.trim(),
                        host = host.trim(),
                        port = portText.trim().toInt(),
                        username = username.trim(),
                        authType = authType,
                        connectionMode = connectionMode,
                        startupCommand = startupCommand,
                        workingDirectory = workingDirectory,
                        compressionEnabled = compressionEnabled,
                        autoConnect = autoConnect,
                        autoJoinHive = autoJoinHive,
                        localForwardPort = localForwardPortText.toIntOrNull() ?: 0,
                        remoteForwardHost = remoteForwardHost.trim(),
                        remoteForwardPort = remoteForwardPortText.toIntOrNull() ?: 0,
                        knownHostKeyType = if (targetUnchanged) {
                            initial?.knownHostKeyType
                        } else {
                            null
                        },
                        knownHostFingerprint = if (targetUnchanged) {
                            initial?.knownHostFingerprint
                        } else {
                            null
                        },
                        knownHostBoundHost = if (targetUnchanged) {
                            initial?.knownHostBoundHost ?: initial?.host
                        } else {
                            null
                        },
                        knownHostBoundPort = if (targetUnchanged) {
                            initial?.knownHostBoundPort ?: initial?.port
                        } else {
                            null
                        },
                    )
                    SshConnectionManager.testConnection(
                        host = draftHost,
                        credential = credential,
                        onFingerprintAccepted = { keyType, fingerprint ->
                            testedFingerprint = SshTestedFingerprint(
                                host = draftHost.host,
                                port = draftHost.port,
                                keyType = keyType,
                                fingerprint = fingerprint,
                            )
                        },
                    ) { failure: SshConnectError?, latency: SshLatency? ->
                        testing = false
                        testSucceeded = failure == null
                        testError = failure
                        testLatency = latency
                    }
                },
                modifier = Modifier.weight(1f),
            )
            BasicComponent(
                title = stringResource(R.string.ssh_save),
                onClick = {
                    if (!validate()) return@BasicComponent
                    onSave(
                        SshHostDraft(
                            name = name,
                            host = host,
                            port = portText.trim().toInt(),
                            username = username,
                            authType = authType,
                            credential = buildCredential(),
                            connectionMode = connectionMode,
                            startupCommand = startupCommand,
                            workingDirectory = workingDirectory,
                            compressionEnabled = compressionEnabled,
                            autoConnect = autoConnect,
                            autoJoinHive = autoJoinHive,
                            localForwardPort = localForwardPortText.toIntOrNull() ?: 0,
                            remoteForwardHost = remoteForwardHost.trim()
                                .ifEmpty { "127.0.0.1" },
                            remoteForwardPort = remoteForwardPortText.toIntOrNull() ?: 0,
                            clearFingerprint = clearFingerprint,
                            testedFingerprint = testedFingerprint?.takeIf { tested ->
                                tested.matches(host.trim(), portText.trim().toInt())
                            },
                        ),
                    )
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun SshHostInputError.messageRes(): Int = when (this) {
    SshHostInputError.NAME_BLANK -> R.string.ssh_error_name_blank
    SshHostInputError.HOST_BLANK -> R.string.ssh_error_host_blank
    SshHostInputError.HOST_INVALID -> R.string.ssh_error_host_invalid
    SshHostInputError.PORT_INVALID -> R.string.ssh_error_port_invalid
    SshHostInputError.USERNAME_BLANK -> R.string.ssh_error_username_blank
    SshHostInputError.USERNAME_INVALID -> R.string.ssh_error_username_invalid
    SshHostInputError.PASSWORD_BLANK -> R.string.ssh_error_password_blank
    SshHostInputError.PRIVATE_KEY_BLANK -> R.string.ssh_error_private_key_blank
    SshHostInputError.PRIVATE_KEY_INVALID -> R.string.ssh_error_private_key_invalid
    SshHostInputError.CERTIFICATE_BLANK -> R.string.ssh_error_certificate_blank
    SshHostInputError.CERTIFICATE_INVALID -> R.string.ssh_error_certificate_invalid
    SshHostInputError.FORWARD_PORT_INVALID -> R.string.ssh_error_forward_port_invalid
    SshHostInputError.FORWARD_HOST_INVALID -> R.string.ssh_error_forward_host_invalid
}
