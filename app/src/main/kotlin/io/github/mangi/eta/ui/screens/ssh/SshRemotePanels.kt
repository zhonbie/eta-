package io.github.mangi.eta.ui.screens.ssh

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import io.github.mangi.eta.agent.ssh.SshConnectException
import io.github.mangi.eta.agent.ssh.SshForward
import io.github.mangi.eta.agent.ssh.SshHost
import io.github.mangi.eta.agent.ssh.SshSftpEntry
import io.github.mangi.eta.agent.ssh.sftpJoinPath
import io.github.mangi.eta.agent.ssh.sftpParentPath
import io.github.mangi.eta.agent.ssh.truncateSshOutput
import io.github.mangi.eta.agent.ssh.validateSshForward
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassBottomSheet

/**
 * 远程工具面板：exec 执行、SFTP 文件浏览/上传/下载、本地端口转发管理。
 * 全部走真实 SSH 通道（exec/sftp/direct-tcpip），凭据不出本机，
 * 指纹确认走全局弹窗；文件传输经系统文件选择器（SAF）流式进行。
 */
@Composable
private fun SshPanelSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    GlassBottomSheet(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        progressiveBlur = LocalAppearanceSettings.current.progressiveBlurEnabled,
        title = title,
        onDismissRequest = onDismiss,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

/** 在远程主机上执行一条命令并显示 stdout/stderr/退出码。 */
@Composable
internal fun SshExecPanel(host: SshHost, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var command by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var output by remember { mutableStateOf("") }
    SshPanelSheet(
        title = stringResource(R.string.ssh_exec_title) + " · " + host.name,
        onDismiss = onDismiss,
    ) {
        SettingsTextField(
            label = stringResource(R.string.ssh_exec_command_hint),
            value = command,
            singleLine = false,
            inputTransformation = null,
            onChange = { command = it },
        )
        BasicComponent(
            title = stringResource(
                if (running) R.string.ssh_exec_running else R.string.ssh_exec_run,
            ),
            onClick = {
                if (running || command.isBlank()) return@BasicComponent
                running = true
                output = ""
                scope.launch(Dispatchers.IO) {
                    val pair = SshConnectionManager.remoteSession(context, host.id)
                    val text = if (pair == null) {
                        context.getString(R.string.ssh_host_not_found)
                    } else {
                        val (_, session) = pair
                        try {
                            session.connectSessionOnly(prepareMode = true)
                            val result = session.exec(
                                command = command.trim(),
                                timeoutMs = 60_000,
                                cwd = host.workingDirectory.trim().ifEmpty { null },
                            )
                            buildString {
                                append("exit=").append(result.exitCode?.toString() ?: "?")
                                if (result.timedOut) append(" (timeout)")
                                append("\n")
                                append(truncateSshOutput(result.stdout).first)
                                if (result.stderr.isNotBlank()) {
                                    append("\n[stderr]\n")
                                    append(truncateSshOutput(result.stderr, 4_000).first)
                                }
                            }
                        } catch (failure: SshConnectException) {
                            context.getString(failure.kind.messageRes())
                        } catch (_: Exception) {
                            context.getString(R.string.ssh_error_generic)
                        } finally {
                            session.close()
                        }
                    }
                    withContext(Dispatchers.Main) {
                        output = text
                        running = false
                    }
                }
            },
        )
        if (output.isNotEmpty()) {
            Text(text = output, fontSize = 12.sp, fontFamily = EtaMonospace)
        }
    }
}

/** SFTP 浏览：目录导航、文件下载到本机（SAF）、上传本机文件（SAF）到当前目录。 */
@Composable
internal fun SshSftpPanel(host: SshHost, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by remember {
        mutableStateOf(host.workingDirectory.trim().ifEmpty { "." })
    }
    var entries by remember { mutableStateOf<List<SshSftpEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var downloadTarget by remember { mutableStateOf<SshSftpEntry?>(null) }

    fun refresh(targetPath: String) {
        if (loading) return
        loading = true
        message = ""
        scope.launch(Dispatchers.IO) {
            val pair = SshConnectionManager.remoteSession(context, host.id)
            if (pair == null) {
                withContext(Dispatchers.Main) {
                    message = context.getString(R.string.ssh_host_not_found)
                    loading = false
                }
                return@launch
            }
            val (_, session) = pair
            try {
                session.connectSessionOnly(prepareMode = false)
                val listed = session.sftpList(targetPath)
                withContext(Dispatchers.Main) {
                    path = targetPath
                    entries = listed
                    loading = false
                }
            } catch (failure: SshConnectException) {
                withContext(Dispatchers.Main) {
                    message = context.getString(failure.kind.messageRes())
                    loading = false
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    message = context.getString(R.string.ssh_error_generic)
                    loading = false
                }
            } finally {
                session.close()
            }
        }
    }

    LaunchedEffect(Unit) { refresh(path) }

    val downloadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val entry = downloadTarget
        downloadTarget = null
        if (uri == null || entry == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val pair = SshConnectionManager.remoteSession(context, host.id)
            val text = if (pair == null) {
                context.getString(R.string.ssh_host_not_found)
            } else {
                val (_, session) = pair
                try {
                    session.connectSessionOnly(prepareMode = false)
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: error("open failed")
                    val bytes = output.use {
                        session.sftpDownload(sftpJoinPath(path, entry.name), it)
                    }
                    context.getString(R.string.ssh_sftp_done, bytes)
                } catch (failure: SshConnectException) {
                    context.getString(failure.kind.messageRes())
                } catch (_: Exception) {
                    context.getString(R.string.ssh_error_generic)
                } finally {
                    session.close()
                }
            }
            withContext(Dispatchers.Main) { message = text }
        }
    }

    val uploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val displayName = runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "upload.bin"
            val pair = SshConnectionManager.remoteSession(context, host.id)
            val text = if (pair == null) {
                context.getString(R.string.ssh_host_not_found)
            } else {
                val (_, session) = pair
                try {
                    session.connectSessionOnly(prepareMode = false)
                    val input = context.contentResolver.openInputStream(uri)
                        ?: error("open failed")
                    val bytes = input.use {
                        session.sftpUpload(it, sftpJoinPath(path, displayName))
                    }
                    context.getString(R.string.ssh_sftp_done, bytes)
                } catch (failure: SshConnectException) {
                    context.getString(failure.kind.messageRes())
                } catch (_: Exception) {
                    context.getString(R.string.ssh_error_generic)
                } finally {
                    session.close()
                }
            }
            withContext(Dispatchers.Main) {
                message = text
                refresh(path)
            }
        }
    }

    SshPanelSheet(
        title = stringResource(R.string.ssh_sftp_title) + " · " + host.name,
        onDismiss = onDismiss,
    ) {
        Text(text = path, fontSize = 13.sp, fontFamily = EtaMonospace)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BasicComponent(
                title = stringResource(R.string.ssh_sftp_parent),
                onClick = { refresh(sftpParentPath(path)) },
                modifier = Modifier.weight(1f),
            )
            BasicComponent(
                title = stringResource(R.string.ssh_sftp_upload),
                onClick = { uploadLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f),
            )
        }
        if (loading) {
            Text(text = stringResource(R.string.ssh_sftp_loading), fontSize = 13.sp)
        }
        if (message.isNotEmpty()) {
            Text(text = message, fontSize = 13.sp)
        }
        if (!loading && entries.isEmpty() && message.isEmpty()) {
            Text(text = stringResource(R.string.ssh_sftp_empty), fontSize = 13.sp)
        }
        entries.forEach { entry ->
            BasicComponent(
                title = (if (entry.isDirectory) "▸ " else "· ") + entry.name,
                summary = if (entry.isDirectory) "" else "${entry.sizeBytes} B",
                onClick = {
                    if (entry.isDirectory) {
                        refresh(sftpJoinPath(path, entry.name))
                    } else {
                        downloadTarget = entry
                        downloadLauncher.launch(entry.name)
                    }
                },
            )
        }
    }
}

