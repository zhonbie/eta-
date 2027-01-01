package io.github.mangi.eta.ui.screens.hive

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.icons.CouiIcons
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.devicepair.PairedDeviceManager
import io.github.mangi.eta.agent.hive.HIVE_LOCAL_SEAT_ID
import io.github.mangi.eta.agent.hive.HiveAgentKind
import io.github.mangi.eta.agent.hive.HiveApproval
import io.github.mangi.eta.agent.hive.HiveApprovalReason
import io.github.mangi.eta.agent.hive.HiveApprovalStatus
import io.github.mangi.eta.agent.hive.HiveManager
import io.github.mangi.eta.agent.hive.HiveMember
import io.github.mangi.eta.agent.hive.HiveMode
import io.github.mangi.eta.agent.hive.HiveSeatConfig
import io.github.mangi.eta.agent.hive.HiveSeatPermission
import io.github.mangi.eta.agent.hive.HiveSeatSelection
import io.github.mangi.eta.agent.hive.HiveSubtaskStatus
import io.github.mangi.eta.agent.hive.HiveTask
import io.github.mangi.eta.agent.hive.HiveTaskStatus
import io.github.mangi.eta.agent.hive.hiveAgentKindLabel
import io.github.mangi.eta.agent.hive.hiveMemberCount
import io.github.mangi.eta.agent.ssh.SshHost
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.data.model.Settings
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.screens.ssh.SshConnectionManager
import io.github.mangi.eta.ui.screens.ssh.SshHostConnectionState
import io.github.mangi.eta.ui.screens.ssh.sshStatusText
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val HiveAccent = Color(0xFF4160B8)

private enum class HiveSheet { NONE, GROUP, ADD_MEMBER }

