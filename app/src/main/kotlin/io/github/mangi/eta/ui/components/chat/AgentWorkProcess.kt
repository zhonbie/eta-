package io.github.mangi.eta.ui.components.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.overlay.toolDisplayName
import io.github.mangi.eta.agent.terminal.files.FileActivityPayload
import io.github.mangi.eta.ui.markdown.StreamingMarkdownState
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.SystemNoticeCode
import io.github.mangi.eta.ui.model.SystemNoticeMessageUi
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import io.github.mangi.eta.ui.model.ToolSummaryMessageUi
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.MemoryFunction
import top.yukonga.miuix.kmp.icon.symbol.MultiSelect
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.SharedMembers
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.rememberDrawPhasePulse
import io.github.mangi.eta.ui.components.rememberSteppedPhase
import io.github.mangi.eta.ui.components.color
import io.github.mangi.eta.ui.components.iconForTool
import io.github.mangi.eta.agent.subagent.AgentSubagentToolCatalog
import io.github.mangi.eta.agent.subagent.SubagentActivitySnapshot
import io.github.mangi.eta.ui.components.glassSurface
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.label
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 把连续的思考与工具调用收束为一张可展开的玻璃气泡卡：顶部是蓝紫渐变的
 * 「正在处理 / 已处理 · 第 N 步 · 主任务标题」，展开后是圆点 + 标签胶囊
 * （思考 / 工具 / 子任务）+ 标题 + 状态副行的标签行列表。所有工作过程
 * （含子智能体与普通思考/工具）统一进这张卡，不再有无壳形态。
 */
