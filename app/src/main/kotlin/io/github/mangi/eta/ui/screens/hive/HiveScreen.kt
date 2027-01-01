package io.github.mangi.eta.ui.screens.hive

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 蜂巢：顶部六边形蜂巢格（浅蓝紫）+ 本机/云机节点；还没有任务时是
 * 「还没有一起做过事」空状态，点「拉一个群」展开席位选择与分发；
 * 有任务时任务板排在前面。席位/模式/审批/任务板功能与原来一致：
 * 手机直连各主机 ssh_exec 并行调度，敏感命令进审批队列。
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
    // 空状态点「拉一个群」后展开席位+分发；已有任务时直接展开并先显示任务板。
    var showComposer by remember { mutableStateOf(false) }
    val expanded = showComposer || tasks.isNotEmpty() || approvals.any {
        it.status == HiveApprovalStatus.PENDING
    }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val pendingApprovals = approvals.filter { it.status == HiveApprovalStatus.PENDING }
    val localName = stringResource(R.string.hive_local_seat)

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
                agentCount = joinedSeatIds.size,
                onManageHosts = onManageHosts,
            )
        }

        if (!expanded) {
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
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF4160B8))
                            .clickable {
                                showComposer = true
                                coroutineScope.launch {
                                    listState.animateScrollToItem(1)
                                }
                            }
                            .padding(horizontal = 34.dp, vertical = 13.dp),
                    ) {
                        Text(
                            text = "拉一个群",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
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

        if (expanded) {
            item(key = "hive_hint") {
                Text(
                    text = stringResource(R.string.hive_hint),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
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
        }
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
 * 蜂巢头图：浅蓝紫底 + 六边形格纹，本机节点在上、云机节点在下，
 * 顶部一行「N 台设备 · N 个 Agent」。深色模式用深蓝紫同构图。
 */
@Composable
private fun HiveHero(
    hosts: List<SshHost>,
    agentCount: Int,
    onManageHosts: () -> Unit,
) {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val gradient = if (isDark) {
        listOf(Color(0xFF2B3266), Color(0xFF232A55), Color(0xFF1B2148))
    } else {
        listOf(Color(0xFFD9E4FB), Color(0xFFE4E1F7), Color(0xFFF0EEF9))
    }
    val labelColor = if (isDark) Color(0xFFC6CDF2) else Color(0xFF4A5170)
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
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "${hosts.size + 1} 台设备 · $agentCount 个 Agent",
                fontSize = 14.sp,
                color = labelColor,
            )
            Spacer(modifier = Modifier.height(20.dp))
            HiveNode(
                icon = CouiIcons.Filled.UserCircle,
                isDark = isDark,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = "本机", fontSize = 14.sp, color = labelColor)
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (hosts.isEmpty()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HiveNode(
                            icon = null,
                            isDark = isDark,
                            ghost = true,
                            onClick = onManageHosts,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "云机 · 未添加", fontSize = 14.sp, color = labelColor)
                    }
                } else {
                    hosts.take(4).forEach { host ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            HiveNode(
                                icon = CouiIcons.Filled.CloudLink,
                                isDark = isDark,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = host.name,
                                fontSize = 13.sp,
                                color = labelColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (hosts.size > 4) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            HiveNode(icon = null, isDark = isDark, text = "+${hosts.size - 4}")
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(text = "云机", fontSize = 14.sp, color = labelColor)
                        }
                    }
                }
            }
            if (hosts.isNotEmpty() && hosts.size <= 4) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = "云机", fontSize = 14.sp, color = labelColor)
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
