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
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.zIndex
import com.itos.coui.icons.CouiIcons
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.devicepair.PairedDeviceManager
import io.github.mangi.eta.agent.hive.HIVE_LOCAL_SEAT_ID
import io.github.mangi.eta.agent.hive.HiveAgentKind
import io.github.mangi.eta.agent.hive.HiveApproval
import io.github.mangi.eta.agent.hive.HiveApprovalReason
import io.github.mangi.eta.agent.hive.HiveApprovalStatus
import io.github.mangi.eta.agent.hive.HiveController
import io.github.mangi.eta.agent.hive.HiveIntent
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
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.screens.ssh.SshConnectionManager
import io.github.mangi.eta.ui.screens.ssh.SshHostConnectionState
import io.github.mangi.eta.ui.screens.ssh.sshStatusText
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    // 本机成员对话：null=进入最近对话，空串=新对话，非空=新对话并真发送该消息。
    onOpenConversation: (String?) -> Unit = {},
    // 云机成员进入对话：打开该主机的 SSH 终端会话。
    onOpenSshTerminal: (String) -> Unit = {},
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        SshConnectionManager.initialize(context)
        HiveManager.initialize(context)
        PairedDeviceManager.initialize(context)
    }
    val connectionStates by SshConnectionManager.states.collectAsState()
    val hostsVersion by SshConnectionManager.hostsVersion.collectAsState()
    // 蜂巢状态经 HiveController 单一 StateFlow 进入界面（候选1）；意图走 HiveIntent。
    val hiveState by HiveController.state.collectAsState()
    val tasks = hiveState.tasks
    val approvals = hiveState.approvals
    val seatConfigs = hiveState.seatConfigs
    val members = hiveState.members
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
    val uiScope = rememberCoroutineScope()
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

    // 实底浅蓝紫（照图一）：整页自绘，不透出对话背景图。
    val pageBrush = Brush.verticalGradient(
        colors = if (isDarkTheme) {
            listOf(Color(0xFF1B2140), Color(0xFF232A52), Color(0xFF1E2547))
        } else {
            listOf(Color(0xFFEEF1FB), Color(0xFFE2E7F7), Color(0xFFDCE3F5))
        },
    )
    val groupTasks = tasks.filter { it.subtasks.size > 1 || it.mode == HiveMode.ROOM }
        .asReversed()
    val activityRows = tasks.flatMap { task ->
        task.subtasks.map { subtask -> task to subtask }
    }.sortedByDescending { (task, subtask) ->
        maxOf(subtask.finishedAt, subtask.startedAt, task.createdAt)
    }.take(8)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBrush),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶栏（照图一）：左白圆返回、标题居中、右白圆 +。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
                    )
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HiveCircleButton(text = "←", onClick = onBack)
                Text(
                    text = stringResource(R.string.hive_title),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                HiveCircleButton(text = "+", onClick = { openGroup() })
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                item(key = "hive_hero") {
                    HiveHero(
                        hosts = hosts,
                        members = members,
                        connectionStates = connectionStates,
                        selectedSeatId = nodeSeatId,
                        selectedMemberId = nodeMemberId,
                        runningSeatIds = runningSeatIds,
                        isDark = isDarkTheme,
                        modifier = Modifier.animateItem(),
                        onNodeClick = { seatId, memberId ->
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            nodeSeatId = seatId
                            nodeMemberId = memberId
                            nodeInput = ""
                        },
                        onAddClick = { seatId ->
                            haptics.performHapticFeedback(
                                HapticFeedbackType.TextHandleMove,
                            )
                            addSeatId = seatId
                            addKind = HiveAgentKind.CODEX
                            addReturnToGroup = false
                            sheet = HiveSheet.ADD_MEMBER
                        },
                    )
                }

                // 时间线分隔（照图一）：点线 + 最近 1 小时。
                item(key = "hive_timeline") {
                    Row(
                        modifier = Modifier
                            .animateItem()
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Canvas(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp),
                        ) {
                            var x = 0f
                            while (x < size.width) {
                                drawCircle(
                                    color = Color(0xFFB9C2DE),
                                    radius = 2.2f,
                                    center = Offset(x, size.height / 2f),
                                )
                                x += 14f
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(width = 4.dp, height = 16.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFFF2B544)),
                        )
                        Text(
                            text = "最近 1 小时",
                            fontSize = 12.sp,
                            color = Color(0xFF8A90A6),
                        )
                    }
                }

                if (tasks.isEmpty() && pendingApprovals.isEmpty()) {
                    item(key = "hive_groups_title_empty") {
                        Text(
                            text = "群  0",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .animateItem()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        )
                    }
                    item(key = "hive_groups_empty_card") {
                        Box(
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .shadow(
                                    elevation = 10.dp,
                                    shape = RoundedCornerShape(24.dp),
                                    ambientColor = Color(0xFFB9C4E8),
                                    spotColor = Color(0xFFB9C4E8),
                                )
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    if (isDarkTheme) Color(0xFF232946) else Color.White,
                                )
                                .clickable { openGroup() }
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "还没有群",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "···",
                                        fontSize = 15.sp,
                                        color = Color(0xFF9AA1B8),
                                    )
                                }
                                Text(
                                    text = "点右上角 + 拉几个 Agent 进一个群。",
                                    fontSize = 14.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                )
                            }
                        }
                    }
                    item(key = "hive_activity_title_empty") {
                        Text(
                            text = "动态",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .animateItem()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                    }
                    item(key = "hive_activity_empty") {
                        Row(
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "·",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = HiveAccent,
                            )
                            Text(
                                text = "暂无动态，成员开始做事后会出现在这里。",
                                fontSize = 15.sp,
                                color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(text = "›", fontSize = 15.sp, color = Color(0xFF9AA1B8))
                        }
                    }
                    item(key = "hive_empty") {
                        Column(
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 30.dp),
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
                    // 群列表（照图一）：最近的群 + 最后一条消息 + 时间。
                    item(key = "hive_groups_title") {
                        Text(
                            text = "群  ${groupTasks.size}",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .animateItem()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        )
                    }
                    if (groupTasks.isEmpty()) {
                        item(key = "hive_groups_empty") {
                            Text(
                                text = "还没有群，点右上角 + 拉一个群。",
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = 20.dp, vertical = 4.dp),
                            )
                        }
                    }
                    groupTasks.take(5).forEach { task ->
                        item(key = "hive_group_" + task.id) {
                            HiveGroupCard(
                                task = task,
                                expanded = expandedTaskId == task.id,
                                isDark = isDarkTheme,
                                modifier = Modifier.animateItem(),
                                onToggle = {
                                    expandedTaskId =
                                        if (expandedTaskId == task.id) null else task.id
                                },
                            )
                        }
                    }

                    // 动态 feed（照图一）：成员最近动静一行一条。
                    if (activityRows.isNotEmpty()) {
                        item(key = "hive_activity_title") {
                            Text(
                                text = "动态",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                            )
                        }
                        activityRows.forEach { (task, subtask) ->
                            item(key = "hive_activity_" + task.id + "_" + subtask.seatId +
                                "_" + subtask.command.hashCode()) {
                                Row(
                                    modifier = Modifier
                                        .animateItem()
                                        .fillMaxWidth()
                                        .clickable {
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType.TextHandleMove,
                                            )
                                            nodeSeatId = subtask.seatId
                                            nodeMemberId = members.firstOrNull {
                                                it.seatId == subtask.seatId &&
                                                    subtask.seatName.startsWith(it.nickname)
                                            }?.id
                                            nodeInput = ""
                                        }
                                        .padding(horizontal = 20.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = hiveSeatGlyph(subtask.seatName),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = HiveAccent,
                                    )
                                    Text(
                                        text = hiveSubtaskLastText(subtask),
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "›",
                                        fontSize = 15.sp,
                                        color = Color(0xFF9AA1B8),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFE6E9FA)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = hiveSeatGlyph(subtask.seatName),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = HiveAccent,
                                        )
                                    }
                                    Text(
                                        text = hiveTimeAgo(
                                            maxOf(
                                                subtask.finishedAt,
                                                subtask.startedAt,
                                                task.createdAt,
                                            ),
                                        ),
                                        fontSize = 12.sp,
                                        color = Color(0xFF9AA1B8),
                                    )
                                }
                            }
                        }
                    }
                }

                if (pendingApprovals.isNotEmpty()) {
                    item(key = "hive_approvals_title") {
                        Box(modifier = Modifier.animateItem()) {
                            SmallTitle(
                                stringResource(
                                    R.string.hive_approvals_title,
                                    pendingApprovals.size,
                                ),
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
                                    expandedTaskId =
                                        if (expandedTaskId == task.id) null else task.id
                                },
                            )
                        }
                    }
                    if (tasks.any {
                            it.status == HiveTaskStatus.DONE ||
                                it.status == HiveTaskStatus.FAILED
                        }
                    ) {
                        item(key = "hive_clear") {
                            Box(
                                modifier = Modifier
                                    .animateItem()
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(
                                        if (isDarkTheme) {
                                            Color(0xFF232946)
                                        } else {
                                            Color.White
                                        },
                                    )
                                    .clickable { HiveController.onIntent(HiveIntent.ClearFinished) }
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.hive_clear_finished),
                                    fontSize = 15.sp,
                                    color = HiveAccent,
                                )
                            }
                        }
                    }
                }
                item(key = "hive_bottom_spacer") {
                    Spacer(
                        modifier = Modifier.height(
                            if (nodeSeatId != null) 260.dp else 36.dp,
                        ),
                    )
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
                            if (selectedMember?.kind == HiveAgentKind.DSH) {
                                Image(
                                    painter = painterResource(R.drawable.nanan_logo),
                                    contentDescription = "白泽",
                                    modifier = Modifier.size(48.dp),
                                    contentScale = ContentScale.Crop,
                                )
                            } else Text(
                                text = when (selectedMember?.kind) {
                                    HiveAgentKind.CODEX -> ">_"
                                    HiveAgentKind.DSH -> "D"
                                    null -> if (host == null) "你" else "云"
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
                                .clickable {
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.TextHandleMove,
                                    )
                                    if (host != null) {
                                        onOpenSshTerminal(host.id)
                                    } else {
                                        onOpenConversation(null)
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                        ) {
                            Text(
                                text = "进入对话",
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
                    // 新对话（真开新会话）+ 最后一条消息行（照图一）。
                    val lastSubtask = tasks.asReversed().firstNotNullOfOrNull { task ->
                        task.subtasks.firstOrNull { subtask ->
                            subtask.seatId == nodeSeat &&
                                (selectedMember == null ||
                                    subtask.seatName.startsWith(selectedMember.nickname))
                        }?.let { task to it }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = hiveSeatGlyph(
                                selectedMember?.nickname ?: seatName(nodeSeat),
                            ),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = HiveAccent,
                        )
                        Text(
                            text = lastSubtask?.second?.let { hiveSubtaskLastText(it) }
                                ?: "还没有消息，在下面说一句开始。",
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (lastSubtask != null) {
                            Text(
                                text = hiveTimeAgo(
                                    maxOf(
                                        lastSubtask.second.finishedAt,
                                        lastSubtask.second.startedAt,
                                        lastSubtask.first.createdAt,
                                    ),
                                ),
                                fontSize = 12.sp,
                                color = Color(0xFF9AA1B8),
                            )
                        }
                        Text(
                            text = "新对话",
                            fontSize = 13.sp,
                            color = HiveAccent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.TextHandleMove,
                                    )
                                    if (host != null) {
                                        onOpenSshTerminal(host.id)
                                    } else {
                                        onOpenConversation("")
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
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
                                HiveMemberBadge(kind = kind, size = 36, seatId = nodeSeat)
                                Text(
                                    text = hiveAgentKindLabel(kind, nodeSeat),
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
                            text = "对 " + (selectedMember?.nickname ?: seatName(nodeSeat)) +
                                if (host != null && selectedMember == null) {
                                    " 说…（命令）"
                                } else {
                                    " 说…"
                                },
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
                            val message = nodeInput.trim()
                            if (message.isEmpty()) return@clickable
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (host == null) {
                                // 本机成员/席位：新开真实对话并把消息真发出去。
                                nodeInput = ""
                                nodeSeatId = null
                                onOpenConversation(message)
                            } else {
                                // 云机：经 ssh_exec 真执行；Codex 成员走 codex exec。
                                val command = if (
                                    selectedMember?.kind == HiveAgentKind.CODEX
                                ) {
                                    "codex exec '" +
                                        message.replace("'", "'\\''") + "'"
                                } else {
                                    message
                                }
                                val selection = HiveSeatSelection(
                                    seatId = nodeSeat,
                                    seatName = (selectedMember?.nickname
                                        ?: seatName(nodeSeat)) +
                                        " · " + seatName(nodeSeat),
                                    permission = selectedMember?.permission
                                        ?: configOf(nodeSeat).permission,
                                )
                                val taskId = HiveManager.dispatch(
                                    title = message.take(40),
                                    mode = HiveMode.INDEPENDENT,
                                    commandsText = command,
                                    seats = listOf(selection),
                                )
                                if (taskId != null) {
                                    nodeInput = ""
                                    expandedTaskId = taskId
                                    nodeSeatId = null
                                    Toast.makeText(
                                        context,
                                        if (selection.permission ==
                                            HiveSeatPermission.ASK_EACH
                                        ) {
                                            "已发送，等你在审批队列批准后执行"
                                        } else {
                                            "已发送到 " + selection.seatName
                                        },
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    uiScope.launch {
                                        runCatching { listState.animateScrollToItem(1) }
                                    }
                                } else {
                                    toast(R.string.hive_dispatch_empty)
                                }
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
                        HiveMemberBadge(kind = member.kind, size = 34, seatId = member.seatId)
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                listOf(HiveAgentKind.CODEX, HiveAgentKind.DSH).forEach { kind ->
                    val selected = addKind == kind
                    val cardColor by animateColorAsState(
                        targetValue = if (selected) {
                            Color(0xFFDCE6FB)
                        } else {
                            Color(0xFFF4F5FA)
                        },
                        animationSpec = tween(durationMillis = 200),
                        label = "hive_add_kind_color",
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(cardColor)
                            .border(
                                width = if (selected) 1.5.dp else 0.5.dp,
                                color = if (selected) {
                                    HiveAccent
                                } else {
                                    Color(0xFFD8DCEA)
                                },
                                shape = RoundedCornerShape(20.dp),
                            )
                            .clickable {
                                haptics.performHapticFeedback(
                                    HapticFeedbackType.TextHandleMove,
                                )
                                addKind = kind
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        HiveMemberBadge(kind = kind, size = 36, seatId = addSeatId)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = hiveAgentKindLabel(kind, addSeatId),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "已有 ×" +
                                    hiveMemberCount(members, addSeatId, kind),
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceSecondary,
                            )
                        }
                        if (selected) {
                            Text(
                                text = "✓",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = HiveAccent,
                            )
                        }
                    }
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
                        nodeSeatId = member.seatId
                        nodeMemberId = member.id
                        nodeInput = ""
                    }
                    Toast.makeText(
                        context,
                        "已添加 " + member.nickname + "，点它就能派任务",
                        Toast.LENGTH_SHORT,
                    ).show()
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
            HiveMemberBadge(kind = member.kind, size = 40, seatId = member.seatId)
            Column(modifier = Modifier.weight(1f)) {
                Text(text = member.nickname, fontSize = 16.sp, maxLines = 1)
                Text(
                    text = hiveAgentKindLabel(member.kind, member.seatId) +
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

/** 成员徽标：浅底六边形 + 字标（自绘字标，不用第三方吉祥物资产）。 */
@Composable
private fun HiveMemberBadge(kind: HiveAgentKind, size: Int, seatId: String? = null) {
    Box(
        modifier = Modifier
            .size(width = size.dp, height = (size * 1.12f).dp)
            .clip(HexagonShape)
            .background(
                if (kind == HiveAgentKind.CODEX) {
                    Color(0xFFE6E9FA)
                } else {
                    Color(0xFFDFECFC)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (kind == HiveAgentKind.DSH) {
            Image(
                painter = painterResource(R.drawable.nanan_logo),
                contentDescription = "白泽",
                modifier = Modifier.size(width = (size * 0.92f).dp, height = (size * 0.92f).dp),
                contentScale = ContentScale.Crop,
            )
        } else Text(
            text = if (kind == HiveAgentKind.CODEX) ">_" else "D",
            fontSize = (size * 0.42f).sp,
            fontWeight = FontWeight.Bold,
            color = if (kind == HiveAgentKind.CODEX) {
                Color(0xFF5B6FE0)
            } else {
                Color(0xFF2E7DE0)
            },
        )
    }
}

/** 六边形（照图一）：直边面 + 小圆角转角，节点/空位/勾选/徽标共用。 */
private object HexagonShape : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val w = size.width
        val h = size.height
        val r = minOf(w, h) * 0.115f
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
 * 蜂巢画布（照图一 clean-room 自绘）：淡淡六边形格实底 + 本机/云机节点
 * 蜂窝错排 + 空位加号格，组标签在节点下方。镜头跟随：点中节点后整片
 * 画布（格子、节点、标签、空位）弹簧平移，选中节点移到画布正中心；
 * 未选中时镜头对准全部节点的中心。
 */
@Composable
private fun HiveHero(
    hosts: List<SshHost>,
    members: List<HiveMember>,
    connectionStates: Map<String, SshHostConnectionState>,
    selectedSeatId: String?,
    selectedMemberId: String?,
    runningSeatIds: Set<String> = emptySet(),
    isDark: Boolean,
    modifier: Modifier = Modifier,
    onNodeClick: (String, String?) -> Unit,
    onAddClick: (String) -> Unit,
) {
    // 组装各席位簇：本机（你 + 本机成员），每台云机（成员或云机节点）。
    class Cluster(
        val seatId: String,
        val label: String,
        val nodes: List<HiveNodeSpec>,
    )
    val clusters = mutableListOf<Cluster>()
    clusters += Cluster(
        seatId = HIVE_LOCAL_SEAT_ID,
        label = "本机",
        nodes = listOf(
            HiveNodeSpec(HIVE_LOCAL_SEAT_ID, null, CouiIcons.Filled.UserCircle, null),
        ) + members.filter { it.seatId == HIVE_LOCAL_SEAT_ID }.map { member ->
            HiveNodeSpec(HIVE_LOCAL_SEAT_ID, member.id, null, member.kind)
        },
    )
    hosts.forEach { host ->
        val hostMembers = members.filter { it.seatId == host.id }
        val state = connectionStates[host.id] ?: SshHostConnectionState()
        clusters += Cluster(
            seatId = host.id,
            label = "云机 · " + host.name + " · " + sshStatusText(state),
            nodes = if (hostMembers.isEmpty()) {
                listOf(
                    HiveNodeSpec(host.id, null, CouiIcons.Filled.CloudLink, null),
                )
            } else {
                hostMembers.map { member ->
                    HiveNodeSpec(host.id, member.id, null, member.kind)
                }
            },
        )
    }

    // 世界坐标（dp）：簇纵向排布，簇内蜂窝错排，每簇末尾留两个空位加号格。
    // 槽位落在背景格的格点上（节点与格同形对齐）：先中心、再下排左右、再两侧。
    val slotLattice = listOf(
        0 to 0, -1 to 1, 0 to 1, -1 to 0, 1 to 0, -1 to 2, 0 to 2,
        -2 to 1, 1 to 1, 1 to 2, -2 to 0, 2 to 0, -2 to 2, 2 to 2,
        0 to 3, -1 to 3, 1 to 3, -2 to 3, 2 to 3,
    )
    fun slotPos(index: Int): Pair<Float, Float> {
        val (col, row) = slotLattice[index % slotLattice.size]
        val extraRows = (index / slotLattice.size) * 4
        val x = col * 96f + if (row % 2 == 1) 48f else 0f
        val y = (row + extraRows) * 82f
        return x to y
    }
    class Placed(
        val spec: HiveNodeSpec?,
        val seatId: String,
        val x: Float,
        val y: Float,
        val entranceIndex: Int,
    )
    val placed = mutableListOf<Placed>()
    val labelPos = mutableListOf<Triple<String, Float, Float>>()
    var clusterTop = 0f
    var entrance = 0
    clusters.forEach { cluster ->
        val slots = cluster.nodes.size + 2
        cluster.nodes.forEachIndexed { index, spec ->
            val (x, y) = slotPos(index)
            placed += Placed(spec, cluster.seatId, x, clusterTop + y, entrance++)
        }
        for (extra in 0 until 2) {
            val (x, y) = slotPos(cluster.nodes.size + extra)
            placed += Placed(null, cluster.seatId, x, clusterTop + y, entrance++)
        }
        val clusterHeight = (0 until slots).maxOf { slotPos(it).second } + 100f
        labelPos += Triple(cluster.label, 0f, clusterTop + clusterHeight + 16f)
        clusterTop += clusterHeight + 92f
    }
    val nodePlaced = placed.filter { it.spec != null }
    val selectedPlaced = nodePlaced.firstOrNull {
        it.spec?.seatId == selectedSeatId && it.spec?.memberId == selectedMemberId
    }
    val targetX = selectedPlaced?.x
        ?: if (nodePlaced.isEmpty()) 0f else nodePlaced.map { it.x }.average().toFloat()
    val targetY = selectedPlaced?.y
        ?: if (nodePlaced.isEmpty()) 0f else nodePlaced.map { it.y }.average().toFloat()
    val cameraSpec = spring<Float>(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
    val cameraX by animateFloatAsState(
        targetValue = targetX,
        animationSpec = cameraSpec,
        label = "hive_camera_x",
    )
    val cameraY by animateFloatAsState(
        targetValue = targetY,
        animationSpec = cameraSpec,
        label = "hive_camera_y",
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(472.dp)
            .clipToBounds(),
    ) {
        val centerX = maxWidth.value / 2f
        val centerY = 236f
        // 背景大六边形格铺满画布（照澄清图）：格与节点同形同尺寸对齐，
        // 格间留缝，节点/空位加号嵌在格内；整片格随镜头同速平移。
        Canvas(modifier = Modifier.matchParentSize()) {
            val densityScale = size.width / maxWidth.value
            val radius = 47f * densityScale
            val pitchX = 96f * densityScale
            val pitchY = 82f * densityScale
            val shiftX = (centerX - cameraX) * densityScale
            val shiftY = (centerY - cameraY) * densityScale
            val fill = if (isDark) {
                Color.White.copy(alpha = 0.045f)
            } else {
                Color.White.copy(alpha = 0.34f)
            }
            val stroke = if (isDark) {
                Color.White.copy(alpha = 0.09f)
            } else {
                Color.White.copy(alpha = 0.55f)
            }
            val gapShadow = Color(0xFF93A7DC).copy(alpha = if (isDark) 0.10f else 0.10f)
            var row = -6
            while (row < 14) {
                val cy = shiftY + row * pitchY
                if (cy > -radius * 2f && cy < size.height + radius * 2f) {
                    val rowOffset = if (row % 2 == 0) 0f else pitchX / 2f
                    var col = -5
                    while (col < 7) {
                        val cx = shiftX + rowOffset + col * pitchX
                        if (cx > -pitchX && cx < size.width + pitchX) {
                            // 渐变虚化：离画布中心越远格子越淡，边缘消失。
                            val dx = (cx - size.width / 2f) / (size.width * 0.72f)
                            val dy = (cy - size.height / 2f) / (size.height * 0.72f)
                            val dist = sqrt(dx * dx + dy * dy)
                            val fade = (1f - dist).coerceIn(0f, 1f)
                            val fadeAlpha = fade * fade * (3f - 2f * fade)
                            if (fadeAlpha > 0.01f) {
                                drawPath(
                                    path = roundedHexPath(
                                        cx, cy + 2.5f * densityScale, radius,
                                        radius * 0.20f,
                                    ),
                                    color = gapShadow.copy(
                                        alpha = gapShadow.alpha * fadeAlpha,
                                    ),
                                )
                                val path = roundedHexPath(
                                    cx, cy, radius, radius * 0.20f,
                                )
                                drawPath(
                                    path = path,
                                    color = fill.copy(alpha = fill.alpha * fadeAlpha),
                                )
                                drawPath(
                                    path = path,
                                    color = stroke.copy(
                                        alpha = stroke.alpha * fadeAlpha,
                                    ),
                                    style = Stroke(width = 1.3f * densityScale),
                                )
                            }
                        }
                        col++
                    }
                }
                row++
            }
        }
        // 组标签（随镜头平移）。
        labelPos.forEach { (label, lx, ly) ->
            Row(
                modifier = Modifier
                    .offset(
                        x = (centerX + lx - cameraX - 110f).dp,
                        y = (centerY + ly - cameraY).dp,
                    )
                    .width(220.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (label == "本机") "▯ " else "▭ ",
                    fontSize = 14.sp,
                    color = if (isDark) Color(0xFFDCE2FF) else Color(0xFF6A7194),
                )
                Text(
                    text = label,
                    fontSize = 14.sp,
                    color = if (isDark) Color(0xFFDCE2FF) else Color(0xFF6A7194),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // 节点与空位加号格。
        placed.forEach { item ->
            val spec = item.spec
            Box(
                modifier = Modifier.offset(
                    x = (centerX + item.x - cameraX - 44f).dp,
                    y = (centerY + item.y - cameraY - 50f).dp,
                ),
            ) {
                if (spec == null) {
                    HivePlusCell(
                        isDark = isDark,
                        dimmed = selectedSeatId != null,
                        entranceIndex = item.entranceIndex,
                        onClick = { onAddClick(item.seatId) },
                    )
                } else {
                    val selected = selectedSeatId == spec.seatId &&
                        selectedMemberId == spec.memberId
                    HiveNode(
                        icon = spec.icon,
                        kind = spec.kind,
                        isLocalBaize = spec.kind == HiveAgentKind.DSH,
                        isDark = isDark,
                        selected = selected,
                        dimmed = selectedSeatId != null && !selected,
                        running = spec.seatId in runningSeatIds,
                        entranceIndex = item.entranceIndex,
                        onClick = { onNodeClick(spec.seatId, spec.memberId) },
                    )
                }
            }
        }
    }
}

private data class HiveNodeSpec(
    val seatId: String,
    val memberId: String?,
    val icon: ImageVector?,
    val kind: HiveAgentKind?,
)

/** 圆角六边形路径（直边 + 小圆角转角，照图一的面与边）。 */
private fun roundedHexPath(cx: Float, cy: Float, radius: Float, corner: Float): Path {
    val pts = (0..5).map { i ->
        val angle = Math.toRadians(60.0 * i - 90.0)
        Offset(
            cx + radius * kotlin.math.cos(angle).toFloat(),
            cy + radius * kotlin.math.sin(angle).toFloat(),
        )
    }
    val path = Path()
    for (i in pts.indices) {
        val cur = pts[i]
        val prev = pts[(i + pts.size - 1) % pts.size]
        val next = pts[(i + 1) % pts.size]
        fun towards(from: Offset, to: Offset): Offset {
            val dx = to.x - from.x
            val dy = to.y - from.y
            val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val d = minOf(corner, len / 2f)
            return Offset(from.x + dx / len * d, from.y + dy / len * d)
        }
        val a = towards(cur, prev)
        val b = towards(cur, next)
        if (i == 0) path.moveTo(a.x, a.y) else path.lineTo(a.x, a.y)
        path.quadraticBezierTo(cur.x, cur.y, b.x, b.y)
    }
    path.close()
    return path
}

/** 空位六边形格：淡淡的格 + 中心加号，点开添加成员（选 Agent/模型/昵称）。 */
@Composable
private fun HivePlusCell(
    isDark: Boolean,
    dimmed: Boolean,
    entranceIndex: Int,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(entranceIndex * 70L)
        entered = true
    }
    val scale by animateFloatAsState(
        targetValue = when {
            !entered -> 0.5f
            pressed -> 0.92f
            dimmed -> 0.8f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "hive_plus_cell_scale",
    )
    val alpha by animateFloatAsState(
        targetValue = when {
            !entered -> 0f
            dimmed -> 0.35f
            else -> 1f
        },
        animationSpec = tween(durationMillis = 260),
        label = "hive_plus_cell_alpha",
    )
    Box(
        modifier = Modifier
            .size(width = 88.dp, height = 100.dp)
            .scale(scale)
            .alpha(alpha)
            .clip(HexagonShape)
            .background(
                if (isDark) {
                    Color.White.copy(alpha = 0.06f)
                } else {
                    Color.White.copy(alpha = 0.38f)
                },
            )
            .border(
                width = 1.dp,
                color = if (isDark) {
                    Color.White.copy(alpha = 0.14f)
                } else {
                    Color.White.copy(alpha = 0.65f)
                },
                shape = HexagonShape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "+",
            fontSize = 30.sp,
            fontWeight = FontWeight.Light,
            color = if (isDark) Color(0xFFB9C4E8) else Color(0xFF8FA0CC),
        )
    }
}

/**
 * 单个蜂巢节点（88×100，照图一）：白色实心六边形、直边小圆角、
 * 柔和蓝灰阴影，图标直接落在格面上（无彩色圆徽）。选中放大居中
 * （镜头平移见 HiveHero），其余缩小变淡；按下回弹，入场错峰弹入。
 */
@Composable
private fun HiveNode(
    icon: ImageVector?,
    kind: HiveAgentKind?,
    isLocalBaize: Boolean = false,
    isDark: Boolean,
    selected: Boolean,
    dimmed: Boolean,
    running: Boolean = false,
    entranceIndex: Int = 0,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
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
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.93f
            selected -> 1.18f
            dimmed -> 0.78f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "hive_node_scale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (dimmed) 0.38f else 1f,
        animationSpec = tween(durationMillis = 260),
        label = "hive_node_alpha",
    )
    val elevation by animateFloatAsState(
        targetValue = if (selected) 36f else 10f,
        animationSpec = tween(durationMillis = 260),
        label = "hive_node_elevation",
    )
    Box(
        modifier = Modifier
            .size(width = 88.dp, height = 100.dp)
            .zIndex(if (selected) 2f else 1f)
            .scale(scale * entranceScale)
            .alpha(alpha * entranceAlpha)
            .shadow(
                elevation = elevation.dp,
                shape = HexagonShape,
                ambientColor = Color(0xFF93A7DC),
                spotColor = Color(0xFF93A7DC),
            )
            .clip(HexagonShape)
            .background(if (isDark) Color(0xFF39427A) else Color.White)
            .border(
                width = 1.dp,
                color = if (isDark) Color(0xFF4A5596) else Color(0xFFE3E8F6),
                shape = HexagonShape,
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
                drawPath(
                    path = roundedHexPath(
                        cx = size.width / 2f,
                        cy = size.height / 2f,
                        radius = size.height / 2f - 5f,
                        corner = 10f,
                    ),
                    color = HiveAccent.copy(alpha = breathAlpha),
                    style = Stroke(width = 3.5f),
                )
            }
        }
        when {
            icon != null -> Image(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(46.dp),
                colorFilter = ColorFilter.tint(
                    if (isDark) Color(0xFFDCE2FF) else Color(0xFF3B4A8F),
                ),
            )
            kind == HiveAgentKind.CODEX -> Text(
                text = ">_",
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF5B6FE0),
            )
            isLocalBaize -> Image(
                painter = painterResource(R.drawable.nanan_logo),
                contentDescription = "白泽",
                modifier = Modifier.size(width = 72.dp, height = 72.dp),
                contentScale = ContentScale.Crop,
            )
            kind == HiveAgentKind.DSH -> Text(
                text = "D",
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF2E7DE0),
            )
        }
    }
}

/** 顶栏白圆按钮（照图一）：返回 / 加号同款。 */
@Composable
private fun HiveCircleButton(text: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "hive_circle_scale",
    )
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    Box(
        modifier = Modifier
            .size(48.dp)
            .scale(scale)
            .shadow(
                elevation = 8.dp,
                shape = CircleShape,
                ambientColor = Color(0xFF93A7DC),
                spotColor = Color(0xFF93A7DC),
            )
            .clip(CircleShape)
            .background(if (isDark) Color(0xFF39427A) else Color.White)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = if (text == "+") 26.sp else 20.sp,
            color = if (isDark) Color(0xFFDCE2FF) else Color(0xFF2B3350),
        )
    }
}

/** 群卡（照图一）：群名 + 时间 + …，下面最后一条消息；点开看各成员进度。 */
@Composable
private fun HiveGroupCard(
    task: io.github.mangi.eta.agent.hive.HiveTask,
    expanded: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    val last = task.subtasks.maxByOrNull {
        maxOf(it.finishedAt, it.startedAt)
    } ?: task.subtasks.firstOrNull()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(24.dp),
                ambientColor = Color(0xFFB9C4E8),
                spotColor = Color(0xFFB9C4E8),
            )
            .clip(RoundedCornerShape(24.dp))
            .background(if (isDark) Color(0xFF232946) else Color.White)
            .clickable(onClick = onToggle)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = task.title.ifBlank { "群聊" },
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = hiveTimeAgo(task.createdAt),
                fontSize = 12.sp,
                color = Color(0xFF9AA1B8),
            )
            Text(text = "···", fontSize = 15.sp, color = Color(0xFF9AA1B8))
        }
        if (last != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = hiveSeatGlyph(last.seatName),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = HiveAccent,
                )
                Text(
                    text = last.seatName.substringBefore(" · ") + "：" +
                        hiveSubtaskLastText(last),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            ) + fadeIn(),
            exit = shrinkVertically(
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            ) + fadeOut(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                task.subtasks.forEach { subtask ->
                    Text(
                        text = subtask.seatName + " · " +
                            hiveSubtaskStatusText(subtask.status),
                        fontSize = 13.sp,
                    )
                    Text(text = "$ " + subtask.command, fontSize = 12.sp)
                    if (subtask.stdout.isNotBlank()) {
                        Text(text = subtask.stdout.trim(), fontSize = 12.sp)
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

/** 席位/成员字标：Codex 用 >_，白泽用白，其余取首字。 */
private fun hiveSeatGlyph(seatName: String): String = when {
    seatName.startsWith("Codex") -> ">_"
    seatName.startsWith("白泽") -> "白"
    seatName.startsWith("DSH") -> "白"
    seatName.isBlank() -> "·"
    else -> seatName.take(1)
}

/** 子任务最后一条可读文本：输出优先，其次错误/状态/命令。 */
private fun hiveSubtaskLastText(
    subtask: io.github.mangi.eta.agent.hive.HiveSubtask,
): String {
    val out = subtask.stdout.trim().lineSequence().firstOrNull { it.isNotBlank() }
    if (!out.isNullOrBlank()) return out.trim()
    if (subtask.error.isNotBlank()) return subtask.error
    return when (subtask.status) {
        HiveSubtaskStatus.RUNNING -> "正在做：" + subtask.command
        HiveSubtaskStatus.WAITING_APPROVAL -> "等你审批：" + subtask.command
        HiveSubtaskStatus.PENDING -> "排队中：" + subtask.command
        else -> subtask.command
    }
}

/** 相对时间（照图一：9 秒前 / x 分钟前）。 */
private fun hiveTimeAgo(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    val diffSec = ((System.currentTimeMillis() - timestamp) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 5L -> "刚刚"
        diffSec < 60L -> "${diffSec} 秒前"
        diffSec < 3600L -> "${diffSec / 60L} 分钟前"
        diffSec < 86400L -> "${diffSec / 3600L} 小时前"
        else -> "${diffSec / 86400L} 天前"
    }
}

@Composable
private fun ApprovalCard(approval: HiveApproval, modifier: Modifier = Modifier) {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(24.dp),
                ambientColor = Color(0xFFB9C4E8),
                spotColor = Color(0xFFB9C4E8),
            )
            .clip(RoundedCornerShape(24.dp))
            .background(if (isDark) Color(0xFF232946) else Color.White)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = approval.seatName + " · " + stringResource(
                when (approval.reason) {
                    HiveApprovalReason.SENSITIVE -> R.string.hive_approval_sensitive
                    HiveApprovalReason.READ_ONLY_SEAT -> R.string.hive_approval_read_only
                    HiveApprovalReason.ASK_EACH -> R.string.hive_approval_ask_each
                },
            ) + if (approval.sensitiveLabel.isNotEmpty()) {
                "（" + approval.sensitiveLabel + "）"
            } else {
                ""
            },
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = approval.command,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(HiveAccent)
                    .clickable { HiveController.onIntent(HiveIntent.Approve(approval.id)) }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.hive_approve),
                    fontSize = 14.sp,
                    color = Color.White,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (isDark) Color(0xFF39427A) else Color(0xFFEDF0FA))
                    .clickable { HiveController.onIntent(HiveIntent.Reject(approval.id)) }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.hive_reject),
                    fontSize = 14.sp,
                    color = HiveAccent,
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
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(24.dp),
                ambientColor = Color(0xFFB9C4E8),
                spotColor = Color(0xFFB9C4E8),
            )
            .clip(RoundedCornerShape(24.dp))
            .background(if (isDark) Color(0xFF232946) else Color.White)
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = task.title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(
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
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
        )
            if (expanded) {
                task.subtasks.forEach { subtask ->
                    Column(
                        modifier = Modifier.padding(vertical = 4.dp),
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
