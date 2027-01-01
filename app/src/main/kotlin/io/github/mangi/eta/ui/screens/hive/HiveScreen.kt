package io.github.mangi.eta.ui.screens.hive

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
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
import io.github.mangi.eta.agent.hive.hiveDefaultGroupSelection
import io.github.mangi.eta.agent.hive.hiveMemberCount
import io.github.mangi.eta.agent.ssh.SshHost
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.data.model.Settings
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.DefaultGradientBackground
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.screens.ssh.SshConnectionManager
import io.github.mangi.eta.ui.screens.ssh.SshHostConnectionState
import io.github.mangi.eta.ui.screens.ssh.sshStatusText
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    var collapsedSeats by remember { mutableStateOf<Set<String>>(emptySet()) }
    var folderEditing by remember { mutableStateOf(false) }
    var confirmRemoveMemberId by remember { mutableStateOf<String?>(null) }

    val eligibleMembers = members.filter { configOf(it.seatId).interop }
    val effectiveChecked = (checkedMemberIds ?: eligibleMembers.map { it.id }.toSet())
        .intersect(eligibleMembers.map { it.id }.toSet())
    val checkedMembers = eligibleMembers.filter { it.id in effectiveChecked }
    val effectiveLeaderId = leaderId?.takeIf { it in effectiveChecked }
        ?: checkedMembers.firstOrNull { it.kind == HiveAgentKind.CODEX }?.id
        ?: checkedMembers.firstOrNull()?.id

    val pendingApprovals = approvals.filter { it.status == HiveApprovalStatus.PENDING }

    fun toast(resId: Int) {
        Toast.makeText(context, context.getString(resId), Toast.LENGTH_SHORT).show()
    }

    val haptics = LocalHapticFeedback.current
    val isDarkTheme = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val runningSeatIds = tasks.flatMap { it.subtasks }
        .filter { it.status == HiveSubtaskStatus.RUNNING }
        .map { it.seatId }
        .toSet()

    // 拉群入口每次重置默认：可入群成员全勾、队长优先 Codex、分组展开。
    fun openGroup() {
        val selection = hiveDefaultGroupSelection(eligibleMembers)
        checkedMemberIds = selection.checkedMemberIds
        leaderId = selection.leaderId
        collapsedSeats = emptySet()
        confirmRemoveMemberId = null
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        sheet = HiveSheet.GROUP
    }

    // 实底：蜂巢页铺 DefaultGradientBackground，不透出对话背景图；
    // sheet backdrop 传 null，不采样下层玻璃。
    Box(modifier = Modifier.fillMaxSize()) {
    DefaultGradientBackground(
        isDark = isDarkTheme,
        modifier = Modifier.fillMaxSize(),
    )
    ScaffoldPage(
        title = stringResource(R.string.hive_title),
        onBack = onBack,
        listState = listState,
        compactTitle = true,
        actions = {
            // 右上角 + 与底部「拉一个群」同一入口：打开拉群 sheet（滑入动画）。
            val plusInteraction = remember { MutableInteractionSource() }
            val plusPressed by plusInteraction.collectIsPressedAsState()
            val plusScale by animateFloatAsState(
                targetValue = if (plusPressed) 0.88f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                label = "hive_plus_scale",
            )
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .scale(plusScale)
                    .shadow(elevation = 6.dp, shape = CircleShape)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.92f))
                    .clickable(
                        interactionSource = plusInteraction,
                        indication = null,
                        onClick = { openGroup() },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "+", fontSize = 26.sp, color = Color(0xFF2B3350))
            }
        },
    ) {
        item(key = "hive_hero") {
            HiveHero(
                hosts = hosts,
                members = members,
                connectionStates = connectionStates,
                selectedSeatId = nodeSeatId,
                selectedMemberId = nodeMemberId,
                runningSeatIds = runningSeatIds,
                modifier = Modifier.animateItem(),
                onNodeClick = { seatId, memberId ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    nodeSeatId = seatId
                    nodeMemberId = memberId
                    nodeInput = ""
                },
            )
        }

        if (tasks.isEmpty() && pendingApprovals.isEmpty()) {
            item(key = "hive_empty") {
                Column(
                    modifier = Modifier
                        .animateItem()
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 36.dp),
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
                        onClick = { openGroup() },
                    )
                }
            }
        } else {
            item(key = "hive_group_entry") {
                Box(
                    modifier = Modifier
                        .animateItem()
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    HivePrimaryButton(
                        text = stringResource(R.string.hive_group_title),
                        enabled = true,
                        onClick = { openGroup() },
                    )
                }
            }
        }

        if (pendingApprovals.isNotEmpty()) {
            item(key = "hive_approvals_title") {
                Box(modifier = Modifier.animateItem()) {
                    SmallTitle(
                        stringResource(R.string.hive_approvals_title, pendingApprovals.size),
                    )
                }
            }
            pendingApprovals.forEach { approval ->
                item(key = "hive_approval_" + approval.id) {
                    ApprovalCard(approval, modifier = Modifier.animateItem())
                }
            }
        }

        if (tasks.isNotEmpty()) {
            item(key = "hive_board_title") {
                Box(modifier = Modifier.animateItem()) {
                    SmallTitle(stringResource(R.string.hive_board_title))
                }
            }
            tasks.asReversed().forEach { task ->
                item(key = "hive_task_" + task.id) {
                    TaskCard(
                        modifier = Modifier.animateItem(),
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
                            .animateItem()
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

    // ---- 节点底部悬浮卡（照 dsh-Go 图一：悬浮圆角卡，不贴边、不遮挡上方节点）----
    AnimatedVisibility(
        visible = nodeSeatId != null,
        enter = slideInVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
        ) { it } + fadeIn(tween(220)),
        exit = slideOutVertically(tween(240)) { it } + fadeOut(tween(180)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 14.dp)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(bottom = 14.dp),
    ) {
        val nodeSeat = nodeSeatId ?: HIVE_LOCAL_SEAT_ID
        val host = hosts.firstOrNull { it.id == nodeSeat }
        val seatMembers = members.filter { it.seatId == nodeSeat }
        val selectedMember = seatMembers.firstOrNull { it.id == nodeMemberId }
            ?: seatMembers.firstOrNull()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 28.dp,
                    shape = RoundedCornerShape(28.dp),
                    ambientColor = Color(0xFF8FA3D9),
                    spotColor = Color(0xFF8FA3D9),
                )
                .clip(RoundedCornerShape(28.dp))
                .background(if (isDarkTheme) Color(0xFF232946) else Color.White)
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 切换节点/成员时内容丝滑横滑淡入（照视频）。
            AnimatedContent(
                targetState = nodeSeat + "|" + (selectedMember?.id ?: "seat"),
                transitionSpec = {
                    (slideInHorizontally(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    ) { it / 4 } + fadeIn(tween(240))) togetherWith
                        (slideOutHorizontally(tween(200)) { -it / 4 } + fadeOut(tween(160)))
                },
                label = "hive_node_card_switch",
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // 卡内小六边形图标（浅底蓝字标，照图一）。
                        Box(
                            modifier = Modifier
                                .size(width = 52.dp, height = 58.dp)
                                .clip(HexagonShape)
                                .background(
                                    if (isDarkTheme) {
                                        Color(0xFF39427A)
                                    } else {
                                        Color(0xFFEDF0FA)
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = when (selectedMember?.kind) {
                                    HiveAgentKind.CODEX -> ">_"
                                    HiveAgentKind.DSH -> "🐋"
                                    null -> if (host == null) "👤" else "☁"
                                },
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = HiveAccent,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedMember?.nickname
                                    ?: seatName(nodeSeat),
                                fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = seatName(nodeSeat) +
                                        (host?.let {
                                            " · " + sshStatusText(
                                                connectionStates[it.id]
                                                    ?: SshHostConnectionState(),
                                            )
                                        } ?: ""),
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                    maxLines = 1,
                                )
                                if (selectedMember != null) {
                                    HivePermissionPill(
                                        permission = selectedMember.permission,
                                        onClick = {
                                            val next = when (selectedMember.permission) {
                                                HiveSeatPermission.ASK_EACH ->
                                                    HiveSeatPermission.EXECUTE
                                                HiveSeatPermission.EXECUTE ->
                                                    HiveSeatPermission.READ_ONLY
                                                HiveSeatPermission.READ_ONLY ->
                                                    HiveSeatPermission.ASK_EACH
                                            }
                                            HiveManager.updateMemberPermission(
                                                selectedMember.id, next,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (isDarkTheme) {
                                        Color(0xFF39427A)
                                    } else {
                                        Color(0xFFE3E9FA)
                                    },
                                )
                                .clickable { nodeInput = "" }
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.hive_new_conversation),
                                fontSize = 14.sp,
                                color = HiveAccent,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { nodeSeatId = null },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = "✕", fontSize = 17.sp, color = Color(0xFF5A6178))
                        }
                    }
                    if (seatMembers.isEmpty()) {
                        listOf(HiveAgentKind.CODEX, HiveAgentKind.DSH).forEach { kind ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(
                                        if (isDarkTheme) {
                                            Color(0xFF2C3358)
                                        } else {
                                            Color(0xFFF4F6FC)
                                        },
                                    )
                                    .clickable {
                                        addSeatId = nodeSeat
                                        addKind = kind
                                        addReturnToGroup = false
                                        nodeSeatId = null
                                        sheet = HiveSheet.ADD_MEMBER
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                HiveMemberBadge(kind = kind, size = 36)
                                Text(
                                    text = hiveAgentKindLabel(kind),
                                    fontSize = 16.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "+ " + stringResource(R.string.hive_add_member),
                                    fontSize = 14.sp,
                                    color = HiveAccent,
                                )
                            }
                        }
                    }
                    if (host != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.hive_pair_as_node),
                                fontSize = 13.sp,
                                color = HiveAccent,
                                modifier = Modifier.clickable {
                                    nodeSeatId = null
                                    onOpenDevices()
                                },
                            )
                            Text(
                                text = stringResource(R.string.hive_interop) +
                                    if (configOf(host.id).interop) " · 开" else " · 关",
                                fontSize = 13.sp,
                                color = HiveAccent,
                                modifier = Modifier.clickable {
                                    HiveManager.updateSeatConfig(
                                        configOf(host.id).copy(
                                            interop = !configOf(host.id).interop,
                                        ),
                                    )
                                },
                            )
                            Text(
                                text = stringResource(R.string.ssh_manage_remote_hosts),
                                fontSize = 13.sp,
                                color = HiveAccent,
                                modifier = Modifier.clickable {
                                    nodeSeatId = null
                                    onManageHosts()
                                },
                            )
                        }
                    }
                }
            }
            // 输入行：圆角输入框 + 圆形发送钮（照图一）。
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (isDarkTheme) Color(0xFF2C3358) else Color(0xFFF1F3F9),
                        )
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    if (nodeInput.isEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.hive_say_to,
                                selectedMember?.nickname ?: seatName(nodeSeat),
                            ),
                            fontSize = 15.sp,
                            color = Color(0xFF9AA1B8),
                        )
                    }
                    BasicTextField(
                        value = nodeInput,
                        onValueChange = { nodeInput = it },
                        textStyle = TextStyle(
                            fontSize = 15.sp,
                            color = MiuixTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(HiveAccent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val sendEnabled = nodeInput.isNotBlank()
                val sendColor by animateColorAsState(
                    targetValue = if (sendEnabled) {
                        HiveAccent
                    } else if (isDarkTheme) {
                        Color(0xFF39427A)
                    } else {
                        Color(0xFFEDF0FA)
                    },
                    animationSpec = tween(200),
                    label = "hive_send_color",
                )
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .shadow(
                            elevation = if (sendEnabled) 10.dp else 0.dp,
                            shape = CircleShape,
                            ambientColor = Color(0xFF8FA3D9),
                            spotColor = Color(0xFF8FA3D9),
                        )
                        .clip(CircleShape)
                        .background(sendColor)
                        .clickable(enabled = sendEnabled) {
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
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "↑",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (sendEnabled) Color.White else Color(0xFF9AA1B8),
                    )
                }
            }
        }
    }

    // ---- 拉一个群 sheet ----
    GlassBottomSheet(
        show = sheet == HiveSheet.GROUP,
        backdrop = null,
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 108.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White.copy(alpha = 0.92f))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                if (goal.isEmpty()) {
                    Text(
                        text = "想做成什么？",
                        fontSize = 17.sp,
                        color = Color(0xFF8A90A6),
                    )
                }
                BasicTextField(
                    value = goal,
                    onValueChange = { goal = it },
                    textStyle = TextStyle(
                        fontSize = 17.sp,
                        color = MiuixTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(HiveAccent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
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
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        mode = HiveMode.ROOM
                    },
                )
                HiveModeCard(
                    title = stringResource(R.string.hive_mode_independent_card),
                    summary = stringResource(R.string.hive_mode_independent_card_summary),
                    selected = mode == HiveMode.INDEPENDENT,
                    split = false,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        mode = HiveMode.INDEPENDENT
                    },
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
                val collapsed = seatId in collapsedSeats
                val arrowRotation by animateFloatAsState(
                    targetValue = if (collapsed) 0f else 180f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "hive_collapse_arrow",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            haptics.performHapticFeedback(
                                HapticFeedbackType.TextHandleMove,
                            )
                            collapsedSeats = if (collapsed) {
                                collapsedSeats - seatId
                            } else {
                                collapsedSeats + seatId
                            }
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (seatId == HIVE_LOCAL_SEAT_ID) "📱" else "💻",
                        fontSize = 14.sp,
                    )
                    Text(
                        text = (if (seatId == HIVE_LOCAL_SEAT_ID) {
                            stringResource(R.string.hive_local_seat)
                        } else {
                            stringResource(R.string.hive_cloud_seat) + " · " + seatName(seatId)
                        }) + if (!interop) "（互通已关，群分发跳过）" else "",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                    )
                    Text(
                        text = "⌄",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                        modifier = Modifier.graphicsLayer {
                            rotationZ = arrowRotation
                        },
                    )
                }
                AnimatedVisibility(
                    visible = !collapsed,
                    enter = expandVertically(
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    ) + fadeIn(),
                    exit = shrinkVertically(
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    ) + fadeOut(),
                ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                seatMembers.forEach { member ->
                    val checked = member.id in effectiveChecked
                    fun toggleMember() {
                        if (!interop) return
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        checkedMemberIds = if (checked) {
                            effectiveChecked - member.id
                        } else {
                            effectiveChecked + member.id
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = interop) { toggleMember() }
                            .alpha(if (interop) 1f else 0.45f)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HiveCheckHex(
                            checked = checked,
                            enabled = interop,
                            onClick = { toggleMember() },
                        )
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
                        HivePermissionPill(
                            permission = member.permission,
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
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (confirmRemoveMemberId == member.id) {
                                        HiveManager.removeMember(member.id)
                                        confirmRemoveMemberId = null
                                    } else {
                                        confirmRemoveMemberId = member.id
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (confirmRemoveMemberId == member.id) {
                                    "移除"
                                } else {
                                    "···"
                                },
                                fontSize = if (confirmRemoveMemberId == member.id) {
                                    13.sp
                                } else {
                                    15.sp
                                },
                                color = if (confirmRemoveMemberId == member.id) {
                                    Color(0xFFC0392B)
                                } else {
                                    Color(0xFF8A90A6)
                                },
                            )
                        }
                    }
                }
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
                        text = (if (member.kind == HiveAgentKind.CODEX) ">_ " else "D ") +
                            member.nickname,
                        selected = member.id == effectiveLeaderId,
                        onClick = {
                            haptics.performHapticFeedback(
                                HapticFeedbackType.TextHandleMove,
                            )
                            leaderId = member.id
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.hive_group_folder),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFEFF1F8))
                        .clickable { folderEditing = !folderEditing }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = "📁 " + folder.ifBlank {
                            stringResource(R.string.hive_group_folder_home)
                        },
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            AnimatedVisibility(
                visible = folderEditing,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                SettingsTextField(
                    label = stringResource(R.string.hive_group_folder) + "（" +
                        stringResource(R.string.hive_group_folder_home) + "）",
                    value = folder,
                    inputTransformation = null,
                    onChange = { folder = it },
                )
            }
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
            Text(
                text = if (mode == HiveMode.ROOM) {
                    (checkedMembers.firstOrNull { it.id == effectiveLeaderId }?.nickname
                        ?: "队长") + " 先看怎么分，别的来认领。"
                } else {
                    "每个成员都答一遍，再合成结论。"
                },
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    // ---- 添加成员 sheet ----
    GlassBottomSheet(
        show = sheet == HiveSheet.ADD_MEMBER,
        backdrop = null,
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
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "hive_primary_scale",
    )
    val container by animateColorAsState(
        targetValue = if (enabled) HiveAccent else Color(0xFFD5D9E6),
        animationSpec = tween(durationMillis = 220),
        label = "hive_primary_color",
    )
    val content by animateColorAsState(
        targetValue = if (enabled) Color.White else Color(0xFF8A90A6),
        animationSpec = tween(durationMillis = 220),
        label = "hive_primary_content",
    )
    Box(
        modifier = Modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .scale(scale)
            .clip(RoundedCornerShape(if (fillWidth) 18.dp else 50.dp))
            .background(container)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 34.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = content,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** 六边形勾选框：选中变蓝、勾号弹簧放大（照截图/视频节奏）。 */
@Composable
private fun HiveCheckHex(checked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val container by animateColorAsState(
        targetValue = if (checked) HiveAccent else Color(0xFFE4E7F2),
        animationSpec = tween(durationMillis = 180),
        label = "hive_check_color",
    )
    val checkScale by animateFloatAsState(
        targetValue = if (checked) 1f else 0.4f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "hive_check_scale",
    )
    Box(
        modifier = Modifier
            .size(width = 30.dp, height = 34.dp)
            .clip(HexagonShape)
            .background(container)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Text(
                text = "✓",
                color = Color.White,
                fontSize = 15.sp,
                modifier = Modifier.scale(checkScale),
            )
        }
    }
}

/** 权限胶囊：全部放行琥珀底带警告，每次询问素色（照截图）。 */
@Composable
private fun HivePermissionPill(permission: HiveSeatPermission, onClick: () -> Unit) {
    val all = permission == HiveSeatPermission.EXECUTE
    val container by animateColorAsState(
        targetValue = if (all) Color(0xFFF3E7CE) else Color.Transparent,
        animationSpec = tween(durationMillis = 200),
        label = "hive_permission_color",
    )
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = (if (all) "⚠ " else "🛡 ") + stringResource(
                when (permission) {
                    HiveSeatPermission.EXECUTE -> R.string.hive_permission_all
                    HiveSeatPermission.ASK_EACH -> R.string.hive_permission_ask_each
                    HiveSeatPermission.READ_ONLY -> R.string.hive_permission_read_only
                },
            ),
            fontSize = 13.sp,
            color = if (all) Color(0xFF9A6B1E) else Color(0xFF5A6178),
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
                    .size(44.dp)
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

/** 怎么做二选一卡片（分工做 / 各想各的）：六边形示意 + 选中过渡动画。 */
@Composable
private fun HiveModeCard(
    title: String,
    summary: String,
    selected: Boolean,
    split: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.97f
            selected -> 1.015f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "hive_mode_scale",
    )
    val container by animateColorAsState(
        targetValue = if (selected) Color(0xFFDCE6FB) else Color(0xFFEFF1F8),
        animationSpec = tween(durationMillis = 220),
        label = "hive_mode_color",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) HiveAccent.copy(alpha = 0.55f) else Color(0xFFD8DCEA),
        animationSpec = tween(durationMillis = 220),
        label = "hive_mode_border",
    )
    val titleColor by animateColorAsState(
        targetValue = if (selected) HiveAccent else MiuixTheme.colorScheme.onSurface,
        animationSpec = tween(durationMillis = 220),
        label = "hive_mode_title",
    )
    Column(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(22.dp))
            .background(container)
            .border(
                width = if (selected) 1.5.dp else 0.5.dp,
                color = borderColor,
                shape = RoundedCornerShape(22.dp),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        HiveModeDiagram(split = split, selected = selected)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = titleColor,
        )
        Text(
            text = summary,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
        )
    }
}

