package io.github.mangi.eta.ui.screens.devices

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.devicepair.PairedDeviceManager
import io.github.mangi.eta.agent.devicepair.WebConsoleServer
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SwitchPreference

/**
 * 配对与设备页：生成一次性配对码、输入配对码添加设备、已登录设备管理
 * （撤销真实生效）、网页版远程控制台开关（只绑局域网、令牌鉴权、只读）。
 *
 * 现有依赖没有扫码/二维码库且无相机权限，配对走文本码手动输入：
 * 另一台设备打开控制台配对页输入文本码，或在本页兑换；不做假扫码入口。
 * [section] 为 "web" 时网页控制台排在最前（远程主机页「更多」直达）。
 */
@Composable
internal fun DevicesScreen(
    onBack: () -> Unit,
    section: String = "devices",
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { PairedDeviceManager.initialize(context) }
    val devices by PairedDeviceManager.devices.collectAsState()
    val pendingExpiresAt by PairedDeviceManager.pendingExpiresAt.collectAsState()
    val consoleState by WebConsoleServer.state.collectAsState()

    // 配对码/令牌明文只留在内存里展示一次，不落盘、不进日志。
    var pairingCode by remember { mutableStateOf("") }
    var redeemName by remember { mutableStateOf("") }
    var redeemCode by remember { mutableStateOf("") }
    var issuedToken by remember { mutableStateOf("") }
    var revokingId by remember { mutableStateOf<String?>(null) }

    val pairingSection: @Composable () -> Unit = {
        SmallTitle(stringResource(R.string.devices_pairing_title))
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.devices_pairing_note),
                    fontSize = 12.sp,
                )
                if (pairingCode.isNotEmpty() && pendingExpiresAt > System.currentTimeMillis()) {
                    Text(text = pairingCode, fontSize = 24.sp)
                    Text(
                        text = stringResource(
                            R.string.devices_pairing_expires,
                            formatTime(pendingExpiresAt),
                        ),
                        fontSize = 12.sp,
                    )
                    if (consoleState.running) {
                        Text(
                            text = stringResource(
                                R.string.devices_pairing_url,
                                consoleState.url + "pair",
                            ),
                            fontSize = 12.sp,
                        )
                    }
                    BasicComponent(
                        title = stringResource(R.string.devices_pairing_cancel),
                        onClick = {
                            PairedDeviceManager.cancelPairingCode()
                            pairingCode = ""
                        },
                    )
                }
                BasicComponent(
                    title = stringResource(R.string.devices_pairing_generate),
                    summary = stringResource(R.string.devices_pairing_generate_summary),
                    onClick = {
                        pairingCode = PairedDeviceManager.generatePairingCode()
                    },
                )
            }
        }
        SmallTitle(stringResource(R.string.devices_redeem_title))
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettingsTextField(
                    label = stringResource(R.string.devices_redeem_name_label),
                    value = redeemName,
                    inputTransformation = null,
                    onChange = { redeemName = it },
                )
                SettingsTextField(
                    label = stringResource(R.string.devices_redeem_code_label),
                    value = redeemCode,
                    inputTransformation = null,
                    onChange = { redeemCode = it },
                )
                BasicComponent(
                    title = stringResource(R.string.devices_redeem_action),
                    onClick = {
                        when (val result = PairedDeviceManager.redeemPairingCode(
                            redeemCode,
                            redeemName,
                        )) {
                            is PairedDeviceManager.RedeemResult.Success -> {
                                issuedToken = result.token
                                redeemCode = ""
                                pairingCode = ""
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.devices_redeem_done),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                            PairedDeviceManager.RedeemResult.InvalidOrExpired -> {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.devices_redeem_failed),
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    },
                )
                if (issuedToken.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.devices_token_once),
                        fontSize = 12.sp,
                    )
                    Text(text = issuedToken, fontSize = 13.sp)
                    BasicComponent(
                        title = stringResource(R.string.devices_token_hide),
                        onClick = { issuedToken = "" },
                    )
                }
            }
        }
    }

    val devicesSection: @Composable () -> Unit = {
        SmallTitle(stringResource(R.string.devices_list_title))
        if (devices.isEmpty()) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.devices_list_empty),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        devices.forEach { device ->
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    BasicComponent(
                        title = device.name + " · " + stringResource(
                            if (device.revoked) {
                                R.string.devices_status_revoked
                            } else {
                                R.string.devices_status_logged_in
                            },
                        ),
                        summary = stringResource(
                            R.string.devices_last_seen,
                            formatTime(device.lastSeenAt),
                        ) + " · " + stringResource(
                            R.string.devices_created,
                            formatTime(device.createdAt),
                        ),
                    )
                    if (!device.revoked) {
                        if (revokingId == device.id) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                BasicComponent(
                                    title = stringResource(R.string.devices_revoke_confirm),
                                    onClick = {
                                        PairedDeviceManager.revokeDevice(device.id)
                                        revokingId = null
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                BasicComponent(
                                    title = stringResource(R.string.action_cancel),
                                    onClick = { revokingId = null },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            BasicComponent(
                                title = stringResource(R.string.devices_revoke),
                                summary = stringResource(R.string.devices_revoke_summary),
                                onClick = { revokingId = device.id },
                            )
                        }
                    } else {
                        BasicComponent(
                            title = stringResource(R.string.devices_delete_record),
                            onClick = { PairedDeviceManager.deleteDevice(device.id) },
                        )
                    }
                }
            }
        }
    }

    val webSection: @Composable () -> Unit = {
        SmallTitle(stringResource(R.string.devices_web_title))
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                SwitchPreference(
                    title = stringResource(R.string.devices_web_switch),
                    summary = stringResource(R.string.devices_web_switch_summary),
                    checked = consoleState.running,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            val result = WebConsoleServer.start(context)
                            if (!result.running && result.error.isNotEmpty()) {
                                Toast.makeText(context, result.error, Toast.LENGTH_LONG)
                                    .show()
                            }
                        } else {
                            WebConsoleServer.stop()
                        }
                    },
                )
                if (consoleState.running) {
                    Text(
                        text = stringResource(R.string.devices_web_url, consoleState.url),
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    Text(
                        text = stringResource(
                            R.string.devices_web_pair_url,
                            consoleState.url + "pair",
                        ),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                } else if (consoleState.error.isNotEmpty()) {
                    Text(
                        text = consoleState.error,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.devices_web_warning),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }
    }

    ScaffoldPage(title = stringResource(R.string.devices_title), onBack = onBack) {
        if (section == "web") {
            item(key = "devices_web_first") { webSection() }
            item(key = "devices_pairing") { pairingSection() }
            item(key = "devices_list") { devicesSection() }
        } else {
            item(key = "devices_pairing") { pairingSection() }
            item(key = "devices_list") { devicesSection() }
            item(key = "devices_web") { webSection() }
        }
    }
}

private fun formatTime(ms: Long): String =
    if (ms <= 0L) {
        "—"
    } else {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
    }
