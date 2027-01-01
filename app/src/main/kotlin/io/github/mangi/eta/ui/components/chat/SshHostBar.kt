package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusRunning
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.screens.ssh.SshConnectionManager
import io.github.mangi.eta.ui.screens.ssh.SshConnectionStatus
import io.github.mangi.eta.ui.screens.ssh.SshHostConnectionState
import io.github.mangi.eta.ui.screens.ssh.sshStatusText
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 对话页顶部的主机条：仅当前选中远程主机时显示（本机不占位），
 * 一行呈现主机名、真实连接状态点、托管状态与隧道地址。
 * 隧道地址合并已有实例的自动转发（state.forwardAddress）与手动添加的
 * 端口转发（SshConnectionManager.forwards），去重后一并显示。
 * [onOpenSshHosts] 为空时只显示不点击，不做假跳转。
 *
 * 返回是否实际显示了主机条，调用方据此决定聊天主体是否还要 topInset。
 */
@Composable
internal fun SshHostBar(
    onOpenSshHosts: (() -> Unit)?,
    topInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
): Boolean {
    val context = LocalContext.current
    LaunchedEffect(context) { SshConnectionManager.initialize(context) }
    val selectedHostId by SshConnectionManager.selectedHostId.collectAsState()
    val connectionStates by SshConnectionManager.states.collectAsState()
    val manualForwards by SshConnectionManager.forwards.collectAsState()
    val hostsVersion by SshConnectionManager.hostsVersion.collectAsState()

    val host = remember(selectedHostId, hostsVersion) {
        val id = selectedHostId ?: return@remember null
        runCatching { SshHostStore(context).list().firstOrNull { it.id == id } }
            .getOrNull()
    } ?: return false

    val state = connectionStates[host.id] ?: SshHostConnectionState()
    val forwardAddresses = (
        listOfNotNull(state.forwardAddress) +
            manualForwards.filter { it.first == host.id }.map { it.second.localAddress }
        ).distinct()
    val detailParts = mutableListOf(sshStatusText(state))
    val managedStatus = state.managedStatus
    if (managedStatus != null) {
        // Codex Agent 状态行（codex:ready/not-installed/...）显示人话，
        // 未装/未连/目录不存在都如实呈现，不假装已就绪。
        detailParts += if (managedStatus.startsWith("codex:")) {
            io.github.mangi.eta.agent.ssh.sshCodexStatusLabel(managedStatus)
        } else {
            stringResource(R.string.ssh_managed_status, managedStatus)
        }
    }
    for (address in forwardAddresses) {
        detailParts += stringResource(R.string.ssh_forward_active, address)
    }
    val detail = detailParts.joinToString(" · ")
    val dotColor: Color = when (state.status) {
        SshConnectionStatus.CONNECTED -> StatusSuccess
        SshConnectionStatus.CONNECTING -> StatusRunning
        SshConnectionStatus.FAILED -> StatusError
        SshConnectionStatus.DISCONNECTED ->
            MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.55f)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = topInset)
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .then(
                if (onOpenSshHosts != null) {
                    Modifier.clickable { onOpenSshHosts() }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = host.name,
            style = MiuixTheme.textStyles.body2.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = detail,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
    return true
}
