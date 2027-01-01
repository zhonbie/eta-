package io.github.mangi.eta.ui.screens.ssh

import androidx.compose.foundation.layout.Arrangement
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
import io.github.mangi.eta.agent.ssh.SshTestedFingerprint
import io.github.mangi.eta.agent.ssh.parseSshTargetInput
import io.github.mangi.eta.agent.ssh.sshHostTargetEquals
import io.github.mangi.eta.agent.ssh.validateSshHostInput
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SwitchPreference

/**
 * 远程主机页：正在使用的主机卡片、SSH 主机列表（真实连接状态）、添加/编辑主机
 * （连接方式、启动命令、工作目录、压缩、指纹状态、测试连接）、启动自动连接与
 * 精简历史开关。密码/私钥只进本机 Keystore 加密存储；编辑时凭据字段留空表示
 * 保留已存凭据，界面不回显已存凭据。
 */
@Composable
internal fun SshHostsScreen(
    onBack: () -> Unit,
    onOpenTerminal: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { SshHostStore(context) }
    var hosts by remember { mutableStateOf(loadHosts(store)) }
    var loadFailed by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deletingId by remember { mutableStateOf<String?>(null) }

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
                            summary = sshStatusText(state) + " · SSH " + currentHost.target,
                            onClick = { onOpenTerminal(currentHost.id) },
                        )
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
                        BasicComponent(
                            title = host.name + if (isCurrent) {
                                " · " + stringResource(R.string.ssh_selected_current)
                            } else {
                                ""
                            },
                            summary = sshStatusText(state) + " · " + host.target + " · " +
                                stringResource(
                                    if (host.authType == SshAuthType.PASSWORD) {
                                        R.string.ssh_auth_password
                                    } else {
                                        R.string.ssh_auth_private_key
                                    },
                                ),
                            onClick = {
                                SshConnectionManager.selectHost(host.id, connect = false)
                                onOpenTerminal(host.id)
                            },
                        )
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
    val clearFingerprint: Boolean,
    /** 测试连接时用户已确认的指纹（绑定测试目标），保存后一并落盘，避免再确认一次。 */
    val testedFingerprint: SshTestedFingerprint?,
)

