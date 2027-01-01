package io.github.mangi.eta.ui.components.pane

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.ssh.SshHost
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.TopLayer
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.glassSurface
import io.github.mangi.eta.ui.components.rememberSymbolVector
import io.github.mangi.eta.ui.screens.ssh.SshConnectionManager
import io.github.mangi.eta.ui.screens.ssh.SshConnectionStatus
import io.github.mangi.eta.ui.screens.ssh.SshHostConnectionState
import io.github.mangi.eta.ui.screens.ssh.sshStatusText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 对话侧边栏下方的主机/服务器切换区：显示当前终端主机（本机或所选 SSH 主机）
 * 与真实连接状态，点击弹出切换列表（本机 + 已保存 SSH 主机，选中打勾，
 * 附管理远程主机入口）。切换到远程主机后后台建立/复用其 SSH 会话，
 * 打开终端即进入所选主机；切回本机则打开本地终端。
 */
@Composable
internal fun PaneHostSwitcher(
    containerColor: Color,
    onOpenLocalTerminal: () -> Unit,
    onOpenSshTerminal: (String) -> Unit,
    onManageHosts: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { SshConnectionManager.initialize(context) }
    val selectedHostId by SshConnectionManager.selectedHostId.collectAsState()
    val connectionStates by SshConnectionManager.states.collectAsState()
    val hostsVersion by SshConnectionManager.hostsVersion.collectAsState()
    var hosts by remember { mutableStateOf<List<SshHost>>(emptyList()) }
    var showMenu by remember { mutableStateOf(false) }
    var rowBounds by remember { mutableStateOf(Rect.Zero) }

    LaunchedEffect(hostsVersion, showMenu) {
        hosts = withContext(Dispatchers.IO) {
            runCatching { SshHostStore(context).list() }.getOrDefault(emptyList())
        }
    }

    val currentHost = hosts.firstOrNull { it.id == selectedHostId }
    val currentState = currentHost?.let {
        connectionStates[it.id] ?: SshHostConnectionState()
    }
    val colors = MiuixTheme.colorScheme
    val openCurrentTerminal: () -> Unit = {
        val host = currentHost
        if (host == null) onOpenLocalTerminal() else onOpenSshTerminal(host.id)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(containerColor)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Left))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .glassSurface(cornerRadius = 16.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .clickable(role = Role.Button) { showMenu = true }
                .onGloballyPositioned { rowBounds = it.boundsInWindow() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = rememberSymbolPainter(
                    if (currentHost == null) {
                        MiuixIcons.Symbol.Processor
                    } else {
                        MiuixIcons.Symbol.Computer
                    },
                ),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currentHost?.name
                        ?: stringResource(R.string.ssh_current_local),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (currentState != null) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusDotColor(currentState.status)),
                        )
                    }
                    Text(
                        text = stringResource(R.string.ssh_terminal_host) + " · " +
                            if (currentHost == null || currentState == null) {
                                stringResource(R.string.ssh_current_local_summary)
                            } else {
                                sshStatusText(currentState)
                            },
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.ssh_open_terminal),
                        onClick = openCurrentTerminal,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Computer),
                    contentDescription = stringResource(R.string.ssh_open_terminal),
                    modifier = Modifier.size(17.dp),
                    tint = colors.onSurfaceVariantSummary,
                )
            }
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = colors.onSurfaceVariantSummary,
            )
        }
    }

    // 切换主机底部弹窗：本机 + 云机列表（选中打勾、真实连接状态），
    // 附打开终端与管理远程主机入口；不放任何未实现的假入口。
    GlassBottomSheet(
        show = showMenu,
        backdrop = currentGlassOverlayBackdrop(),
        progressiveBlur = LocalAppearanceSettings.current.progressiveBlurEnabled,
        title = stringResource(R.string.ssh_switch_host_title),
        onDismissRequest = { showMenu = false },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(innerPadding)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            GlassPopupItem(
                text = (if (currentHost == null) "✓ " else "") +
                    stringResource(R.string.ssh_current_local) + " · " +
                    stringResource(R.string.ssh_current_local_summary),
                icon = rememberSymbolVector(MiuixIcons.Symbol.Processor),
                onClick = {
                    showMenu = false
                    SshConnectionManager.selectLocal()
                },
            )
            if (hosts.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.ssh_cloud_hosts),
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            hosts.forEach { host ->
                val state = connectionStates[host.id] ?: SshHostConnectionState()
                GlassPopupItem(
                    text = (if (host.id == selectedHostId) "✓ " else "") +
                        host.name + " · " + sshStatusText(state) +
                        (state.latencyMs?.let { " · ${it}ms" } ?: "") +
                        (state.forwardAddress?.let { " · $it" } ?: ""),
                    icon = rememberSymbolVector(MiuixIcons.Symbol.Computer),
                    onClick = {
                        showMenu = false
                        SshConnectionManager.selectHost(host.id, connect = true)
                    },
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(
                    horizontal = GlassPopupDefaults.DividerPaddingHorizontal,
                    vertical = GlassPopupDefaults.DividerPaddingVertical,
                ),
            )
            GlassPopupItem(
                text = stringResource(R.string.ssh_open_terminal),
                icon = rememberSymbolVector(MiuixIcons.Symbol.Computer),
                onClick = {
                    showMenu = false
                    openCurrentTerminal()
                },
            )
            GlassPopupItem(
                text = stringResource(R.string.ssh_manage_remote_hosts),
                icon = rememberSymbolVector(MiuixIcons.Symbol.Settings),
                onClick = {
                    showMenu = false
                    onManageHosts()
                },
            )
        }
    }

}

private fun statusDotColor(status: SshConnectionStatus): Color = when (status) {
    SshConnectionStatus.CONNECTED -> Color(0xFF2E9E5B)
    SshConnectionStatus.CONNECTING -> Color(0xFFE8A13A)
    SshConnectionStatus.FAILED -> Color(0xFFD64545)
    SshConnectionStatus.DISCONNECTED -> Color(0xFF9A9A9A)
}