@Composable
internal fun AgentWorkProcess(
    id: String,
    messages: List<AgentChatMessageUi>,
    assistantOverlay: Boolean = false,
    onOpenBrowser: () -> Unit,
    currentBrowserMessageId: String?,
    retainedStreamingStates: Map<String, StreamingMarkdownState>,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) {
    val running = messages.any { message ->
        (message is ThinkingMessageUi && message.isStreaming) ||
            (message is ToolActivityMessageUi && message.status == ToolActivityStatusUi.Running) ||
            (message is SystemNoticeMessageUi && message.code == SystemNoticeCode.ModelRetry && message.running)
    }
    val steps = remember(messages) { messages.toWorkSteps() }
    // null 表示自动模式；用户点过之后只认手动选择。
    var manualExpanded by rememberSaveable(id) { mutableStateOf<Boolean?>(null) }
    val onExpandItem = LocalOnChatItemExpand.current

    // 以“是否仍是本轮末尾的工作过程”判定收起，而不是 running：思考结束到工具开始之间
    // running 会短暂为 false，按它收起会造成反复开合。展开态在组合期同步推导，与正文
    // 条目插入落在同一帧，不经 LaunchedEffect 晚一帧收起。语音浮层空间有限，自动模式不展开。
    val compactHistory = LocalAppearanceSettings.current.compactHistoryEnabled
    val bodyVisible = manualExpanded ?: (active && !assistantOverlay && !compactHistory)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (assistantOverlay) 16.dp else 20.dp, vertical = 2.dp)
            .glassSurface(cornerRadius = 24.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        AgentWorkHeader(
            messages = messages,
            working = active || running,
            expanded = bodyVisible,
            onClick = {
                val nextExpanded = !bodyVisible
                if (nextExpanded) onExpandItem()
                manualExpanded = nextExpanded
            },
        )
        AnimatedVisibility(
            visible = bodyVisible,
            enter = ExpandDownEnter,
            exit = CollapseUpExit,
        ) {
            Column(modifier = Modifier.padding(bottom = 6.dp)) {
                steps.forEachIndexed { index, step ->
                    key(step.key) {
                        AgentWorkStepNode(
                            step = step,
                            isLast = index == steps.lastIndex,
                            onOpenBrowser = onOpenBrowser,
                            currentBrowserMessageId = currentBrowserMessageId,
                            retainedStreamingStates = retainedStreamingStates,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentWorkHeader(
    messages: List<AgentChatMessageUi>,
    working: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val runningTool = messages.lastOrNull { message ->
        message is ToolActivityMessageUi && message.status == ToolActivityStatusUi.Running
    } as? ToolActivityMessageUi
    val activeRetry = messages.lastOrNull { message ->
        message is SystemNoticeMessageUi && message.code == SystemNoticeCode.ModelRetry && message.running
    } as? SystemNoticeMessageUi
    val summary = remember(messages) { messages.workSummary() }
    // 气泡外主体：写了文件时直接报「写入 N 个文件 · 编辑 X · +A -R」，不再只报思考/工具次数。
    val fileWrites = remember(messages) {
        messages.filterIsInstance<ToolActivityMessageUi>()
            .mapNotNull { FileActivityPayload.decode(it.command) }
            .filter { it.tool == "write_file" || it.tool == "edit_file" }
    }
    val fileSubject = if (fileWrites.isEmpty()) {
        null
    } else {
        val fileCount = fileWrites.map { it.path.ifBlank { it.fileName } }.distinct().size
        val added = fileWrites.sumOf { maxOf(it.addedLines, it.lineCount ?: 0) }
        val removed = fileWrites.sumOf { it.removedLines }
        val wroteLabel = stringResource(R.string.work_wrote_files, fileCount)
        val failedLabel = if (summary.failedCount > 0) {
            pluralStringResource(
                R.plurals.work_summary_failed,
                summary.failedCount,
                summary.failedCount,
            )
        } else {
            null
        }
        buildString {
            append(wroteLabel)
            if (fileCount == 1) {
                val only = fileWrites.last()
                if (only.fileName.isNotBlank()) append(" · ").append(only.fileName)
            }
            if (added > 0) append(" · +").append(added)
            if (removed > 0) append(" -").append(removed)
            if (failedLabel != null) append(" · ").append(failedLabel)
        }
    }
    val subagentCalls = messages.filterIsInstance<ToolActivityMessageUi>()
        .filter { it.toolName == AgentSubagentToolCatalog.TOOL_NAME }
    val subagentHeadline = if (subagentCalls.isEmpty()) {
        null
    } else {
        val focus = subagentCalls.lastOrNull {
            it.status == ToolActivityStatusUi.Running
        } ?: subagentCalls.last()
        val focusTitle = remember(focus.command, focus.argumentsSummary) {
            SubagentActivitySnapshot.decode(focus.command)?.description
                ?.takeIf { it.isNotBlank() }
                ?: focus.argumentsSummary.substringAfter(" · ").ifBlank {
                    focus.argumentsSummary
                }
        }
        stringResource(
            if (working) R.string.subagent_card_processing
            else R.string.subagent_card_processed,
            subagentCalls.size,
            focusTitle,
        )
    }
    // 主任务标题：子智能体沿用「subagent · 子任务名」，普通过程取当前/最近一步的
    // 动作（运行中）或整段汇总（已完成，含失败数，不丢信息）。
    val focusTitle = when {
        runningTool != null -> {
            val runningPayload = remember(runningTool.command) {
                FileActivityPayload.decode(runningTool.command)
            }
            if (runningPayload != null) {
                rememberFileActivityRowPresentation(
                    payload = runningPayload,
                    argumentsSummary = runningTool.argumentsSummary,
                    outcome = null,
                    running = true,
                    failed = false,
                ).title
            } else if (runningTool.isTerminalTool()) {
                extractTerminalFirstCommand(runningTool.command)?.let { cmd ->
                    "${toolDisplayName(runningTool.toolName)} · $cmd"
                } ?: runningTool.argumentsSummary.ifBlank { toolDisplayName(runningTool.toolName) }
            } else {
                runningTool.argumentsSummary.ifBlank { toolDisplayName(runningTool.toolName) }
            }
        }
        activeRetry != null -> rememberModelRetryStatusText(activeRetry)
        fileSubject != null -> fileSubject
        working -> stringResource(R.string.work_analyzing)
        else -> workSummaryText(summary)
    }
    val stepCount = (summary.thinkingCount + summary.toolCount).coerceAtLeast(1)
    val text = subagentHeadline ?: stringResource(
        if (working) R.string.work_card_processing else R.string.work_card_processed,
        stepCount,
        focusTitle,
    )
    val colors = MiuixTheme.colorScheme
    val mutedInk = colors.onSurfaceVariantSummary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = WorkRowHeight)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(WorkGutterWidth), contentAlignment = Alignment.Center) {
            val headerIcon = when {
                subagentHeadline != null -> MiuixIcons.Symbol.SharedMembers
                runningTool != null -> iconForTool(runningTool.toolName)
                activeRetry != null -> MiuixIcons.Symbol.Refresh
                working -> MiuixIcons.Symbol.MemoryFunction
                else -> MiuixIcons.Symbol.MultiSelect
            }
            Icon(
                painter = rememberSymbolPainter(headerIcon),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = workGradientStartColor(),
            )
        }
        Spacer(modifier = Modifier.width(WorkGutterGap))
        ShimmerText(
            text = text,
            active = working,
            style = MiuixTheme.textStyles.body2.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = mutedInk,
            gradient = workTitleGradient(),
            modifier = Modifier.weight(1f, fill = false),
        )
        ExpandChevron(
            expanded = expanded,
            contentDescription = stringResource(
                if (expanded) R.string.work_collapse else R.string.work_expand,
            ),
            modifier = Modifier.padding(start = 4.dp, end = 4.dp),
        )
    }
}

@Composable
private fun workSummaryText(summary: AgentWorkSummary): String {
    val parts = buildList {
        if (summary.thinkingCount > 0) {
            add(pluralStringResource(R.plurals.work_summary_thinking, summary.thinkingCount, summary.thinkingCount))
        }
        if (summary.toolCount > 0) {
            add(pluralStringResource(R.plurals.work_summary_tools, summary.toolCount, summary.toolCount))
        }
        if (summary.failedCount > 0) {
            add(pluralStringResource(R.plurals.work_summary_failed, summary.failedCount, summary.failedCount))
        }
    }
    return parts.joinToString(" · ").ifEmpty { stringResource(R.string.work_completed) }
}

@Composable
private fun AgentWorkStepNode(
    step: AgentWorkStep,
    isLast: Boolean,
    onOpenBrowser: () -> Unit,
    currentBrowserMessageId: String?,
    retainedStreamingStates: Map<String, StreamingMarkdownState>,
) {
    when (step) {
        is AgentWorkStep.ToolGroup -> WorkTimelineNode(
            tone = when {
                step.running -> WorkNodeTone.Running
                step.failedCount > 0 -> WorkNodeTone.Failed
                else -> WorkNodeTone.Done
            },
            isLast = isLast,
        ) {
            ToolGroupRow(group = step, onOpenBrowser = onOpenBrowser)
        }

        is AgentWorkStep.Single -> when (val message = step.message) {
            is ToolActivityMessageUi -> WorkTimelineNode(
                tone = message.status.nodeTone(),
                isLast = isLast,
            ) {
                ToolActivityRow(
                    message = message,
                    onOpenBrowser = onOpenBrowser,
                    showBrowserShortcut = message.id == currentBrowserMessageId,
                )
            }

            is ThinkingMessageUi -> WorkTimelineNode(
                tone = if (message.isStreaming) WorkNodeTone.Running else WorkNodeTone.Done,
                isLast = isLast,
            ) {
                ThinkingRow(
                    message = message,
                    retainedStreamingState = retainedStreamingStates[message.id],
                    compact = true,
                )
            }

            is ToolSummaryMessageUi -> WorkTimelineNode(
                tone = WorkNodeTone.Done,
                isLast = isLast,
            ) {
                ChatMessageItem(
                    message = message,
                    onSuggestionClick = {},
                    onRunTraceClick = {},
                    onOpenBrowser = onOpenBrowser,
                    showBrowserShortcut = false,
                    compact = true,
                )
            }

            is SystemNoticeMessageUi -> if (message.code == SystemNoticeCode.ModelRetry) {
                WorkTimelineNode(
                    tone = if (message.running) WorkNodeTone.Running else WorkNodeTone.Done,
                    isLast = isLast,
                ) {
                    ModelRetryInlineRow(message = message)
                }
            }

            else -> Unit
        }
    }
}

internal enum class WorkNodeTone { Running, Done, Failed }

internal fun ToolActivityStatusUi.nodeTone(): WorkNodeTone = when (this) {
    ToolActivityStatusUi.Running -> WorkNodeTone.Running
    ToolActivityStatusUi.Failed -> WorkNodeTone.Failed
    ToolActivityStatusUi.Success, ToolActivityStatusUi.Unknown -> WorkNodeTone.Done
}

/**
 * 标签行左侧的圆点槽位：运行中蓝点（呼吸）、失败红点、完成灰点，与标签胶囊
 * 一起构成参考图的行首。展开内容（思考小窗口、工具详情）仍在行内下方，
 * 不受圆点影响。
 */
@Composable
internal fun WorkTimelineNode(
    tone: WorkNodeTone,
    isLast: Boolean = true,
    connectTop: Boolean = true,
    content: @Composable () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .width(WorkGutterWidth)
                .height(WorkRowHeight),
            contentAlignment = Alignment.Center,
        ) {
            WorkNodeDot(tone = tone)
        }
        Spacer(modifier = Modifier.width(WorkGutterGap))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
internal fun WorkNodeDot(tone: WorkNodeTone) {
    val colors = MiuixTheme.colorScheme
    val pulse = rememberDrawPhasePulse(active = tone == WorkNodeTone.Running)
    Box(
        modifier = Modifier
            .size(7.dp)
            .graphicsLayer { alpha = pulse?.value ?: 1f }
            .clip(CircleShape)
            .background(
                when (tone) {
                    WorkNodeTone.Running -> workGradientStartColor()
                    WorkNodeTone.Failed -> StatusError
                    WorkNodeTone.Done -> colors.onSurfaceVariantActions.copy(alpha = 0.65f)
                },
            ),
    )
}

/**
 * 行首标签胶囊：思考 / 工具 / 子任务 / 重试统一形态。运行中蓝紫底、失败红底、
 * 完成中性底；浅色主题下底色用前景色低透明度叠加，保证可读。
 */
@Composable
internal fun WorkStepBadge(
    label: String,
    tone: WorkNodeTone,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val containerColor = when (tone) {
        WorkNodeTone.Running -> workGradientStartColor().copy(alpha = 0.16f)
        WorkNodeTone.Failed -> StatusError.copy(alpha = 0.12f)
        WorkNodeTone.Done -> colors.onSurface.copy(alpha = 0.08f)
    }
    val contentColor = when (tone) {
        WorkNodeTone.Running -> workGradientStartColor()
        WorkNodeTone.Failed -> StatusError
        WorkNodeTone.Done -> colors.onSurfaceVariantSummary
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = contentColor,
            maxLines = 1,
        )
    }
}

/** 主任务标题渐变起点色：深色用浅蓝、浅色用深蓝，保证两种主题都可读。 */
@Composable
internal fun workGradientStartColor(): Color =
    if (MiuixTheme.colorScheme.background.luminance() < 0.5f) {
        Color(0xFF8FB4FF)
    } else {
        Color(0xFF2F6BFF)
    }

/** 主任务标题蓝 → 紫渐变（深色照参考图的浅蓝紫，浅色加深保对比度）。 */
@Composable
internal fun workTitleGradient(): Brush =
    if (MiuixTheme.colorScheme.background.luminance() < 0.5f) {
        Brush.horizontalGradient(listOf(Color(0xFF8FB4FF), Color(0xFFB79CFF)))
    } else {
        Brush.horizontalGradient(listOf(Color(0xFF2F6BFF), Color(0xFF7C3AED)))
    }

/**
 * 进行中的标题用一道扫过的高光提示“正在发生”。高光在绘制阶段以 SrcAtop 叠在字形上，
 * 动画只使绘制失效；离屏层限定在这一行文字范围内。
 */
@Composable
internal fun ShimmerText(
    text: String,
    active: Boolean,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    gradient: Brush? = null,
) {
    val shimmerModifier = if (active) {
        val highlight = MiuixTheme.colorScheme.onSurface
        val progress = rememberSteppedPhase(1_600)
        Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // 系统关闭动画时只显示静态文字
                val phase = progress.value ?: return@drawWithContent
                val band = maxOf(size.width * 0.35f, 72.dp.toPx())
                val center = -band + (size.width + band * 2f) * phase
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, highlight, Color.Transparent),
                        startX = center - band,
                        endX = center + band,
                    ),
                    blendMode = BlendMode.SrcAtop,
                )
            }
    } else {
        Modifier
    }
    if (gradient != null) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(brush = gradient)) { append(text) }
            },
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier.then(shimmerModifier),
        )
    } else {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier.then(shimmerModifier),
        )
    }
}

@Composable
internal fun ExpandChevron(
    expanded: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "expand_chevron",
    )
    Icon(
        painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward),
        contentDescription = contentDescription,
        modifier = modifier
            .size(13.dp)
            .graphicsLayer { rotationZ = rotation },
        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
    )
}

/** 时间线标题行与节点槽位共用的几何尺寸，保证图标中心与首行文字中线对齐。 */
internal val WorkRowHeight: Dp = 30.dp
internal val WorkGutterWidth: Dp = 18.dp
internal val WorkGutterGap: Dp = 8.dp

/**
 * 用户点击展开列表中的折叠项（工作过程、思考或工具详情）时触发，
 * 让聊天列表立即释放底部自动跟底，避免展开块被拉到底部而向上顶飞。
 */
internal val LocalOnChatItemExpand = staticCompositionLocalOf<() -> Unit> { {} }

internal val ExpandDownEnter: EnterTransition = fadeIn(tween(160)) + expandVertically(
    animationSpec = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    ),
    expandFrom = Alignment.Top,
)

internal val CollapseUpExit: ExitTransition = fadeOut(tween(120)) + shrinkVertically(
    animationSpec = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    ),
    shrinkTowards = Alignment.Top,
)