/** 本地端口转发管理：列出生效中的转发、添加（绑 127.0.0.1）、停止。 */
@Composable
internal fun SshForwardPanel(host: SshHost, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val forwards by SshConnectionManager.forwards.collectAsState()
    val mine = forwards.filter { it.first == host.id }
    var localPortText by remember {
        mutableStateOf((host.localForwardPort.takeIf { it > 0 } ?: 18080).toString())
    }
    var remoteHost by remember {
        mutableStateOf(host.remoteForwardHost.ifBlank { "127.0.0.1" })
    }
    var remotePortText by remember {
        mutableStateOf((host.remoteForwardPort.takeIf { it > 0 } ?: 8080).toString())
    }
    var message by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }

    SshPanelSheet(
        title = stringResource(R.string.ssh_forward_title) + " · " + host.name,
        onDismiss = onDismiss,
    ) {
        Text(text = stringResource(R.string.ssh_forward_summary), fontSize = 12.sp)
        if (mine.isEmpty()) {
            Text(text = stringResource(R.string.ssh_forward_empty), fontSize = 13.sp)
        }
        mine.forEach { (_, forward) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BasicComponent(
                    title = forward.localAddress + " → " +
                        forward.remoteHost + ":" + forward.remotePort,
                    modifier = Modifier.weight(1f),
                )
                BasicComponent(
                    title = stringResource(R.string.ssh_forward_delete),
                    onClick = {
                        SshConnectionManager.removeForward("${host.id}:${forward.localPort}")
                    },
                )
            }
        }
        SettingsTextField(
            label = stringResource(R.string.ssh_forward_local_port),
            value = localPortText,
            onChange = { localPortText = it.filter(Char::isDigit).take(5) },
        )
        SettingsTextField(
            label = stringResource(R.string.ssh_forward_remote_host),
            value = remoteHost,
            onChange = { remoteHost = it },
        )
        SettingsTextField(
            label = stringResource(R.string.ssh_forward_remote_port),
            value = remotePortText,
            onChange = { remotePortText = it.filter(Char::isDigit).take(5) },
        )
        if (message.isNotEmpty()) {
            Text(text = message, fontSize = 13.sp)
        }
        BasicComponent(
            title = stringResource(R.string.ssh_forward_add),
            onClick = {
                if (adding) return@BasicComponent
                val localPort = localPortText.toIntOrNull() ?: 0
                val remotePort = remotePortText.toIntOrNull() ?: 0
                val invalid = validateSshForward(localPort, remoteHost.trim(), remotePort)
                if (invalid != null) {
                    message = context.getString(
                        if (invalid.name == "FORWARD_HOST_INVALID") {
                            R.string.ssh_error_forward_host_invalid
                        } else {
                            R.string.ssh_error_forward_port_invalid
                        },
                    )
                    return@BasicComponent
                }
                adding = true
                message = ""
                SshConnectionManager.addForward(
                    context = context,
                    hostId = host.id,
                    forward = SshForward(localPort, remoteHost.trim(), remotePort),
                ) { assigned, error ->
                    adding = false
                    message = if (assigned != null) {
                        context.getString(R.string.ssh_forward_active, assigned.localAddress)
                    } else {
                        context.getString(
                            error?.messageRes() ?: R.string.ssh_error_generic,
                        )
                    }
                }
            },
        )
    }
}