private fun saveHost(store: SshHostStore, id: String?, draft: SshHostDraft): Result<String> =
    runCatching {
        val savedId = store.upsert(
            id = id,
            name = draft.name,
            host = draft.host,
            port = draft.port,
            username = draft.username,
            authType = draft.authType,
            credential = draft.credential,
            connectionMode = draft.connectionMode,
            startupCommand = draft.startupCommand,
            workingDirectory = draft.workingDirectory,
            compressionEnabled = draft.compressionEnabled,
        )
        if (draft.clearFingerprint) {
            store.clearKnownHostKey(savedId)
        } else {
            // 只在保存目标与测试目标一致时落盘测试指纹；测试后改过地址/端口
            // 则丢弃，保存后首次连接新目标重新确认（存储层还会再核对一次）。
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
    var testedFingerprint by remember { mutableStateOf<SshTestedFingerprint?>(null) }
    val hasStoredCredential = initial != null

    /**
     * 把主机栏的粘贴内容（ssh://user@host:port、user@host:port、
     * ssh -p 25966 user@host 等）拆分填充到名称/用户名/端口。
     * 返回是否成功拆分；拆不开保留原文，校验会拒绝整串误填。
     * 名称只在为空时填充，不覆盖用户已起的名字；粘贴没带的用户名/端口保留原值。
     */
    fun applyPastedTarget(raw: String): Boolean {
        val parsed = parseSshTargetInput(raw) ?: return false
        // 纯主机名不算粘贴拆分，避免打字途中被改写。
        if (parsed.username == null && parsed.port == null &&
            parsed.host == raw.trim()
        ) {
            return false
        }
        host = parsed.host
        parsed.username?.let { username = it }
        parsed.port?.let { portText = it.toString() }
        if (name.isBlank()) name = parsed.suggestedName
        // 目标变了：此前测试确认的指纹与测试结果全部作废。
        testedFingerprint = null
        testSucceeded = false
        testError = null
        return true
    }

    /** 目标字段被改动后，测试指纹/结果作废（指纹只绑定测试时的 host:port）。 */
    fun invalidateTestResult() {
        testedFingerprint = null
        testSucceeded = false
        testError = null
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
        SshAuthType.CERTIFICATE ->
            privateKey.trim().takeIf { it.isNotEmpty() }?.let {
                SshCredential(
                    privateKey = it,
                    passphrase = passphrase.takeIf { value -> value.isNotEmpty() },
                    certificate = certificate.trim().takeIf { value -> value.isNotEmpty() },
                )
            }
    }

    fun validate(): Boolean {
        // 保存/测试前再拆一次：逐字打出的 user@host:port 也能正确填充，
        // 拆不开的整串由校验拒绝，不会把命令/URL 当主机名保存。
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
        )
        error = validation
        return validation == null
    }

    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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
        SettingsTextField(
            label = stringResource(R.string.ssh_field_username),
            value = username,
            onChange = { username = it },
        )
        SettingsTextField(
            label = stringResource(R.string.ssh_field_port),
            value = portText,
            onChange = { input ->
                val filtered = input.filter(Char::isDigit).take(5)
                if (filtered != portText) invalidateTestResult()
                portText = filtered
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip(
                text = stringResource(R.string.ssh_auth_password),
                selected = authType == SshAuthType.PASSWORD,
                onClick = { authType = SshAuthType.PASSWORD },
            )
            ChoiceChip(
                text = stringResource(R.string.ssh_auth_private_key),
                selected = authType == SshAuthType.PRIVATE_KEY,
                onClick = { authType = SshAuthType.PRIVATE_KEY },
            )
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
            SshAuthType.PRIVATE_KEY -> {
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
                SettingsTextField(
                    label = stringResource(R.string.ssh_field_passphrase),
                    value = passphrase,
                    secret = true,
                    inputTransformation = null,
                    onChange = { passphrase = it },
                )
            }
            SshAuthType.NONE -> Text(
                text = stringResource(R.string.ssh_auth_none_summary),
                fontSize = 12.sp,
            )
            SshAuthType.CERTIFICATE -> {
                SettingsTextField(
                    label = stringResource(R.string.ssh_field_private_key),
                    value = privateKey,
                    singleLine = false,
                    inputTransformation = null,
                    onChange = { privateKey = it },
                )
                SettingsTextField(
                    label = stringResource(R.string.ssh_field_certificate),
                    value = certificate,
                    singleLine = false,
                    inputTransformation = null,
                    onChange = { certificate = it },
                )
            }
        }
        Text(
            text = stringResource(R.string.ssh_credential_encryption_note),
            fontSize = 12.sp,
        )
        Text(
            text = stringResource(R.string.ssh_connection_mode),
            fontSize = 13.sp,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoiceChip(
                text = stringResource(R.string.ssh_mode_terminal_only),
                selected = connectionMode == SshConnectionMode.TERMINAL_ONLY,
                onClick = { connectionMode = SshConnectionMode.TERMINAL_ONLY },
            )
            ChoiceChip(
                text = stringResource(R.string.ssh_mode_startup_command),
                selected = connectionMode == SshConnectionMode.STARTUP_COMMAND,
                onClick = { connectionMode = SshConnectionMode.STARTUP_COMMAND },
            )
            ChoiceChip(
                text = stringResource(R.string.ssh_mode_existing_session),
                selected = connectionMode == SshConnectionMode.EXISTING_SESSION,
                onClick = { connectionMode = SshConnectionMode.EXISTING_SESSION },
            )
        }
        Text(
            text = stringResource(
                when (connectionMode) {
                    SshConnectionMode.TERMINAL_ONLY -> R.string.ssh_mode_terminal_only_summary
                    SshConnectionMode.STARTUP_COMMAND -> R.string.ssh_mode_startup_summary
                    SshConnectionMode.EXISTING_SESSION -> R.string.ssh_mode_existing_summary
                },
            ),
            fontSize = 12.sp,
        )
        if (connectionMode != SshConnectionMode.TERMINAL_ONLY) {
            SettingsTextField(
                label = stringResource(
                    if (connectionMode == SshConnectionMode.EXISTING_SESSION) {
                        R.string.ssh_field_session_name
                    } else {
                        R.string.ssh_field_startup_command
                    },
                ),
                value = startupCommand,
                singleLine = connectionMode == SshConnectionMode.EXISTING_SESSION,
                inputTransformation = null,
                onChange = { startupCommand = it },
            )
        }
        SettingsTextField(
            label = stringResource(R.string.ssh_field_working_directory),
            value = workingDirectory,
            inputTransformation = null,
            onChange = { workingDirectory = it },
        )
        SwitchPreference(
            title = stringResource(R.string.ssh_compression),
            summary = stringResource(R.string.ssh_compression_summary),
            checked = compressionEnabled,
            onCheckedChange = { compressionEnabled = it },
        )
        // 主机指纹状态：已信任的显示出来，未确认的说明首次连接核对。
        // 地址/端口已改动时旧指纹作废，显示为未确认，不误导用户以为还受信任。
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
                text = stringResource(R.string.ssh_test_success),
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
                    // 编辑时凭据留空：用已存凭据测试（不回显、不出本机）。
                    val stored = initial?.let {
                        runCatching { store.get(it.id)?.second }.getOrNull()
                    }
                    val entered = buildCredential()
                    val credential = when {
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
                            // 指纹与测试目标一起记住；之后改地址/端口即作废。
                            testedFingerprint = SshTestedFingerprint(
                                host = draftHost.host,
                                port = draftHost.port,
                                keyType = keyType,
                                fingerprint = fingerprint,
                            )
                        },
                    ) { failure: SshConnectError? ->
                        testing = false
                        testSucceeded = failure == null
                        testError = failure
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
                            startupCommand = if (
                                connectionMode == SshConnectionMode.TERMINAL_ONLY
                            ) {
                                initial?.startupCommand.orEmpty()
                            } else {
                                startupCommand
                            },
                            workingDirectory = workingDirectory,
                            compressionEnabled = compressionEnabled,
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