/**
 * 蜂巢主页（clean-room 自研界面）：浅蓝紫六边形蜂巢格 + 本机/云机节点分组，
 * 点节点放大并弹出底部卡片（成员列表、各自权限、输入框、新对话）；
 * 「拉一个群」与「添加成员」为底部 sheet。功能接现有蜂巢调度：
 * 开始后经 [HiveManager.dispatch] 真实分发（分工/各想各的、审批队列、任务板），
 * 云机状态来自 SSH 连接状态，配对入口进现有配对与设备页。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HiveScreen(
    onBack: () -> Unit,
    onManageHosts: () -> Unit,
    onOpenDevices: () -> Unit = {},
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        SshConnectionManager.initialize(context)
        HiveManager.initialize(context)
        PairedDeviceManager.initialize(context)
    }
    val connectionStates by SshConnectionManager.states.collectAsState()
    val hostsVersion by SshConnectionManager.hostsVersion.collectAsState()
    val tasks by HiveManager.tasks.collectAsState()
    val approvals by HiveManager.approvals.collectAsState()
    val seatConfigs by HiveManager.seatConfigs.collectAsState()
    val members by HiveManager.members.collectAsState()
    val pairedDevices by PairedDeviceManager.devices.collectAsState()
    val providers by remember { ProviderRepository.providersFlow() }
        .collectAsState(initial = emptyList())
    val settings by remember { ProviderRepository.settingsFlow() }
        .collectAsState(initial = Settings())

    var hosts by remember { mutableStateOf<List<SshHost>>(emptyList()) }
    LaunchedEffect(hostsVersion) {
        hosts = withContext(Dispatchers.IO) {
            runCatching { SshHostStore(context).list() }.getOrDefault(emptyList())
        }
    }

    fun configOf(seatId: String): HiveSeatConfig =
        seatConfigs.firstOrNull { it.seatId == seatId } ?: HiveSeatConfig(seatId)

    fun isJoined(host: SshHost): Boolean = host.autoJoinHive || configOf(host.id).joined

    fun seatName(seatId: String): String =
        if (seatId == HIVE_LOCAL_SEAT_ID) {
            context.getString(R.string.hive_local_seat)
        } else {
            hosts.firstOrNull { it.id == seatId }?.name
                ?: context.getString(R.string.hive_cloud_seat)
        }

    val listState = rememberLazyListState()
    var expandedTaskId by remember { mutableStateOf<String?>(null) }
    var nodeSeatId by remember { mutableStateOf<String?>(null) }
    var nodeMemberId by remember { mutableStateOf<String?>(null) }
    var nodeInput by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf(HiveSheet.NONE) }
    var addReturnToGroup by remember { mutableStateOf(false) }
    var addSeatId by remember { mutableStateOf(HIVE_LOCAL_SEAT_ID) }
    var addKind by remember { mutableStateOf(HiveAgentKind.CODEX) }

    // 拉群 sheet 状态。
    var goal by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(HiveMode.ROOM) }
    var checkedMemberIds by remember { mutableStateOf<Set<String>?>(null) }
    var leaderId by remember { mutableStateOf<String?>(null) }
    var folder by remember { mutableStateOf("") }

    val eligibleMembers = members.filter { configOf(it.seatId).interop }
    val effectiveChecked = (checkedMemberIds ?: eligibleMembers.map { it.id }.toSet())
        .intersect(eligibleMembers.map { it.id }.toSet())
    val checkedMembers = eligibleMembers.filter { it.id in effectiveChecked }
    val effectiveLeaderId = leaderId?.takeIf { it in effectiveChecked }
        ?: checkedMembers.firstOrNull()?.id

    val pendingApprovals = approvals.filter { it.status == HiveApprovalStatus.PENDING }

    fun toast(resId: Int) {
        Toast.makeText(context, context.getString(resId), Toast.LENGTH_SHORT).show()
    }

    ScaffoldPage(
        title = stringResource(R.string.hive_title),
        onBack = onBack,
        listState = listState,
        actions = {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onManageHosts),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "+", fontSize = 26.sp)
            }
        },
    ) {
        item(key = "hive_hero") {
            HiveHero(
                hosts = hosts,
                members = members,
                connectionStates = connectionStates,
                selectedSeatId = nodeSeatId,
                onNodeClick = { seatId, memberId ->
                    nodeSeatId = seatId
                    nodeMemberId = memberId
                    nodeInput = ""
                },
                onManageHosts = onManageHosts,
            )
        }

        if (tasks.isEmpty() && pendingApprovals.isEmpty()) {
            item(key = "hive_empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "还没有一起做过事",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "拉几个 Agent 进一个群，说说想做成什么，它们自己分工。",
                        fontSize = 15.sp,
                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    HivePrimaryButton(
                        text = stringResource(R.string.hive_group_title),
                        enabled = true,
                        onClick = { sheet = HiveSheet.GROUP },
                    )
                }
            }
        } else {
            item(key = "hive_group_entry") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    HivePrimaryButton(
                        text = stringResource(R.string.hive_group_title),
                        enabled = true,
                        onClick = { sheet = HiveSheet.GROUP },
                    )
                }
            }
        }

        if (pendingApprovals.isNotEmpty()) {
            item(key = "hive_approvals_title") {
                SmallTitle(
                    stringResource(R.string.hive_approvals_title, pendingApprovals.size),
                )
            }
            pendingApprovals.forEach { approval ->
                item(key = "hive_approval_" + approval.id) {
                    ApprovalCard(approval)
                }
            }
        }

        if (tasks.isNotEmpty()) {
            item(key = "hive_board_title") {
                SmallTitle(stringResource(R.string.hive_board_title))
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

    // ---- 节点底部卡片（本机 / 云机） ----
    val nodeSeat = nodeSeatId
    GlassBottomSheet(
        show = nodeSeat != null,
        backdrop = currentGlassOverlayBackdrop(),
        progressiveBlur = LocalAppearanceSettings.current.progressiveBlurEnabled,
        title = nodeSeat?.let { seatName(it) } ?: "",
        onDismissRequest = { nodeSeatId = null },
    ) { innerPadding ->
        if (nodeSeat != null) {
            val host = hosts.firstOrNull { it.id == nodeSeat }
            val seatMembers = members.filter { it.seatId == nodeSeat }
            val selectedMember = seatMembers.firstOrNull { it.id == nodeMemberId }
                ?: seatMembers.firstOrNull()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(innerPadding)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom),
                    )
                    .heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (host == null) {
                    Text(
                        text = "你 · " + stringResource(R.string.hive_online) + " · " +
                            stringResource(R.string.hive_local_summary),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                    )
                } else {
                    val state = connectionStates[host.id] ?: SshHostConnectionState()
                    Text(
                        text = host.id.take(8) + " · " + sshStatusText(state) +
                            (state.latencyMs?.let { " · ${it}ms" } ?: "") +
                            " · " + host.target,
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                    )
                }

                if (seatMembers.isEmpty()) {
                    listOf(HiveAgentKind.CODEX, HiveAgentKind.DSH).forEach { kind ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            HiveMemberBadge(kind = kind, size = 40)
                            Text(
                                text = hiveAgentKindLabel(kind),
                                fontSize = 16.sp,
                                modifier = Modifier.weight(1f),
                            )
                            ChoiceChip(
                                text = stringResource(R.string.hive_add_member),
                                selected = false,
                                onClick = {
                                    addSeatId = nodeSeat
                                    addKind = kind
                                    addReturnToGroup = false
                                    nodeSeatId = null
                                    sheet = HiveSheet.ADD_MEMBER
                                },
                            )
                        }
                    }
                } else {
                    seatMembers.forEach { member ->
                        HiveMemberRow(
                            member = member,
                            selected = member.id == selectedMember?.id,
                            onSelect = { nodeMemberId = member.id },
                            onPermission = { permission ->
                                HiveManager.updateMemberPermission(member.id, permission)
                            },
                            onRemove = { HiveManager.removeMember(member.id) },
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                addSeatId = nodeSeat
                                addReturnToGroup = false
                                nodeSeatId = null
                                sheet = HiveSheet.ADD_MEMBER
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(text = "+", fontSize = 20.sp, color = HiveAccent)
                        Text(
                            text = stringResource(R.string.hive_add_member),
                            fontSize = 15.sp,
                            color = HiveAccent,
                        )
                    }
                }

                if (host != null) {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            BasicComponent(
                                title = stringResource(R.string.hive_pair_as_node),
                                summary = stringResource(R.string.hive_pair_as_node_summary) +
                                    " · 已配对 " + pairedDevices.count { !it.revoked } + " 台",
                                onClick = {
                                    nodeSeatId = null
                                    onOpenDevices()
                                },
                            )
                            SwitchPreference(
                                title = stringResource(R.string.hive_interop),
                                summary = stringResource(R.string.hive_interop_summary),
                                checked = configOf(host.id).interop,
                                onCheckedChange = { enabled ->
                                    HiveManager.updateSeatConfig(
                                        configOf(host.id).copy(interop = enabled),
                                    )
                                },
                            )
                            if (isJoined(host) && !host.autoJoinHive) {
                                BasicComponent(
                                    title = stringResource(R.string.hive_leave),
                                    onClick = {
                                        HiveManager.updateSeatConfig(
                                            configOf(host.id).copy(joined = false),
                                        )
                                    },
                                )
                            } else if (!isJoined(host)) {
                                BasicComponent(
                                    title = stringResource(R.string.hive_seat_pull_in),
                                    onClick = {
                                        HiveManager.updateSeatConfig(
                                            configOf(host.id).copy(joined = true),
                                        )
                                    },
                                )
                            }
                            BasicComponent(
                                title = stringResource(R.string.ssh_manage_remote_hosts),
                                onClick = {
                                    nodeSeatId = null
                                    onManageHosts()
                                },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Spacer(modifier = Modifier.weight(1f))
                    ChoiceChip(
                        text = stringResource(R.string.hive_new_conversation),
                        selected = false,
                        onClick = {
                            // 每条分发都是独立任务；新对话即清空草稿、不带上一条。
                            nodeInput = ""
                        },
                    )
                }
                SettingsTextField(
                    label = stringResource(
                        R.string.hive_say_to,
                        selectedMember?.nickname ?: seatName(nodeSeat),
                    ),
                    value = nodeInput,
                    singleLine = false,
                    inputTransformation = null,
                    onChange = { nodeInput = it },
                )
                HivePrimaryButton(
                    text = stringResource(R.string.hive_send),
                    enabled = nodeInput.isNotBlank(),
                    fillWidth = true,
                    onClick = {
                        val selection = if (selectedMember != null) {
                            HiveSeatSelection(
                                seatId = selectedMember.seatId,
                                seatName = selectedMember.nickname +
                                    " · " + seatName(selectedMember.seatId),
                                permission = selectedMember.permission,
                            )
                        } else {
                            HiveSeatSelection(
                                seatId = nodeSeat,
                                seatName = seatName(nodeSeat),
                                permission = configOf(nodeSeat).permission,
                            )
                        }
                        val taskId = HiveManager.dispatch(
                            title = "",
                            mode = HiveMode.INDEPENDENT,
                            commandsText = nodeInput,
                            seats = listOf(selection),
                        )
                        if (taskId != null) {
                            nodeInput = ""
                            expandedTaskId = taskId
                            nodeSeatId = null
                            toast(R.string.hive_dispatched)
                        } else {
                            toast(R.string.hive_dispatch_empty)
                        }
                    },
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    // ---- 拉一个群 sheet ----
    GlassBottomSheet(
        show = sheet == HiveSheet.GROUP,
        backdrop = currentGlassOverlayBackdrop(),
        progressiveBlur = LocalAppearanceSettings.current.progressiveBlurEnabled,
        title = stringResource(R.string.hive_group_title),
        onDismissRequest = { sheet = HiveSheet.NONE },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(innerPadding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .heightIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsTextField(
                label = stringResource(R.string.hive_group_goal_label),
                value = goal,
                singleLine = false,
                inputTransformation = null,
                onChange = { goal = it },
            )
            Text(
                text = stringResource(R.string.hive_group_how),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HiveModeCard(
                    title = stringResource(R.string.hive_mode_room_card),
                    summary = stringResource(R.string.hive_mode_room_card_summary),
                    selected = mode == HiveMode.ROOM,
                    split = true,
                    modifier = Modifier.weight(1f),
                    onClick = { mode = HiveMode.ROOM },
                )
                HiveModeCard(
                    title = stringResource(R.string.hive_mode_independent_card),
                    summary = stringResource(R.string.hive_mode_independent_card_summary),
                    selected = mode == HiveMode.INDEPENDENT,
                    split = false,
                    modifier = Modifier.weight(1f),
                    onClick = { mode = HiveMode.INDEPENDENT },
                )
            }
            Text(
                text = stringResource(R.string.hive_group_who),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            if (members.isEmpty()) {
                Text(
                    text = stringResource(R.string.hive_group_no_members),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                )
            }
            val seatOrder = listOf(HIVE_LOCAL_SEAT_ID) + hosts.map { it.id }
            seatOrder.forEach { seatId ->
                val seatMembers = members.filter { it.seatId == seatId }
                if (seatMembers.isEmpty()) return@forEach
                val interop = configOf(seatId).interop
                Text(
                    text = (if (seatId == HIVE_LOCAL_SEAT_ID) {
                        stringResource(R.string.hive_local_seat)
                    } else {
                        stringResource(R.string.hive_cloud_seat) + " · " + seatName(seatId)
                    }) + if (!interop) "（互通已关，群分发跳过）" else "",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                )
                seatMembers.forEach { member ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (interop) 1f else 0.45f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val checked = member.id in effectiveChecked
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(HexagonShape)
                                .background(
                                    if (checked) {
                                        HiveAccent
                                    } else {
                                        Color(0xFFE4E7F2)
                                    },
                                )
                                .clickable(enabled = interop) {
                                    checkedMemberIds = if (checked) {
                                        effectiveChecked - member.id
                                    } else {
                                        effectiveChecked + member.id
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (checked) {
                                Text(text = "✓", color = Color.White, fontSize = 15.sp)
                            }
                        }
                        HiveMemberBadge(kind = member.kind, size = 34)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = member.nickname, fontSize = 15.sp, maxLines = 1)
                            if (member.modelName.isNotBlank()) {
                                Text(
                                    text = member.modelName,
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        ChoiceChip(
                            text = stringResource(
                                if (member.permission == HiveSeatPermission.EXECUTE) {
                                    R.string.hive_permission_all
                                } else {
                                    R.string.hive_permission_ask_each
                                },
                            ),
                            selected = member.permission == HiveSeatPermission.EXECUTE,
                            onClick = {
                                HiveManager.updateMemberPermission(
                                    member.id,
                                    if (member.permission == HiveSeatPermission.EXECUTE) {
                                        HiveSeatPermission.ASK_EACH
                                    } else {
                                        HiveSeatPermission.EXECUTE
                                    },
                                )
                            },
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        addReturnToGroup = true
                        sheet = HiveSheet.ADD_MEMBER
                    }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = "+", fontSize = 20.sp, color = HiveAccent)
                Text(
                    text = stringResource(R.string.hive_add_member),
                    fontSize = 15.sp,
                    color = HiveAccent,
                )
            }
            Text(
                text = stringResource(R.string.hive_group_leader),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                checkedMembers.forEach { member ->
                    ChoiceChip(
                        text = hiveAgentKindLabel(member.kind) + " · " + member.nickname,
                        selected = member.id == effectiveLeaderId,
                        onClick = { leaderId = member.id },
                    )
                }
            }
            SettingsTextField(
                label = stringResource(R.string.hive_group_folder) + "（" +
                    stringResource(R.string.hive_group_folder_home) + "）",
                value = folder,
                inputTransformation = null,
                onChange = { folder = it },
            )
            Text(
                text = stringResource(R.string.hive_group_note),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceSecondary,
            )
            HivePrimaryButton(
                text = stringResource(R.string.hive_group_start),
                enabled = goal.isNotBlank() && checkedMembers.isNotEmpty(),
                fillWidth = true,
                onClick = {
                    val ordered = checkedMembers.sortedByDescending {
                        it.id == effectiveLeaderId
                    }
                    val seats = ordered.map { member ->
                        HiveSeatSelection(
                            seatId = member.seatId,
                            seatName = member.nickname + " · " + seatName(member.seatId),
                            permission = member.permission,
                        )
                    }
                    val commands = hiveApplyFolder(goal, folder, mode)
                    val taskId = HiveManager.dispatch(
                        title = "",
                        mode = mode,
                        commandsText = commands,
                        seats = seats,
                    )
                    if (taskId != null) {
                        goal = ""
                        expandedTaskId = taskId
                        sheet = HiveSheet.NONE
                        toast(R.string.hive_dispatched)
                    } else {
                        toast(R.string.hive_dispatch_empty)
                    }
                },
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    // ---- 添加成员 sheet ----
    GlassBottomSheet(
        show = sheet == HiveSheet.ADD_MEMBER,
        backdrop = currentGlassOverlayBackdrop(),
        progressiveBlur = LocalAppearanceSettings.current.progressiveBlurEnabled,
        title = stringResource(R.string.hive_add_member_title),
        onDismissRequest = {
            sheet = if (addReturnToGroup) HiveSheet.GROUP else HiveSheet.NONE
        },
    ) { innerPadding ->
        var nickname by remember(sheet, addSeatId, addKind) { mutableStateOf("") }
        var selectedModelId by remember(sheet) { mutableStateOf("") }
        val modelOptions = remember(providers) {
            providers.flatMap { provider ->
                provider.models.filter { it.isEnabled }
                    .map { model -> provider.name to model }
            }.distinctBy { it.second.modelId }.take(40)
        }
        val defaultModelName = modelOptions.firstOrNull {
            it.second.id == settings.selectedModelId
        }?.second?.displayName ?: ""
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(innerPadding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .heightIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.hive_member_seat),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChoiceChip(
                    text = stringResource(R.string.hive_local_seat),
                    selected = addSeatId == HIVE_LOCAL_SEAT_ID,
                    onClick = { addSeatId = HIVE_LOCAL_SEAT_ID },
                )
                hosts.forEach { host ->
                    ChoiceChip(
                        text = stringResource(R.string.hive_cloud_seat) + " · " + host.name,
                        selected = addSeatId == host.id,
                        onClick = { addSeatId = host.id },
                    )
                }
            }
            if (hosts.isEmpty()) {
                BasicComponent(
                    title = stringResource(R.string.hive_no_hosts),
                    summary = stringResource(R.string.hive_no_hosts_summary),
                    onClick = {
                        sheet = HiveSheet.NONE
                        onManageHosts()
                    },
                )
            }
            Text(
                text = stringResource(R.string.hive_pick_agent),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(R.string.hive_pick_agent_summary),
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceSecondary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(HiveAgentKind.CODEX, HiveAgentKind.DSH).forEach { kind ->
                    ChoiceChip(
                        text = hiveAgentKindLabel(kind) + " ×" +
                            hiveMemberCount(members, addSeatId, kind),
                        selected = addKind == kind,
                        onClick = { addKind = kind },
                    )
                }
            }
            SettingsTextField(
                label = stringResource(R.string.hive_member_nickname) + "（" +
                    stringResource(R.string.hive_member_nickname_hint) + "）",
                value = nickname,
                inputTransformation = null,
                onChange = { nickname = it },
            )
            Text(
                text = stringResource(R.string.hive_model),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            val cards = listOf<Pair<String, String>>(
                "" to stringResource(R.string.hive_model_default),
            ) + modelOptions.map { it.second.modelId to it.second.displayName }
            cards.chunked(2).forEach { rowCards ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowCards.forEach { (modelId, displayName) ->
                        val selected = selectedModelId == modelId
                        val subtitle = when {
                            modelId.isEmpty() -> defaultModelName
                            else -> modelId
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    if (selected) Color(0xFFE3E9FA) else Color(0xFFF4F5FA),
                                )
                                .border(
                                    width = if (selected) 1.5.dp else 0.5.dp,
                                    color = if (selected) HiveAccent else Color(0xFFD8DCEA),
                                    shape = RoundedCornerShape(20.dp),
                                )
                                .clickable { selectedModelId = modelId }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = displayName,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) {
                                                    HiveAccent
                                                } else {
                                                    Color.Transparent
                                                },
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = if (selected) {
                                                    HiveAccent
                                                } else {
                                                    Color(0xFFC4C9DC)
                                                },
                                                shape = CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Text(
                                                text = "✓",
                                                color = Color.White,
                                                fontSize = 13.sp,
                                            )
                                        }
                                    }
                                }
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    if (rowCards.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
            Text(
                text = stringResource(R.string.hive_member_model_note),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceSecondary,
            )
            HivePrimaryButton(
                text = stringResource(R.string.hive_add_member),
                enabled = true,
                fillWidth = true,
                onClick = {
                    val modelName = if (selectedModelId.isEmpty()) {
                        defaultModelName
                    } else {
                        modelOptions.firstOrNull { it.second.modelId == selectedModelId }
                            ?.second?.displayName ?: selectedModelId
                    }
                    val member = HiveManager.addMember(
                        seatId = addSeatId,
                        kind = addKind,
                        nickname = nickname,
                        modelId = selectedModelId,
                        modelName = modelName,
                    )
                    // 给云机加成员即把该主机加入蜂巢（持久化）。
                    if (addSeatId != HIVE_LOCAL_SEAT_ID &&
                        !configOf(addSeatId).joined
                    ) {
                        HiveManager.updateSeatConfig(
                            configOf(addSeatId).copy(joined = true),
                        )
                    }
                    if (addReturnToGroup) {
                        checkedMemberIds = effectiveChecked + member.id
                        sheet = HiveSheet.GROUP
                    } else {
                        sheet = HiveSheet.NONE
                    }
                    toast(R.string.hive_add_member)
                },
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/** 文件夹真实生效：分工逐行 cd，各想各的整段在子 shell 里 cd 后执行。 */
private fun hiveApplyFolder(goal: String, folder: String, mode: HiveMode): String {
    val dir = folder.trim()
    if (dir.isEmpty()) return goal
    val quoted = "'" + dir.replace("'", "'\\''") + "'"
    return when (mode) {
        HiveMode.ROOM -> goal.lineSequence()
            .map { line ->
                if (line.isBlank()) line else "cd $quoted && " + line.trim()
            }
            .joinToString("\n")
        HiveMode.INDEPENDENT -> "cd $quoted && (\n" + goal.trim() + "\n)"
    }
}

