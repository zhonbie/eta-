package io.github.mangi.eta.ui.screens.ssh

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.ssh.SshAuthType
import io.github.mangi.eta.agent.ssh.SshCredential
import io.github.mangi.eta.agent.ssh.SshHost
import io.github.mangi.eta.agent.ssh.SshHostInputError
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.agent.ssh.validateSshHostInput
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text

/**
 * SSH 主机列表：增删改远程主机，点主机进入终端连接。
 * 密码/私钥只进本机加密存储；编辑时凭据字段留空表示保留已存凭据，界面不回显已存凭据。
 */
@Composable
internal fun SshHostsScreen(
    onBack: () -> Unit,
    onOpenTerminal: (String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { SshHostStore(context) }
    var hosts by remember { mutableStateOf(loadHosts(store)) }
    var loadFailed by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deletingId by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        runCatching { store.list() }
            .onSuccess {
                hosts = it
                loadFailed = false
            }
            .onFailure { loadFailed = true }
    }

    ScaffoldPage(title = stringResource(R.string.ssh_hosts_title), onBack = onBack) {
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
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        BasicComponent(
                            title = host.name,
                            summary = host.target + " · " + stringResource(
                                if (host.authType == SshAuthType.PASSWORD) {
                                    R.string.ssh_auth_password
                                } else {
                                    R.string.ssh_auth_private_key
                                },
                            ),
                            onClick = { onOpenTerminal(host.id) },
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
                                title = stringResource(R.string.ssh_connect),
                                onClick = { onOpenTerminal(host.id) },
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
                                    deletingId = null
                                    refresh()
                                },
                            )
                        }
                        if (editingId == host.id) {
                            key(host.id, "edit") {
                                SshHostForm(
                                    initial = host,
                                    onCancel = { editingId = null },
                                    onSave = { draft ->
                                        saveHost(store, host.id, draft)
                                            .onSuccess {
                                                editingId = null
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
                            onCancel = { adding = false },
                            onSave = { draft ->
                                saveHost(store, null, draft)
                                    .onSuccess {
                                        adding = false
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
    }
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
    val clearFingerprint: Boolean,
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
        )
        if (draft.clearFingerprint) store.clearKnownHostKey(savedId)
        savedId
    }

@Composable
private fun SshHostForm(
    initial: SshHost?,
    onCancel: () -> Unit,
    onSave: (SshHostDraft) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var host by remember { mutableStateOf(initial?.host.orEmpty()) }
    var portText by remember { mutableStateOf((initial?.port ?: 22).toString()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var authType by remember { mutableStateOf(initial?.authType ?: SshAuthType.PASSWORD) }
    // 凭据字段永远从空开始：已存凭据不回显，留空保存即保留。
    var password by remember { mutableStateOf("") }
    var privateKey by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var clearFingerprint by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<SshHostInputError?>(null) }
    val hasStoredCredential = initial != null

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
            onChange = { host = it },
        )
        SettingsTextField(
            label = stringResource(R.string.ssh_field_port),
            value = portText,
            onChange = { portText = it.filter(Char::isDigit).take(5) },
        )
        SettingsTextField(
            label = stringResource(R.string.ssh_field_username),
            value = username,
            onChange = { username = it },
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
        }
        if (initial != null && !initial.knownHostFingerprint.isNullOrBlank()) {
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
                title = stringResource(R.string.ssh_save),
                onClick = {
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
                    if (validation != null) {
                        error = validation
                    } else {
                        error = null
                        val credential = when (authType) {
                            SshAuthType.PASSWORD ->
                                password.takeIf { it.isNotEmpty() }?.let { SshCredential(password = it) }
                            SshAuthType.PRIVATE_KEY ->
                                privateKey.trim().takeIf { it.isNotEmpty() }?.let {
                                    SshCredential(
                                        privateKey = it,
                                        passphrase = passphrase.takeIf { value -> value.isNotEmpty() },
                                    )
                                }
                        }
                        onSave(
                            SshHostDraft(
                                name = name,
                                host = host,
                                port = portText.trim().toInt(),
                                username = username,
                                authType = authType,
                                credential = credential,
                                clearFingerprint = clearFingerprint,
                            ),
                        )
                    }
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
}