/** 示意图（自绘）：分工=大六边形分三路到小六边形；各想各的=三小汇到大。 */
@Composable
private fun HiveModeDiagram(split: Boolean, selected: Boolean) {
    val bigColor = Color(0xFFC9D4F2)
    val smallColor = if (split) Color(0xFFF2C66D) else Color(0xFFB9C4E8)
    val lineColor = HiveAccent.copy(alpha = if (selected) 0.55f else 0.30f)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp),
    ) {
        fun hexPath(cx: Float, cy: Float, r: Float): Path = Path().apply {
            for (corner in 0..5) {
                val angle = Math.toRadians(60.0 * corner - 90.0)
                val x = cx + r * kotlin.math.cos(angle).toFloat()
                val y = cy + r * kotlin.math.sin(angle).toFloat()
                if (corner == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        val bigCx = if (split) size.width * 0.16f else size.width * 0.84f
        val smallCx = if (split) size.width * 0.84f else size.width * 0.16f
        val midY = size.height / 2f
        val smallYs = listOf(midY - size.height * 0.34f, midY, midY + size.height * 0.34f)
        smallYs.forEach { sy ->
            val path = Path().apply {
                moveTo(bigCx, midY)
                cubicTo(
                    size.width * 0.42f, midY,
                    size.width * 0.58f, sy,
                    smallCx, sy,
                )
            }
            drawPath(path = path, color = lineColor, style = Stroke(width = 2.5f))
        }
        drawPath(path = hexPath(bigCx, midY, size.height * 0.34f), color = bigColor)
        if (split) {
            // 大六边形底部黄色扇区（照截图的黄底示意，自绘）。
            val r = size.height * 0.34f
            val wedge = Path().apply {
                moveTo(bigCx - r * 0.86f, midY + r * 0.5f)
                lineTo(bigCx + r * 0.86f, midY + r * 0.5f)
                lineTo(bigCx, midY + r)
                close()
            }
            drawPath(path = wedge, color = Color(0xFFF2C66D))
        }
        smallYs.forEach { sy ->
            drawPath(path = hexPath(smallCx, sy, size.height * 0.20f), color = smallColor)
            if (split) {
                val r = size.height * 0.20f
                val wedge = Path().apply {
                    moveTo(smallCx - r * 0.86f, sy - r * 0.5f)
                    lineTo(smallCx + r * 0.86f, sy - r * 0.5f)
                    lineTo(smallCx, sy - r)
                    close()
                }
                drawPath(path = wedge, color = Color(0xFFF7DCA8))
            }
        }
    }
}

/** 成员徽标：彩色圆底 + 种类字标（自绘字标，不用第三方吉祥物资产）。 */
@Composable
private fun HiveMemberBadge(kind: HiveAgentKind, size: Int) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(
                if (kind == HiveAgentKind.CODEX) Color(0xFF5B6FE0) else Color(0xFF2E7DE0),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (kind == HiveAgentKind.CODEX) ">_" else "D",
            fontSize = (size * 0.40f).sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}

/** 圆润六边形（照 dsh-Go）：大圆角转角，节点/勾选/徽标共用。 */
private object HexagonShape : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val w = size.width
        val h = size.height
        val r = minOf(w, h) * 0.24f
        val pts = listOf(
            Offset(w * 0.5f, 0f), Offset(w, h * 0.25f), Offset(w, h * 0.75f),
            Offset(w * 0.5f, h), Offset(0f, h * 0.75f), Offset(0f, h * 0.25f),
        )
        val path = Path()
        for (i in pts.indices) {
            val cur = pts[i]
            val prev = pts[(i + pts.size - 1) % pts.size]
            val next = pts[(i + 1) % pts.size]
            fun towards(from: Offset, to: Offset): Offset {
                val dx = to.x - from.x; val dy = to.y - from.y
                val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                val d = minOf(r, len / 2f)
                return Offset(from.x + dx / len * d, from.y + dy / len * d)
            }
            val a = towards(cur, prev)
            val b = towards(cur, next)
            if (i == 0) path.moveTo(a.x, a.y) else path.lineTo(a.x, a.y)
            path.quadraticBezierTo(cur.x, cur.y, b.x, b.y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

/**
 * 蜂巢头图（照截图布局 clean-room 自绘）：全幅浅蓝紫 + 淡淡 六边形格，
 * 计数居中；本机组在上、云机组在下（SSH 主机真实映射为云机节点，
 * 有主机才显示云机组），组标签在节点下方。点节点：按下回弹、选中放大
 * 带阴影高亮、其余缩小变淡（照视频节奏），底部卡由 sheet 滑入。
 */
@Composable
private fun HiveHero(
    hosts: List<SshHost>,
    members: List<HiveMember>,
    connectionStates: Map<String, SshHostConnectionState>,
    selectedSeatId: String?,
    selectedMemberId: String?,
    runningSeatIds: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
    onNodeClick: (String, String?) -> Unit,
) {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val labelColor = if (isDark) Color(0xFFDCE2FF) else Color(0xFF6A7194)
    Box(modifier = modifier.fillMaxWidth()) {
        Canvas(modifier = Modifier.matchParentSize()) {
            // 背景格：屏宽/10.5，alpha 降低，只留淡淡蜂窝纹理。
            val radius = size.width / 10.5f
            val hexWidth = sqrt(3f) * radius
            val vertStep = radius * 1.5f
            val fill = if (isDark) {
                Color.White.copy(alpha = 0.025f)
            } else {
                Color.White.copy(alpha = 0.08f)
            }
            val stroke = if (isDark) {
                Color.White.copy(alpha = 0.06f)
            } else {
                Color.White.copy(alpha = 0.25f)
            }
            var row = 0
            var centerY = radius * 0.2f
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
                    drawPath(path = path, color = stroke, style = Stroke(width = 1.2f))
                    centerX += hexWidth
                }
                centerY += vertStep
                row++
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "${hosts.size + 1} 台设备 · ${members.size} 个 Agent",
                fontSize = 14.sp,
                color = labelColor,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(26.dp))

            // 本机组：你 + 本机成员，蜂窝错排。
            HiveNodeCluster(
                nodes = listOf(
                    HiveNodeSpec(
                        seatId = HIVE_LOCAL_SEAT_ID,
                        memberId = null,
                        icon = CouiIcons.Filled.UserCircle,
                        kind = null,
                    ),
                ) + members.filter { it.seatId == HIVE_LOCAL_SEAT_ID }.map { member ->
                    HiveNodeSpec(
                        seatId = HIVE_LOCAL_SEAT_ID,
                        memberId = member.id,
                        icon = null,
                        kind = member.kind,
                    )
                },
                selectedSeatId = selectedSeatId,
                selectedMemberId = selectedMemberId,
                runningSeatIds = runningSeatIds,
                isDark = isDark,
                onNodeClick = onNodeClick,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "📱 " + stringResource(R.string.hive_local_seat),
                fontSize = 14.sp,
                color = labelColor,
            )

            // 云机组：每台 SSH 主机真实映射一组（不截断）；有成员显示成员节点，
            // 无成员显示云机节点，计数与状态均来自真实主机列表。
            hosts.forEachIndexed { hostIndex, host ->
                val state = connectionStates[host.id] ?: SshHostConnectionState()
                val hostMembers = members.filter { it.seatId == host.id }
                Spacer(modifier = Modifier.height(22.dp))
                HiveNodeCluster(
                    nodes = if (hostMembers.isEmpty()) {
                        listOf(
                            HiveNodeSpec(
                                seatId = host.id,
                                memberId = null,
                                icon = CouiIcons.Filled.CloudLink,
                                kind = null,
                            ),
                        )
                    } else {
                        hostMembers.map { member ->
                            HiveNodeSpec(
                                seatId = host.id,
                                memberId = member.id,
                                icon = null,
                                kind = member.kind,
                            )
                        }
                    },
                    selectedSeatId = selectedSeatId,
                    selectedMemberId = selectedMemberId,
                    runningSeatIds = runningSeatIds,
                    baseIndex = 4 + hostIndex * 4,
                    isDark = isDark,
                    onNodeClick = onNodeClick,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "💻 " + stringResource(R.string.hive_cloud_seat) + " · " +
                        host.name + " · " + sshStatusText(state),
                    fontSize = 14.sp,
                    color = labelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

private data class HiveNodeSpec(
    val seatId: String,
    val memberId: String?,
    val icon: ImageVector?,
    val kind: HiveAgentKind?,
)

/** 蜂窝错排：每行 2 个，奇数行右错半格并与上一行交叠（照截图间距）。 */
@Composable
private fun HiveNodeCluster(
    nodes: List<HiveNodeSpec>,
    selectedSeatId: String?,
    selectedMemberId: String?,
    runningSeatIds: Set<String> = emptySet(),
    baseIndex: Int = 0,
    isDark: Boolean,
    onNodeClick: (String, String?) -> Unit,
) {
    // 交叠用 offset 实现：Compose 的 padding 不允许负数，
    // 负 padding 会在组合时抛 IllegalArgumentException 直接闪退。
    val rows = nodes.chunked(2)
    Box(
        modifier = Modifier.height(
            if (rows.isEmpty()) 0.dp else (rows.size * 100 - (rows.size - 1) * 26).dp,
        ),
        contentAlignment = Alignment.TopCenter,
    ) {
        rows.forEachIndexed { rowIndex, rowNodes ->
            Row(
                modifier = Modifier.offset(
                    x = if (rowIndex % 2 == 1) 46.dp else 0.dp,
                    y = (rowIndex * 74).dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowNodes.forEachIndexed { columnIndex, node ->
                    val selected = selectedSeatId == node.seatId &&
                        selectedMemberId == node.memberId
                    val dimmed = selectedSeatId != null && !selected
                    HiveNode(
                        icon = node.icon,
                        kind = node.kind,
                        isDark = isDark,
                        selected = selected,
                        dimmed = dimmed,
                        running = node.seatId in runningSeatIds,
                        entranceIndex = baseIndex + rowIndex * 2 + columnIndex,
                        onClick = { onNodeClick(node.seatId, node.memberId) },
                    )
                }
            }
        }
    }
}

/**
 * 单个蜂巢节点（64×74，图标 32）：白六边形 + 阴影。入场错峰弹入；
 * 按下缩小回弹，选中放大到 1.15 并加深阴影/描边，其余缩小变淡；
 * 所在席位有任务运行时显示呼吸环。
 */
@Composable
private fun HiveNode(
    icon: ImageVector?,
    kind: HiveAgentKind?,
    isDark: Boolean,
    selected: Boolean,
    dimmed: Boolean,
    running: Boolean = false,
    entranceIndex: Int = 0,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 入场错峰：按序号延迟后弹簧弹入。
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(entranceIndex * 70L)
        entered = true
    }
    val entranceScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.5f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "hive_node_entrance_scale",
    )
    val entranceAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "hive_node_entrance_alpha",
    )
    // 运行呼吸环：透明度与内缩半径周期脉动。
    val breathing = rememberInfiniteTransition(label = "hive_node_breathing")
    val breathAlpha by breathing.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hive_node_breath_alpha",
    )
    val breathInset by breathing.animateFloat(
        initialValue = 6f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hive_node_breath_inset",
    )
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.92f
            selected -> 1.22f
            dimmed -> 0.74f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "hive_node_scale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (dimmed) 0.30f else 1f,
        animationSpec = tween(durationMillis = 260),
        label = "hive_node_alpha",
    )
    val elevation by animateFloatAsState(
        targetValue = if (selected) 30f else 12f,
        animationSpec = tween(durationMillis = 260),
        label = "hive_node_elevation",
    )
    Box(
        modifier = Modifier
            .size(width = 88.dp, height = 100.dp)
            .scale(scale * entranceScale)
            .alpha(alpha * entranceAlpha)
            .shadow(
                elevation = elevation.dp,
                shape = HexagonShape,
                ambientColor = Color(0xFF8FA3D9),
                spotColor = Color(0xFF8FA3D9),
            )
            .clip(HexagonShape)
            .background(
                if (isDark) Color(0xFF39427A) else Color.White.copy(alpha = 0.96f),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (running) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val path = Path().apply {
                    for (corner in 0..5) {
                        val angle = Math.toRadians(60.0 * corner - 90.0)
                        val x = size.width / 2f +
                            (size.width / 2f - breathInset) *
                            kotlin.math.cos(angle).toFloat()
                        val y = size.height / 2f +
                            (size.height / 2f - breathInset) *
                            kotlin.math.sin(angle).toFloat()
                        if (corner == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }
                drawPath(
                    path = path,
                    color = HiveAccent.copy(alpha = breathAlpha),
                    style = Stroke(width = 3.5f),
                )
            }
        }
        when {
            icon != null -> Image(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                colorFilter = ColorFilter.tint(
                    if (isDark) Color(0xFFDCE2FF) else Color(0xFF3B4A8F),
                ),
            )
            kind != null -> Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (kind == HiveAgentKind.CODEX) {
                            Color(0xFF5B6FE0)
                        } else {
                            Color(0xFF2E7DE0)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (kind == HiveAgentKind.CODEX) ">_" else "D",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun ApprovalCard(approval: HiveApproval, modifier: Modifier = Modifier) {
    GlassCard(
        modifier = modifier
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
private fun TaskCard(
    task: HiveTask,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            },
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