@Composable
private fun HivePrimaryButton(
    text: String,
    enabled: Boolean,
    fillWidth: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .clip(RoundedCornerShape(50))
            .background(if (enabled) HiveAccent else Color(0xFFD5D9E6))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 34.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) Color.White else Color(0xFF8A90A6),
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** 成员行：徽标 + 昵称/模型 + 权限选择（全部放行/每次询问/只读）+ 移除。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HiveMemberRow(
    member: HiveMember,
    selected: Boolean,
    onSelect: () -> Unit,
    onPermission: (HiveSeatPermission) -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Color(0xFFE9EDFA) else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HiveMemberBadge(kind = member.kind, size = 40)
            Column(modifier = Modifier.weight(1f)) {
                Text(text = member.nickname, fontSize = 16.sp, maxLines = 1)
                Text(
                    text = hiveAgentKindLabel(member.kind) +
                        if (member.modelName.isNotBlank()) " · " + member.modelName else "",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "✕", fontSize = 15.sp, color = Color(0xFF9AA1B8))
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoiceChip(
                text = "⚠ " + stringResource(R.string.hive_permission_all),
                selected = member.permission == HiveSeatPermission.EXECUTE,
                onClick = { onPermission(HiveSeatPermission.EXECUTE) },
            )
            ChoiceChip(
                text = stringResource(R.string.hive_permission_ask_each),
                selected = member.permission == HiveSeatPermission.ASK_EACH,
                onClick = { onPermission(HiveSeatPermission.ASK_EACH) },
            )
            ChoiceChip(
                text = stringResource(R.string.hive_permission_read_only),
                selected = member.permission == HiveSeatPermission.READ_ONLY,
                onClick = { onPermission(HiveSeatPermission.READ_ONLY) },
            )
        }
    }
}

