package io.github.mangi.eta.ui.screens.hive

import android.widget.Toast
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.hive.HIVE_LOCAL_SEAT_ID
import io.github.mangi.eta.agent.hive.HiveApproval
import io.github.mangi.eta.agent.hive.HiveApprovalReason
import io.github.mangi.eta.agent.hive.HiveApprovalStatus
import io.github.mangi.eta.agent.hive.HiveManager
import io.github.mangi.eta.agent.hive.HiveMode
import io.github.mangi.eta.agent.hive.HiveSeatConfig
import io.github.mangi.eta.agent.hive.HiveSeatPermission
import io.github.mangi.eta.agent.hive.HiveSeatSelection
import io.github.mangi.eta.agent.hive.HiveSubtaskStatus
import io.github.mangi.eta.agent.hive.HiveTask
import io.github.mangi.eta.agent.hive.HiveTaskStatus
import io.github.mangi.eta.agent.ssh.SshHost
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.screens.ssh.SshConnectionManager
import io.github.mangi.eta.ui.screens.ssh.SshHostConnectionState
import io.github.mangi.eta.ui.screens.ssh.sshStatusText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text

/**
 * 蜂巢跨网页（卡片风）：Agent 列表（本机 + 各 SSH 主机，真实连接状态与
 * 当前在做什么）、拉几个一起做事（多选席位 + 每席位只读/可执行）、
 * 两种模式（房间分工/各想各的）、统一审批队列、任务板（状态/进度/
 * 结果汇总/失败报告，持久化）。手机直连各主机 ssh_exec 并行调度，
 * 不依赖官方中继；敏感命令默认进审批，批准才执行、拒绝标记失败。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HiveScreen(
    onBack: () -> Unit,
    onManageHosts: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        SshConnectionManager.initialize(context)
        HiveManager.initialize(context)
    }
    val connectionStates by SshConnectionManager.states.collectAsState()
    val hostsVersion by SshConnectionManager.hostsVersion.collectAsState()
    val tasks by HiveManager.tasks.collectAsState()
    val approvals by HiveManager.approvals.collectAsState()
    val seatConfigs by HiveManager.seatConfigs.collectAsState()

    var hosts by remember { mutableStateOf<List<SshHost>>(emptyList()) }
    LaunchedEffect(hostsVersion) {
        hosts = withContext(Dispatchers.IO) {
            runCatching { SshHostStore(context).list() }.getOrDefault(emptyList())
        }
    }

    fun configOf(seatId: String): HiveSeatConfig =
        seatConfigs.firstOrNull { it.seatId == seatId } ?: HiveSeatConfig(seatId)

    fun isJoined(host: SshHost): Boolean = host.autoJoinHive || configOf(host.id).joined

    // 选中席位：默认把已加入蜂巢的席位（含本机）都拉进来，可逐个取消。
    var selectedSeatIds by remember { mutableStateOf<Set<String>?>(null) }
    val joinedSeatIds = remember(hosts, seatConfigs) {
        buildSet {
            add(HIVE_LOCAL_SEAT_ID)
            hosts.filter { it.autoJoinHive || configOf(it.id).joined }.forEach { add(it.id) }
        }
    }
    val effectiveSelected = (selectedSeatIds ?: joinedSeatIds)
        .intersect(joinedSeatIds + HIVE_LOCAL_SEAT_ID)

    var mode by remember { mutableStateOf(HiveMode.ROOM) }
    var title by remember { mutableStateOf("") }
    var commands by remember { mutableStateOf("") }
    var expandedTaskId by remember { mutableStateOf<String?>(null) }

    val pendingApprovals = approvals.filter { it.status == HiveApprovalStatus.PENDING }
    val localName = stringResource(R.string.hive_local_seat)

    ScaffoldPage(title = stringResource(R.string.hive_title), onBack = onBack) {
        item(key = "hive_hint") {
            Text(
                text = stringResource(R.string.hive_hint),
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        item(key = "hive_agents_title") {
            SmallTitle(stringResource(R.string.hive_agents_title))
        }
        // 本机席位卡
        item(key = "hive_seat_local") {
            val config = configOf(HIVE_LOCAL_SEAT_ID)
            val activity = HiveManager.currentActivity(HIVE_LOCAL_SEAT_ID)
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    BasicComponent(
                        title = localName,
                        summary = stringResource(R.string.hive_local_summary) + " · " +
                            if (activity != null) {
                                stringResource(R.string.hive_busy, activity)
                            } else {
                                stringResource(R.string.hive_idle)
                            },
                    )
                    SeatControls(
                        selected = HIVE_LOCAL_SEAT_ID in effectiveSelected,
                        joined = true,
                        permission = config.permission,
                        onToggleSelected = {
                            selectedSeatIds = toggleSeat(effectiveSelected, HIVE_LOCAL_SEAT_ID)
                        },
                        onPermission = { permission ->
                            HiveManager.updateSeatConfig(config.copy(permission = permission))
                        },
                    )
                }
            }
        }
        if (hosts.isEmpty()) {
            item(key = "hive_no_hosts") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.hive_no_hosts),
                        summary = stringResource(R.string.hive_no_hosts_summary),
                        onClick = onManageHosts,
                    )
                }
            }
        }
        hosts.forEach { host ->
            item(key = "hive_seat_" + host.id) {
                val config = configOf(host.id)
                val joined = isJoined(host)
                val state = connectionStates[host.id] ?: SshHostConnectionState()
                val activity = HiveManager.currentActivity(host.id)
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        BasicComponent(
                            title = host.name + when {
                                host.autoJoinHive ->
                                    " · " + stringResource(R.string.hive_auto_joined)
                                joined -> " · " + stringResource(R.string.hive_joined)
                                else -> ""
                            },
                            summary = sshStatusText(state) + " · " + host.target +
                                (if (host.credentialPending) {
                                    " · " + stringResource(R.string.ssh_pending_credential)
                                } else {
                                    ""
                                }) + " · " +
                                if (activity != null) {
                                    stringResource(R.string.hive_busy, activity)
                                } else {
                                    stringResource(R.string.hive_idle)
                                },
                        )
                        SeatControls(
                            selected = host.id in effectiveSelected,
                            joined = joined,
                            permission = config.permission,
                            onToggleSelected = {
                                if (!joined) {
                                    // 拉进来即加入蜂巢（持久化），之后可随时移出。
                                    HiveManager.updateSeatConfig(config.copy(joined = true))
                                    selectedSeatIds = effectiveSelected + host.id
                                } else {
                                    selectedSeatIds = toggleSeat(effectiveSelected, host.id)
                                }
                            },
                            onPermission = { permission ->
                                HiveManager.updateSeatConfig(
                                    config.copy(permission = permission),
                                )
                            },
                        )
                        if (joined && !host.autoJoinHive) {
                            BasicComponent(
                                title = stringResource(R.string.hive_leave),
                                onClick = {
                                    HiveManager.updateSeatConfig(config.copy(joined = false))
                                    selectedSeatIds = effectiveSelected - host.id
                                },
                            )
                        }
                    }
                }
            }
        }

        item(key = "hive_dispatch_title") {
            SmallTitle(stringResource(R.string.hive_dispatch_title))
        }
        item(key = "hive_dispatch") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ChoiceChip(
                            text = stringResource(R.string.hive_mode_room),
                            selected = mode == HiveMode.ROOM,
                            onClick = { mode = HiveMode.ROOM },
                        )
                        ChoiceChip(
                            text = stringResource(R.string.hive_mode_independent),
                            selected = mode == HiveMode.INDEPENDENT,
                            onClick = { mode = HiveMode.INDEPENDENT },
                        )
                    }
                    Text(
                        text = stringResource(
                            if (mode == HiveMode.ROOM) {
                                R.string.hive_mode_room_summary
                            } else {
                                R.string.hive_mode_independent_summary
                            },
                        ),
                        fontSize = 12.sp,
                    )
                    SettingsTextField(
                        label = stringResource(R.string.hive_task_title_label),
                        value = title,
                        inputTransformation = null,
                        onChange = { title = it },
                    )
                    SettingsTextField(
                        label = stringResource(R.string.hive_commands_label),
                        value = commands,
                        singleLine = false,
                        inputTransformation = null,
                        onChange = { commands = it },
                    )
                    Text(
                        text = stringResource(R.string.hive_approval_note),
                        fontSize = 12.sp,
                    )
                    BasicComponent(
                        title = stringResource(
                            R.string.hive_dispatch_action,
                            effectiveSelected.size,
                        ),
                        onClick = {
                            val seats = buildList {
                                if (HIVE_LOCAL_SEAT_ID in effectiveSelected) {
                                    add(
                                        HiveSeatSelection(
                                            seatId = HIVE_LOCAL_SEAT_ID,
                                            seatName = localName,
                                            permission = configOf(HIVE_LOCAL_SEAT_ID).permission,
                                        ),
                                    )
                                }
                                hosts.filter { it.id in effectiveSelected }.forEach { host ->
                                    add(
                                        HiveSeatSelection(
                                            seatId = host.id,
                                            seatName = host.name,
                                            permission = configOf(host.id).permission,
                                        ),
                                    )
                                }
                            }
                            val taskId = HiveManager.dispatch(title, mode, commands, seats)
                            Toast.makeText(
                                context,
                                context.getString(
                                    if (taskId != null) {
                                        R.string.hive_dispatched
                                    } else {
                                        R.string.hive_dispatch_empty
                                    },
                                ),
                                Toast.LENGTH_SHORT,
                            ).show()
                            if (taskId != null) {
                                title = ""
                                commands = ""
                                expandedTaskId = taskId
                            }
                        },
                    )
                }
            }
        }

        item(key = "hive_approvals_title") {
            SmallTitle(
                stringResource(R.string.hive_approvals_title, pendingApprovals.size),
            )
        }
        if (pendingApprovals.isEmpty()) {
            item(key = "hive_approvals_empty") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.hive_approvals_empty),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
        pendingApprovals.forEach { approval ->
            item(key = "hive_approval_" + approval.id) {
                ApprovalCard(approval)
            }
        }

        item(key = "hive_board_title") {
            SmallTitle(stringResource(R.string.hive_board_title))
        }
        if (tasks.isEmpty()) {
            item(key = "hive_board_empty") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.hive_board_empty),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
        tasks.asReversed().forEach { task ->
            item(key = "hive_task_" + task.id) {
                TaskCard(
                    task = task,
                    expanded = expandedTaskId == task.id,
                    onToggle = {
                        expandedTaskId = if (expandedTaskId == task.id) null else task.id
                    },
                )
            }
        }
        if (tasks.any {
                it.status == HiveTaskStatus.DONE || it.status == HiveTaskStatus.FAILED
            }
        ) {
            item(key = "hive_clear") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.hive_clear_finished),
                        onClick = { HiveManager.clearFinished() },
                    )
                }
            }
        }
    }
}

private fun toggleSeat(selected: Set<String>, seatId: String): Set<String> =
    if (seatId in selected) selected - seatId else selected + seatId

/** 席位控件行：拉进来一起做（多选）+ 只读/可执行权限。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeatControls(
    selected: Boolean,
    joined: Boolean,
    permission: HiveSeatPermission,
    onToggleSelected: () -> Unit,
    onPermission: (HiveSeatPermission) -> Unit,
) {
    FlowRow(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ChoiceChip(
            text = stringResource(
                when {
                    selected -> R.string.hive_seat_selected
                    joined -> R.string.hive_seat_join_together
                    else -> R.string.hive_seat_pull_in
                },
            ),
            selected = selected,
            onClick = onToggleSelected,
        )
        ChoiceChip(
            text = stringResource(R.string.hive_permission_read_only),
            selected = permission == HiveSeatPermission.READ_ONLY,
            onClick = { onPermission(HiveSeatPermission.READ_ONLY) },
        )
        ChoiceChip(
            text = stringResource(R.string.hive_permission_execute),
            selected = permission == HiveSeatPermission.EXECUTE,
            onClick = { onPermission(HiveSeatPermission.EXECUTE) },
        )
    }
}

@Composable
private fun ApprovalCard(approval: HiveApproval) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            BasicComponent(
                title = approval.seatName + " · " + stringResource(
                    when (approval.reason) {
                        HiveApprovalReason.SENSITIVE -> R.string.hive_approval_sensitive
                        HiveApprovalReason.READ_ONLY_SEAT -> R.string.hive_approval_read_only
                    },
                ) + if (approval.sensitiveLabel.isNotEmpty()) {
                    "（" + approval.sensitiveLabel + "）"
                } else {
                    ""
                },
                summary = approval.command,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BasicComponent(
                    title = stringResource(R.string.hive_approve),
                    onClick = { HiveManager.approve(approval.id) },
                    modifier = Modifier.weight(1f),
                )
                BasicComponent(
                    title = stringResource(R.string.hive_reject),
                    onClick = { HiveManager.reject(approval.id) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun TaskCard(task: HiveTask, expanded: Boolean, onToggle: () -> Unit) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            BasicComponent(
                title = task.title,
                summary = stringResource(
                    when (task.mode) {
                        HiveMode.ROOM -> R.string.hive_mode_room
                        HiveMode.INDEPENDENT -> R.string.hive_mode_independent
                    },
                ) + " · " + hiveTaskStatusText(task.status) + " · " +
                    stringResource(
                        R.string.hive_progress,
                        task.finishedCount,
                        task.subtasks.size,
                        task.doneCount,
                        task.failedCount,
                    ),
                onClick = onToggle,
            )
            if (expanded) {
                task.subtasks.forEach { subtask ->
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = subtask.seatName + " · " +
                                hiveSubtaskStatusText(subtask.status) +
                                (subtask.exitCode?.let { " · exit $it" } ?: ""),
                            fontSize = 13.sp,
                        )
                        Text(text = "$ " + subtask.command, fontSize = 12.sp)
                        if (subtask.stdout.isNotBlank()) {
                            Text(text = subtask.stdout.trim(), fontSize = 12.sp)
                        }
                        if (subtask.stderr.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.hive_stderr_label) +
                                    subtask.stderr.trim(),
                                fontSize = 12.sp,
                            )
                        }
                        if (subtask.error.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.hive_failure_label) +
                                    subtask.error,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun hiveTaskStatusText(status: HiveTaskStatus): String = stringResource(
    when (status) {
        HiveTaskStatus.PENDING -> R.string.hive_status_pending
        HiveTaskStatus.RUNNING -> R.string.hive_status_running
        HiveTaskStatus.DONE -> R.string.hive_status_done
        HiveTaskStatus.FAILED -> R.string.hive_status_failed
    },
)

@Composable
private fun hiveSubtaskStatusText(status: HiveSubtaskStatus): String = stringResource(
    when (status) {
        HiveSubtaskStatus.PENDING -> R.string.hive_status_pending
        HiveSubtaskStatus.RUNNING -> R.string.hive_status_running
        HiveSubtaskStatus.WAITING_APPROVAL -> R.string.hive_status_waiting_approval
        HiveSubtaskStatus.DONE -> R.string.hive_status_done
        HiveSubtaskStatus.FAILED -> R.string.hive_status_failed
    },
)