/** 怎么做二选一卡片（分工做 / 各想各的），带六边形示意。 */
@Composable
private fun HiveModeCard(
    title: String,
    summary: String,
    selected: Boolean,
    split: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(if (selected) Color(0xFFE0E7FA) else Color(0xFFEFF1F8))
            .border(
                width = if (selected) 1.5.dp else 0.5.dp,
                color = if (selected) HiveAccent else Color(0xFFD8DCEA),
                shape = RoundedCornerShape(22.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (split) {
                HiveMiniHex(color = Color(0xFFC9D4F2))
                Text(text = "→", fontSize = 14.sp, color = HiveAccent)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    HiveMiniHex(color = Color(0xFFF2C66D), size = 16)
                    HiveMiniHex(color = Color(0xFFF2C66D), size = 16)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    HiveMiniHex(color = Color(0xFFB9C4E8), size = 16)
                    HiveMiniHex(color = Color(0xFFB9C4E8), size = 16)
                }
                Text(text = "→", fontSize = 14.sp, color = HiveAccent)
                HiveMiniHex(color = Color(0xFFC9D4F2))
            }
        }
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) HiveAccent else MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = summary,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
        )
    }
}

@Composable
private fun HiveMiniHex(color: Color, size: Int = 26) {
    Box(
        modifier = Modifier
            .size(width = size.dp, height = (size * 1.15f).dp)
            .clip(HexagonShape)
            .background(color),
    )
}

/** 成员徽标：六边形底 + 种类字标（自研字标，不用第三方吉祥物资产）。 */
@Composable
private fun HiveMemberBadge(kind: HiveAgentKind, size: Int) {
    Box(
        modifier = Modifier
            .size(width = size.dp, height = (size * 1.15f).dp)
            .clip(HexagonShape)
            .background(Color(0xFFE6EBFA)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (kind == HiveAgentKind.CODEX) ">_" else "D",
            fontSize = (size * 0.42f).sp,
            fontWeight = FontWeight.Bold,
            color = HiveAccent,
        )
    }
}

/** 尖顶六边形，蜂巢节点与背景格共用。 */
private object HexagonShape : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = Path().apply {
            val w = size.width
            val h = size.height
            moveTo(w * 0.5f, 0f)
            lineTo(w, h * 0.25f)
            lineTo(w, h * 0.75f)
            lineTo(w * 0.5f, h)
            lineTo(0f, h * 0.75f)
            lineTo(0f, h * 0.25f)
            close()
        }
        return Outline.Generic(path)
    }
}

/**
 * 蜂巢头图：浅蓝紫底 + 六边形格纹；本机节点在上、云机节点在下，
 * 成员以小六边形排在所属设备旁。点节点放大（其余变淡）并弹底部卡片。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HiveHero(
    hosts: List<SshHost>,
    members: List<HiveMember>,
    connectionStates: Map<String, SshHostConnectionState>,
    selectedSeatId: String?,
    onNodeClick: (String, String?) -> Unit,
    onManageHosts: () -> Unit,
) {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val gradient = if (isDark) {
        listOf(Color(0xFF4A5AA8), Color(0xFF42539E), Color(0xFF394A8E))
    } else {
        listOf(Color(0xFFD9E4FB), Color(0xFFE4E1F7), Color(0xFFF0EEF9))
    }
    val labelColor = if (isDark) Color(0xFFDCE2FF) else Color(0xFF4A5170)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(gradient)),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val radius = size.width / 8.5f
            val hexWidth = sqrt(3f) * radius
            val vertStep = radius * 1.5f
            val fill = if (isDark) {
                Color.White.copy(alpha = 0.05f)
            } else {
                Color.White.copy(alpha = 0.20f)
            }
            val stroke = if (isDark) {
                Color.White.copy(alpha = 0.14f)
            } else {
                Color.White.copy(alpha = 0.60f)
            }
            var row = 0
            var centerY = radius * 0.4f
            while (centerY < size.height + radius) {
                val offsetX = if (row % 2 == 0) 0f else hexWidth / 2f
                var centerX = offsetX - hexWidth / 2f
                while (centerX < size.width + hexWidth) {
                    val path = Path().apply {
                        for (corner in 0..5) {
                            val angle = Math.toRadians(60.0 * corner - 90.0)
                            val x = centerX + radius * kotlin.math.cos(angle).toFloat()
                            val y = centerY + radius * kotlin.math.sin(angle).toFloat()
                            if (corner == 0) moveTo(x, y) else lineTo(x, y)
                        }
                        close()
                    }
                    drawPath(path = path, color = fill)
                    drawPath(path = path, color = stroke, style = Stroke(width = 1.5f))
                    centerX += hexWidth
                }
                centerY += vertStep
                row++
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "${hosts.size + 1} 台设备 · ${members.size} 个成员",
                fontSize = 14.sp,
                color = labelColor,
            )
            HiveSeatNodes(
                seatId = HIVE_LOCAL_SEAT_ID,
                icon = CouiIcons.Filled.UserCircle,
                members = members.filter { it.seatId == HIVE_LOCAL_SEAT_ID },
                selected = selectedSeatId == HIVE_LOCAL_SEAT_ID,
                dimmed = selectedSeatId != null &&
                    selectedSeatId != HIVE_LOCAL_SEAT_ID,
                isDark = isDark,
                onNodeClick = onNodeClick,
            )
            Text(
                text = stringResource(R.string.hive_local_seat),
                fontSize = 14.sp,
                color = labelColor,
            )
            if (hosts.isEmpty()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    HiveNode(
                        icon = null,
                        isDark = isDark,
                        ghost = true,
                        onClick = onManageHosts,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.hive_cloud_seat) + " · 未添加",
                        fontSize = 14.sp,
                        color = labelColor,
                    )
                }
            } else {
                hosts.take(3).forEach { host ->
                    val state = connectionStates[host.id] ?: SshHostConnectionState()
                    HiveSeatNodes(
                        seatId = host.id,
                        icon = CouiIcons.Filled.CloudLink,
                        members = members.filter { it.seatId == host.id },
                        selected = selectedSeatId == host.id,
                        dimmed = selectedSeatId != null && selectedSeatId != host.id,
                        isDark = isDark,
                        onNodeClick = onNodeClick,
                    )
                    Text(
                        text = stringResource(R.string.hive_cloud_seat) + " · " +
                            host.name + " · " + sshStatusText(state),
                        fontSize = 14.sp,
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hosts.size > 3) {
                    Text(
                        text = "另有 ${hosts.size - 3} 台云机，点右上角 + 管理",
                        fontSize = 13.sp,
                        color = labelColor,
                    )
                }
            }
        }
    }
}

/** 一台设备的节点行：设备大节点 + 成员小节点，选中放大、其余变淡。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HiveSeatNodes(
    seatId: String,
    icon: ImageVector,
    members: List<HiveMember>,
    selected: Boolean,
    dimmed: Boolean,
    isDark: Boolean,
    onNodeClick: (String, String?) -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.18f else 1f,
        animationSpec = tween(durationMillis = 260),
        label = "hive_node_scale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (dimmed) 0.55f else 1f,
        animationSpec = tween(durationMillis = 260),
        label = "hive_node_alpha",
    )
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(alpha),
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.scale(scale).padding(horizontal = 6.dp)) {
            HiveNode(
                icon = icon,
                isDark = isDark,
                onClick = { onNodeClick(seatId, null) },
            )
        }
        members.forEach { member ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 58.dp, height = 66.dp)
                        .clip(HexagonShape)
                        .background(
                            if (isDark) {
                                Color(0xFF39427A)
                            } else {
                                Color.White.copy(alpha = 0.92f)
                            },
                        )
                        .clickable { onNodeClick(seatId, member.id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (member.kind == HiveAgentKind.CODEX) ">_" else "D",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = HiveAccent,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = member.nickname,
                    fontSize = 12.sp,
                    color = if (isDark) Color(0xFFDCE2FF) else Color(0xFF4A5170),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(64.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun HiveNode(
    icon: ImageVector?,
    isDark: Boolean,
    ghost: Boolean = false,
    text: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val nodeColor = when {
        ghost && isDark -> Color.White.copy(alpha = 0.10f)
        ghost -> Color.White.copy(alpha = 0.45f)
        isDark -> Color(0xFF39427A)
        else -> Color.White.copy(alpha = 0.94f)
    }
    val iconTint = if (isDark) Color(0xFFDCE2FF) else Color(0xFF3B4A8F)
    Box(
        modifier = Modifier
            .size(width = 84.dp, height = 96.dp)
            .clip(HexagonShape)
            .background(nodeColor)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        when {
            icon != null -> Image(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(42.dp),
                colorFilter = ColorFilter.tint(iconTint),
            )
            text != null -> Text(
                text = text,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = iconTint,
            )
            else -> Text(
                text = "+",
                fontSize = 34.sp,
                color = iconTint,
            )
        }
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
                        HiveApprovalReason.READ_ONLY_SEAT ->
                            R.string.hive_approval_read_only
                        HiveApprovalReason.ASK_EACH -> R.string.hive_approval_ask_each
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
