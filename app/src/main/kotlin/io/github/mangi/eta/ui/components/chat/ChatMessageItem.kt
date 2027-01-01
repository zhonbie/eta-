package io.github.mangi.eta.ui.components.chat

import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.imagegen.ImageGenToolCatalog
import io.github.mangi.eta.agent.model.AgentComposerMessageCodec
import io.github.mangi.eta.agent.overlay.toolDisplayName
import io.github.mangi.eta.data.model.ModelPricing
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.chat.composer.ChatSkillInvocationPillRow
import io.github.mangi.eta.ui.components.chat.composer.buildSentMentionAnnotatedText
import io.github.mangi.eta.ui.layout.rememberIsWideScreen
import io.github.mangi.eta.ui.markdown.EditorialLineHeightStyle
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.LocalCodeQuickAsk
import io.github.mangi.eta.ui.markdown.StaticMarkdown
import io.github.mangi.eta.ui.markdown.StreamingMarkdown
import io.github.mangi.eta.ui.markdown.StreamingMarkdownState
import io.github.mangi.eta.ui.markdown.THINKING_LINE_HEIGHT_SP
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.CacheUsageDiagnostics
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.ComposerSentMentionHighlightUi
import io.github.mangi.eta.ui.model.ComposerSentSkillPillUi
import io.github.mangi.eta.ui.model.RunTraceMessageUi
import io.github.mangi.eta.ui.model.SuggestionChipsMessageUi
import io.github.mangi.eta.ui.model.SystemNoticeCode
import io.github.mangi.eta.ui.model.SystemNoticeMessageUi
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.TokenUsageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolSummaryMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import io.github.mangi.eta.ui.components.SpeechReadAloudButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.RichTooltip
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TooltipAnchorPosition
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.basic.TooltipDefaults
import top.yukonga.miuix.kmp.basic.rememberTooltipState
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.EditSelection
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.eta.ui.components.ChatImagePreviewer
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.glassSurface
import io.github.mangi.eta.ui.components.color
import io.github.mangi.eta.ui.components.iconForTool
import io.github.mangi.eta.ui.components.label
import io.github.mangi.eta.ui.components.pulseAlpha
import io.github.mangi.eta.ui.components.rememberDrawPhasePulse
import io.github.mangi.eta.ui.components.rememberSteppedPhase
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private val chatImageBitmapCache = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
        (value.width * value.height * 4).coerceAtLeast(1)
}

@Composable
internal fun rememberDataUrlBitmap(dataUrl: String): ImageBitmap? =
    rememberChatImageBitmap(source = dataUrl, maxDimensionPx = 1600)

/**
 * 统一聊天图片解码器：
 * - `data:image/...;base64,...` 同步命中/写入 LRU 缓存，保持现有用户预览图零首帧闪烁；
 * - 本地原图文件（含 AI 生图 1K~4K 高清图）在 IO 线程按 [maxDimensionPx] 采样解码，避免主线程卡顿与 OOM。
 */
@Composable
internal fun rememberChatImageBitmap(
    source: String,
    maxDimensionPx: Int = 1600,
): ImageBitmap? {
    val cacheKey = remember(source, maxDimensionPx) { "$maxDimensionPx|$source" }
    val cached = remember(cacheKey) {
        chatImageBitmapCache.get(cacheKey)
            ?: if (source.startsWith("data:", ignoreCase = true)) {
                decodeDataUrlBitmap(source)?.also { chatImageBitmapCache.put(cacheKey, it) }
            } else {
                null
            }
    }
    var asyncBitmap by remember(cacheKey) { mutableStateOf(cached) }
    LaunchedEffect(cacheKey) {
        if (asyncBitmap != null || source.isBlank() || source.startsWith("data:", ignoreCase = true)) return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) {
            decodeLocalFileBitmap(source, maxDimensionPx)
        }
        if (decoded != null) {
            chatImageBitmapCache.put(cacheKey, decoded)
            asyncBitmap = decoded
        }
    }
    return asyncBitmap
}

internal fun decodeDataUrlBitmap(dataUrl: String): ImageBitmap? {
    val base64 = dataUrl.substringAfter("base64,", "")
    if (base64.isBlank()) return null
    return runCatching {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

private fun decodeLocalFileBitmap(source: String, maxDimensionPx: Int): ImageBitmap? {
    val file = File(source.removePrefix("file://").trim())
    if (!file.isFile) return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        val limit = maxDimensionPx.coerceAtLeast(256)
        while ((w / sample) > limit || (h / sample) > limit) {
            sample *= 2
        }
        BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )?.asImageBitmap()
    }.getOrNull()
}

/**
 * 等待首个文本片段时的轻量反馈。
 */
@Composable
fun AITypingIndicator(modifier: Modifier = Modifier) {
    val phase = rememberSteppedPhase(TypingDotsPeriodMs)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val offset = index * 150f / TypingDotsPeriodMs
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .graphicsLayer { alpha = phase.value?.let { pulseAlpha((it - offset + 1f) % 1f, minAlpha = 0.3f) } ?: 1f }
                    .background(MiuixTheme.colorScheme.onSurfaceVariantSummary, CircleShape)
            )
        }
    }
}

private const val TypingDotsPeriodMs = 1_200

/**
 * 两参入口（候选2）：一行投影 + 回调集合。内部委托旧入口，渲染分支不变；
 * 新调用方优先用这个，旧入口保留给尚未迁移的调用点。
 */
@Composable
internal fun ChatMessageItem(row: MessageRowUi, actions: MessageRowActions) {
    val options = row.options
    ChatMessageItem(
        message = row.message,
        onSuggestionClick = actions.onSuggestionClick,
        onRunTraceClick = actions.onRunTraceClick,
        onOpenBrowser = actions.onOpenBrowser,
        showBrowserShortcut = options.showBrowserShortcut,
        modifier = options.modifier,
        compact = options.compact,
        assistantOverlay = options.assistantOverlay,
        retainedStreamingState = options.retainedStreamingState,
        showCopyAction = options.showCopyAction,
        showMessageActions = options.showMessageActions,
        showBranchAction = options.showBranchAction,
        messageActionsEnabled = options.messageActionsEnabled,
        isEditing = options.isEditing,
        onEditMessage = actions.onEditMessage,
        onDeleteMessage = actions.onDeleteMessage,
        onRegenerateMessage = actions.onRegenerateMessage,
        onBranchMessage = actions.onBranchMessage,
        onSelectReplyCandidate = actions.onSelectReplyCandidate,
        onEditGeneratedImage = actions.onEditGeneratedImage,
        modelId = options.modelId,
        modelDisplayName = options.modelDisplayName,
        isFinalResult = options.isFinalResult,
        showModelWithoutUsage = options.showModelWithoutUsage,
    )
}

@Composable
internal fun ChatMessageItem(
    message: AgentChatMessageUi,
    onSuggestionClick: (String) -> Unit,
    onRunTraceClick: () -> Unit,
    onOpenBrowser: () -> Unit,
    showBrowserShortcut: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    assistantOverlay: Boolean = false,
    retainedStreamingState: StreamingMarkdownState? = null,
    showCopyAction: Boolean = true,
    showMessageActions: Boolean = false,
    showBranchAction: Boolean = false,
    messageActionsEnabled: Boolean = true,
    isEditing: Boolean = false,
    onEditMessage: (String) -> Unit = {},
    onDeleteMessage: (String) -> Unit = {},
    onRegenerateMessage: (String) -> Unit = {},
    onBranchMessage: (String) -> Unit = {},
    onSelectReplyCandidate: (String, Int) -> Unit = { _, _ -> },
    onEditGeneratedImage: ((String) -> Unit)? = null,
    // 会话当前模型（用于最终结果下方小字的模型名与费用估算）；拿不到时传 null，小字省略模型段。
    modelId: String? = null,
    modelDisplayName: String? = null,
    // 是否为本轮最终结果消息；只有最终结果下方显示 token/费用小字。
    isFinalResult: Boolean = false,
    showModelWithoutUsage: Boolean = false,
) {
    when (message) {
        is UserMessageUi -> UserMessageBubble(
            message = message,
            assistantOverlay = assistantOverlay,
            actionsEnabled = messageActionsEnabled,
            isEditing = isEditing,
            onEdit = { onEditMessage(message.id) },
            onDelete = { onDeleteMessage(message.id) },
            modifier = modifier,
        )
        is AgentMessageUi -> AgentMessageBlock(
            message = message,
            allowSpeech = true,
            assistantOverlay = assistantOverlay,
            retainedStreamingState = retainedStreamingState,
            showCopyAction = showCopyAction,
            showMessageActions = showMessageActions,
            showBranchAction = showBranchAction,
            onBranch = { onBranchMessage(message.id) },
            messageActionsEnabled = messageActionsEnabled,
            onDelete = { onDeleteMessage(message.id) },
            onRegenerate = { onRegenerateMessage(message.id) },
            onEdit = { onEditMessage(message.id) },
            onSelectCandidate = { onSelectReplyCandidate(message.id, it) },
            modelId = modelId,
            modelDisplayName = modelDisplayName,
            isFinalResult = isFinalResult,
            showModelWithoutUsage = showModelWithoutUsage,
            onSuggestionClick = onSuggestionClick,
            modifier = modifier,
        )
        is SystemNoticeMessageUi -> when (message.code) {
            SystemNoticeCode.ContextCompaction ->
                ContextCompactionMarker(message = message, modifier = modifier)
            SystemNoticeCode.ModelRetry ->
                ModelRetryStandaloneRow(
                    message = message,
                    assistantOverlay = assistantOverlay,
                    modifier = modifier,
                )
            else -> AgentMessageBlock(
                message = AgentMessageUi(
                    id = message.id,
                    content = buildString {
                        append(
                            stringResource(
                                when (message.code) {
                                    SystemNoticeCode.Stopped -> R.string.system_notice_stopped
                                    SystemNoticeCode.EmptyResult -> R.string.system_notice_empty_result
                                    SystemNoticeCode.ContextCompaction -> R.string.context_compaction
                                    SystemNoticeCode.ModelRetry -> R.string.system_notice_model_retry
                                    SystemNoticeCode.RuntimeFailed -> R.string.system_notice_runtime_failed
                                    SystemNoticeCode.Interrupted -> R.string.system_notice_interrupted
                                },
                            ),
                        )
                        message.detail?.takeIf(String::isNotBlank)?.let { detail ->
                            append("\n\n")
                            append(detail)
                        }
                    },
                    renderMarkdown = false,
                ),
                assistantOverlay = false,
                retainedStreamingState = null,
                showCopyAction = showCopyAction,
                showMessageActions = showMessageActions,
                regenerateTooltip = stringResource(R.string.action_retry),
                regenerateContentDescription = stringResource(R.string.action_retry),
                messageActionsEnabled = messageActionsEnabled,
                onDelete = { onDeleteMessage(message.id) },
                onRegenerate = { onRegenerateMessage(message.id) },
                modifier = modifier,
            )
        }
        is ThinkingMessageUi -> ThinkingRow(
            message = message,
            retainedStreamingState = retainedStreamingState,
            modifier = modifier,
            compact = compact,
        )
        is RunTraceMessageUi -> RunTraceRow(message = message, onClick = onRunTraceClick, modifier = modifier)
        is ToolActivityMessageUi -> if (message.toolName == ImageGenToolCatalog.TOOL_NAME) {
            GeneratedImageMessageCard(
                message = message,
                assistantOverlay = assistantOverlay,
                onEditImage = onEditGeneratedImage,
                modifier = modifier,
            )
        } else {
            ToolActivityInline(
                message = message,
                onOpenBrowser = onOpenBrowser,
                showBrowserShortcut = showBrowserShortcut,
                modifier = modifier,
                compact = compact,
            )
        }
        is ToolSummaryMessageUi -> ToolSummaryInline(message = message, modifier = modifier, compact = compact)
        is SuggestionChipsMessageUi -> SuggestionChipsRow(message = message, onSuggestionClick = onSuggestionClick, modifier = modifier)
    }
}

// ── 用户消息：轻盈美观气泡 ──────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserMessageBubble(
    message: UserMessageUi,
    assistantOverlay: Boolean,
    actionsEnabled: Boolean,
    isEditing: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val tooltipState = rememberTooltipState(isPersistent = true)
    var showSelectTextSheet by rememberSaveable(message.id) { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(actionsEnabled) {
        if (!actionsEnabled) {
            tooltipState.dismiss()
        }
    }
    LaunchedEffect(tooltipState) {
        snapshotFlow { tooltipState.isVisible }.collect { visible ->
            if (visible) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    val visiblePrompt = remember(message.content) {
        AgentComposerMessageCodec.parse(message.content)
    }
    val sentSkills = remember(visiblePrompt.explicitSkills) {
        visiblePrompt.explicitSkills.map { skill ->
            ComposerSentSkillPillUi(
                skillId = skill.skillId,
                skillName = skill.skillName,
                description = skill.description,
                source = skill.source,
            )
        }
    }
    val sentMentions = remember(visiblePrompt.mentionHighlights) {
        visiblePrompt.mentionHighlights.map { highlight ->
            ComposerSentMentionHighlightUi(
                start = highlight.start,
                end = highlight.end,
                label = highlight.label,
            )
        }
    }
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val overlayBubbleColor = if (isDark) Color(0xFF37393D) else Color(0xFFE5E7EA)
    val imagePreviewer = LocalChatImagePreviewer.current
    val hasTextBubble = sentSkills.isNotEmpty() || visiblePrompt.request.isNotBlank()
    val canCopy = message.content.isNotBlank()
    val canSelectText = visiblePrompt.request.isNotBlank()
    val primaryColor = MiuixTheme.colorScheme.primary
    val formattedRequest = remember(visiblePrompt.request, sentMentions, primaryColor, isDark) {
        buildSentMentionAnnotatedText(
            text = visiblePrompt.request,
            highlights = sentMentions,
            accentColor = primaryColor,
            isDark = isDark,
        )
    }
    val bubbleContent: @Composable () -> Unit = {
        if (sentSkills.isNotEmpty()) {
            ChatSkillInvocationPillRow(
                skills = sentSkills,
                modifier = Modifier.padding(
                    bottom = if (visiblePrompt.request.isNotBlank()) 8.dp else 0.dp,
                ),
            )
        }
        if (visiblePrompt.request.isNotBlank()) {
            // 不在气泡内直接包裹 SelectionContainer，避免长按同时触发 TooltipBox 与系统文本选择工具栏。
            Text(
                text = formattedRequest,
                style = MiuixTheme.textStyles.body1.copy(
                    lineHeight = 23.sp,
                    lineHeightStyle = EditorialLineHeightStyle,
                ),
                color = if (assistantOverlay) {
                    MiuixTheme.colorScheme.onSurface
                } else {
                    MiuixTheme.colorScheme.onSurfaceContainer
                },
            )
        }
        if (message.isEdited) {
            Text(
                text = stringResource(R.string.ui_edited_c36776),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = if (assistantOverlay) 16.dp else 20.dp,
                end = if (assistantOverlay) 16.dp else 20.dp,
                top = if (assistantOverlay) 4.dp else 16.dp,
                bottom = if (assistantOverlay) 4.dp else 6.dp,
            ),
        horizontalArrangement = Arrangement.End,
    ) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                positioning = TooltipAnchorPosition.Below,
            ),
            tooltip = {
                RichTooltip(insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (canCopy) {
                            MessageTooltipAction(
                                icon = MiuixIcons.Symbol.Copy,
                                label = stringResource(R.string.ui_copy_4edd1d),
                                onClick = {
                                    @Suppress("DEPRECATION")
                                    clipboardManager.setText(AnnotatedString(message.content))
                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                    tooltipState.dismiss()
                                },
                            )
                        }
                        if (canSelectText) {
                            MessageTooltipAction(
                                icon = MiuixIcons.Symbol.EditSelection,
                                label = stringResource(R.string.chat_select_text),
                                onClick = {
                                    tooltipState.dismiss()
                                    showSelectTextSheet = true
                                },
                            )
                        }
                        MessageTooltipAction(
                            icon = MiuixIcons.Symbol.Edit,
                            label = stringResource(R.string.ui_edit_a7f814),
                            onClick = {
                                tooltipState.dismiss()
                                onEdit()
                            },
                        )
                        MessageTooltipAction(
                            icon = MiuixIcons.Symbol.Delete,
                            label = stringResource(R.string.ui_delete_3755f5),
                            onClick = {
                                tooltipState.dismiss()
                                onDelete()
                            },
                        )
                    }
                }
            },
            state = tooltipState,
            focusable = true,
            enableUserInput = actionsEnabled,
        ) {
            val maxBubbleWidth = if (assistantOverlay) 248.dp else if (rememberIsWideScreen()) 520.dp else 316.dp
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (message.images.isNotEmpty()) {
                    UserMessageImages(
                        messageId = message.id,
                        images = message.images,
                        assistantOverlay = assistantOverlay,
                        highlightBorder = isEditing && !hasTextBubble,
                        highlightColor = MiuixTheme.colorScheme.primary,
                        previewer = imagePreviewer.takeUnless { assistantOverlay },
                    )
                }
                if (visiblePrompt.fileReferences.isNotEmpty()) {
                    SentFileReferenceFlow(
                        references = visiblePrompt.fileReferences,
                        assistantOverlay = assistantOverlay,
                        overlaySurfaceColor = overlayBubbleColor,
                        highlightBorder = isEditing && !hasTextBubble,
                        highlightColor = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.widthIn(max = maxBubbleWidth),
                    )
                }
                if (hasTextBubble) {
                    val bubbleShape = if (assistantOverlay) OverlayUserBubbleShape else UserBubbleShape
                    Column(
                        modifier = Modifier
                            .widthIn(max = maxBubbleWidth)
                            // 玻璃化界面：用户气泡是非对称收角，glassPanel 只支持统一圆角，
                            // 故走轻量档（半透明渐变+顶部高光+高光描边，背景图透出）；
                            // AI 气泡为统一圆角，走实时背景模糊档。
                            // 悬浮助手 overlay 保持原实色，保证小窗可读性。
                            .glassSurface(
                                enabled = LocalAppearanceSettings.current.glassUiEnabled &&
                                    !assistantOverlay,
                                cornerRadius = 22.dp,
                                shape = bubbleShape,
                                backdrop = null,
                                containerColor = if (assistantOverlay) {
                                    overlayBubbleColor
                                } else {
                                    MiuixTheme.colorScheme.surfaceContainer
                                },
                            )
                            .then(
                                if (isEditing) {
                                    Modifier.border(
                                        width = 1.dp,
                                        color = MiuixTheme.colorScheme.primary,
                                        shape = bubbleShape,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .padding(
                                horizontal = if (assistantOverlay) 14.dp else 16.dp,
                                vertical = if (assistantOverlay) 9.dp else 10.5.dp,
                            ),
                    ) {
                        bubbleContent()
                    }
                } else if (message.isEdited) {
                    Text(
                        text = stringResource(R.string.ui_edited_c36776),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }

    if (canSelectText) {
        SelectMessageTextSheet(
            show = showSelectTextSheet,
            text = visiblePrompt.request,
            onDismiss = { showSelectTextSheet = false },
        )
    }
}

@Composable
private fun SelectMessageTextSheet(
    show: Boolean,
    text: String,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val maxSheetHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.72f
    GlassBottomSheet(
        show = show,
        backdrop = currentGlassOverlayBackdrop(),
        progressiveBlur = LocalAppearanceSettings.current.progressiveBlurEnabled,
        title = stringResource(R.string.chat_select_text),
        onDismissRequest = onDismiss,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .navigationBarsPadding()
                .padding(top = 4.dp, bottom = 24.dp),
        ) {
            SelectionContainer {
                Text(
                    text = text,
                    style = MiuixTheme.textStyles.body1.copy(
                        lineHeight = 25.sp,
                        lineHeightStyle = EditorialLineHeightStyle,
                    ),
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** 单行时左侧呈完整半胶囊弧度，右下角保留利落的 4dp 对话收角。 */
private val UserBubbleShape = RoundedCornerShape(
    topStart = 22.dp,
    topEnd = 22.dp,
    bottomEnd = 4.dp,
    bottomStart = 22.dp,
)

private val OverlayUserBubbleShape = RoundedCornerShape(
    topStart = 14.dp,
    topEnd = 14.dp,
    bottomEnd = 4.dp,
    bottomStart = 14.dp,
)

/**
 * 用户消息的图片附件独立于文字气泡右对齐排布，避免单张缩略图撑在宽文字气泡左上角留出大片空白。
 * 单图按原图比例自适应尺寸，多图采用紧凑圆角图组，点击进入全屏预览。
 */
@Composable
private fun UserMessageImages(
    messageId: String,
    images: List<String>,
    assistantOverlay: Boolean,
    highlightBorder: Boolean,
    highlightColor: Color,
    previewer: ChatImagePreviewer?,
) {
    val outlineColor = MiuixTheme.colorScheme.outline.copy(alpha = 0.55f)
    val borderWidth = if (highlightBorder) 1.dp else 0.5.dp
    val borderColor = if (highlightBorder) highlightColor else outlineColor
    val single = images.size == 1
    val cornerRadius = when {
        assistantOverlay -> 10.dp
        single -> 16.dp
        else -> 14.dp
    }
    // 普通 HashMap 只在点击瞬间或飞行绘制时读取，列表滚动更新坐标不触发任何组合状态写入。
    val itemBounds = remember(messageId) { HashMap<Int, Rect>() }
    val itemBitmaps = remember(messageId) { HashMap<Int, ImageBitmap>() }

    if (single) {
        val bitmap = rememberDataUrlBitmap(images[0]) ?: return
        itemBitmaps[0] = bitmap
        val rawRatio = bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f)
        val ratio = rawRatio.coerceIn(0.54f, 1.85f)
        val maxW = when {
            assistantOverlay -> 152.dp
            ratio > 1.15f -> 204.dp
            else -> 176.dp
        }
        val maxH = if (assistantOverlay) 176.dp else 216.dp
        val (cardW, cardH) = if (maxW / ratio <= maxH) {
            maxW to (maxW / ratio)
        } else {
            (maxH * ratio) to maxH
        }
        UserMessageImageCard(
            bitmap = bitmap,
            width = cardW,
            height = cardH,
            cornerRadius = cornerRadius,
            assistantOverlay = assistantOverlay,
            borderWidth = borderWidth,
            borderColor = borderColor,
            isHiddenInViewer = { previewer?.isPresenting(messageId, 0) == true },
            onBoundsChanged = { itemBounds[0] = it },
            onClick = previewer?.let { viewer ->
                {
                    viewer.open(
                        images = images,
                        initialIndex = 0,
                        groupKey = messageId,
                        sourceBoundsProvider = { itemBounds[it] },
                        placeholderBitmapProvider = { itemBitmaps[it] },
                        sourceCornerRadius = cornerRadius,
                    )
                }
            },
        )
        return
    }

    val twoUp = images.size == 2
    val cardW = when {
        assistantOverlay && twoUp -> 94.dp
        assistantOverlay -> 80.dp
        twoUp -> 118.dp
        else -> 98.dp
    }
    val cardH = when {
        assistantOverlay && twoUp -> 118.dp
        assistantOverlay -> 100.dp
        twoUp -> 148.dp
        else -> 124.dp
    }
    val maxBubbleWidth = if (assistantOverlay) 248.dp else if (rememberIsWideScreen()) 520.dp else 316.dp
    val rowModifier = if (images.size > 2) {
        Modifier
            .widthIn(max = maxBubbleWidth)
            .horizontalScroll(rememberScrollState())
    } else {
        Modifier
    }
    Row(
        modifier = rowModifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        images.forEachIndexed { index, dataUrl ->
            val bitmap = rememberDataUrlBitmap(dataUrl) ?: return@forEachIndexed
            itemBitmaps[index] = bitmap
            UserMessageImageCard(
                bitmap = bitmap,
                width = cardW,
                height = cardH,
                cornerRadius = cornerRadius,
                assistantOverlay = assistantOverlay,
                borderWidth = borderWidth,
                borderColor = borderColor,
                isHiddenInViewer = { previewer?.isPresenting(messageId, index) == true },
                onBoundsChanged = { itemBounds[index] = it },
                onClick = previewer?.let { viewer ->
                    {
                        viewer.open(
                            images = images,
                            initialIndex = index,
                            groupKey = messageId,
                            sourceBoundsProvider = { itemBounds[it] },
                            placeholderBitmapProvider = { itemBitmaps[it] },
                            sourceCornerRadius = cornerRadius,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun UserMessageImageCard(
    bitmap: ImageBitmap,
    width: Dp,
    height: Dp,
    cornerRadius: Dp,
    assistantOverlay: Boolean,
    borderWidth: Dp,
    borderColor: Color,
    isHiddenInViewer: () -> Boolean,
    onBoundsChanged: (Rect) -> Unit,
    onClick: (() -> Unit)?,
) {
    val clickModifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .onGloballyPositioned { coords ->
                if (coords.isAttached) onBoundsChanged(coords.boundsInWindow())
            }
            .graphicsLayer {
                alpha = if (isHiddenInViewer()) 0f else 1f
            }
            .then(
                if (assistantOverlay) {
                    val shape = RoundedCornerShape(cornerRadius)
                    Modifier
                        .clip(shape)
                        .background(MiuixTheme.colorScheme.surfaceContainer, shape)
                        .border(borderWidth, borderColor, shape)
                } else {
                    Modifier.squircleSurface(
                        color = MiuixTheme.colorScheme.surfaceContainer,
                        cornerRadius = cornerRadius,
                    )
                },
            )
            .then(clickModifier),
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = stringResource(
                if (onClick != null) R.string.chat_view_image else R.string.chat_image_attachment,
            ),
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        if (!assistantOverlay) {
            // squircleBorder 在 onDrawBehind 中绘制，置于前景层才能叠在位图之上收边。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .squircleBorder(width = borderWidth, color = borderColor, cornerRadius = cornerRadius),
            )
        }
    }
}

@Composable
private fun MessageTooltipAction(
    icon: VariableSymbol,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = rememberSymbolPainter(icon),
            // 下方文字已经命名该操作，图标不再重复朗读。
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

// ── Agent 结果 ───────────────────────────────────────────────────────

@Composable
private fun AgentMessageBlock(
    message: AgentMessageUi,
    allowSpeech: Boolean = false,
    assistantOverlay: Boolean = false,
    retainedStreamingState: StreamingMarkdownState?,
    showCopyAction: Boolean,
    showMessageActions: Boolean,
    showBranchAction: Boolean = false,
    onBranch: () -> Unit = {},
    regenerateTooltip: String = stringResource(R.string.ui_regenerate_2e1905),
    regenerateContentDescription: String = stringResource(R.string.ui_regenerate_reply_84a7d9),
    messageActionsEnabled: Boolean,
    onDelete: () -> Unit,
    onRegenerate: () -> Unit,
    onEdit: () -> Unit = {},
    onSelectCandidate: (Int) -> Unit = {},
    modelId: String? = null,
    modelDisplayName: String? = null,
    isFinalResult: Boolean = false,
    showModelWithoutUsage: Boolean = false,
    onSuggestionClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    var copied by remember(message.id) { mutableStateOf(false) }
    val keepStreamingMarkdown = remember(message.id) { message.isStreaming }
    DisposableEffect(retainedStreamingState) {
        retainedStreamingState?.attachContent()
        onDispose { retainedStreamingState?.detachContent() }
    }
    var streamingRevealComplete by remember(message.id) {
        mutableStateOf(!keepStreamingMarkdown)
    }
    // 渲染会话由列表层按 message.id 持有，item 滚出视口被销毁后滑回时复用同一
    // 会话；没有外部持有者时（如嵌套条目）退回组合内 remember，行为与之前一致。
    val streamingState = if (keepStreamingMarkdown) {
        retainedStreamingState ?: remember(message.id) { StreamingMarkdownState() }
    } else {
        null
    }
    val completedDocument = (streamingState ?: retainedStreamingState)
        ?.snapshot?.completedDocumentFor(message.content)
    val revealComplete = streamingRevealComplete && !message.isStreaming &&
        (streamingState == null || completedDocument != null)
    LaunchedEffect(retainedStreamingState, revealComplete, message.content) {
        retainedStreamingState?.revealedContent = message.content.takeIf { revealComplete }
    }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_400)
            copied = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = if (assistantOverlay) 16.dp else 20.dp,
                end = if (assistantOverlay) 16.dp else 20.dp,
                top = 4.dp,
                bottom = 6.dp,
            ),
    ) {
        // AI 正文液态玻璃气泡：glassSurface 默认采样根层背景专用 backdrop
        // 做真实模糊（背景层不含前景，不自引用、不激活场景录制）；
        // 圆角 22 与用户气泡一致；玻璃开关关闭时自动回退实色卡片。
        // 悬浮助手 overlay 保持原无容器排版，保证小窗可读性。
        // 代码块/表格的横向滚动在气泡内边距之内进行，不受容器裁剪影响。
        Box(
            modifier = if (assistantOverlay || (message.content.isBlank() && !message.isStreaming)) {
                // overlay 或空正文（非流式）不画气泡，避免留一个空玻璃框。
                Modifier.fillMaxWidth()
            } else {
                Modifier
                    .fillMaxWidth()
                    .glassSurface(
                        cornerRadius = 22.dp,
                        containerColor = MiuixTheme.colorScheme.surfaceContainer,
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            },
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalCodeQuickAsk provides onSuggestionClick,
            ) {
            when {
                message.content.isBlank() && message.isStreaming -> {
                    AITypingIndicator(
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                streamingState != null && !revealComplete -> {
                    StreamingMarkdown(
                        state = streamingState,
                        content = message.content,
                        isStreaming = message.isStreaming,
                        tone = MarkdownTone.Answer,
                        onRevealCompleteChange = { streamingRevealComplete = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                message.renderMarkdown -> {
                    SelectionContainer {
                        StaticMarkdown(
                            content = message.content,
                            tone = MarkdownTone.Answer,
                            parsed = completedDocument,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                message.content.isNotBlank() -> {
                    SelectionContainer {
                        Text(
                            text = message.content,
                            style = MiuixTheme.textStyles.body1.copy(
                                lineHeight = 25.sp,
                                lineHeightStyle = EditorialLineHeightStyle,
                            ),
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            }
        }

        // 仅在最终结果下显示该轮的模型和用量。
        if (isFinalResult && !assistantOverlay && !message.isStreaming) {
            if (message.usage != null || (showModelWithoutUsage && modelDisplayName != null)) {
                AgentUsageCaption(
                    usage = message.usage ?: TokenUsageUi(),
                    modelId = modelId,
                    modelDisplayName = modelDisplayName,
                    modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = !message.isStreaming &&
                message.sources.isNotEmpty() &&
                revealComplete,
            enter = fadeIn(tween(160)) + expandVertically(tween(160), expandFrom = Alignment.Top),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(120), shrinkTowards = Alignment.Top),
        ) {
            MessageSourcesPill(
                messageId = message.id,
                sources = message.sources,
                modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
            )
        }

        // 回答显现完成后才出现操作行；淡入展开避免贴底滚动时整页突然跳动一行高度。
        AnimatedVisibility(
            visible = showCopyAction &&
                !message.isStreaming &&
                message.content.isNotBlank() &&
                revealComplete,
            enter = fadeIn(tween(160)) + expandVertically(tween(160), expandFrom = Alignment.Top),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(120), shrinkTowards = Alignment.Top),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // 抵消首个按钮的内部水平留白，使图标与上方正文及工作过程图标共用左侧中心线。
                    .offset(x = -AnswerActionCenterOffset)
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AnswerActionButton(
                    icon = if (copied) ChatActionIcons.Check else ChatActionIcons.Copy,
                    contentDescription = stringResource(
                        if (copied) R.string.copy_copied else R.string.copy_answer,
                    ),
                    onClick = {
                        @Suppress("DEPRECATION")
                        clipboardManager.setText(AnnotatedString(message.content))
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        copied = true
                    },
                    tint = if (copied) MiuixTheme.colorScheme.primary else null,
                )
                if (allowSpeech) SpeechReadAloudButton(message.id, message.content)
                if (showMessageActions) {
                    if (message.characterEditable) {
                        TooltipBox(
                            text = stringResource(R.string.chat_edit_character_reply),
                            enabled = messageActionsEnabled,
                        ) {
                            AnswerActionButton(
                                icon = ChatActionIcons.Edit,
                                contentDescription = stringResource(R.string.chat_edit_character_reply),
                                onClick = onEdit,
                                enabled = messageActionsEnabled,
                            )
                        }
                    }
                    TooltipBox(text = regenerateTooltip, enabled = messageActionsEnabled) {
                        AnswerActionButton(
                            icon = ChatActionIcons.Refresh,
                            contentDescription = regenerateContentDescription,
                            onClick = onRegenerate,
                            enabled = messageActionsEnabled,
                        )
                    }
                    TooltipBox(text = stringResource(R.string.ui_delete_3755f5), enabled = messageActionsEnabled) {
                        AnswerActionButton(
                            icon = ChatActionIcons.Trash,
                            contentDescription = stringResource(R.string.ui_delete_this_conversation_3f351b),
                            onClick = onDelete,
                            enabled = messageActionsEnabled,
                        )
                    }
                    if (showBranchAction) {
                        TooltipBox(text = stringResource(R.string.conversation_branch)) {
                            AnswerActionButton(
                                icon = ChatActionIcons.Branch,
                                contentDescription = stringResource(R.string.conversation_branch),
                                onClick = onBranch,
                                enabled = messageActionsEnabled,
                            )
                        }
                    }
                    if (!assistantOverlay && message.usage != null && message.usage.hasPerformanceStats) {
                        TurnStatsPill(
                            usage = message.usage,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                    if (message.characterEditable && message.candidateCount > 1) {
                        Spacer(Modifier.weight(1f))
                        CandidateSwitcher(
                            selected = message.selectedCandidate,
                            count = message.candidateCount,
                            enabled = messageActionsEnabled,
                            onSelect = onSelectCandidate,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 最终结果气泡下方的小字一行：`模型名 · 输入 X · 输出 Y · 缓存 Z · 约 ¥0.0000（估算）`。
 *
 * - token 取消息 usage 的现有字段；字段为 null（或缓存为 0）时省略对应段，
 *   但已有其他用量而输出缺失时显示“输出 —”，断流估算的输出标注“（估算）”；
 *   三段皆无时整行不显示。
 * - 模型名优先显示名、其次 modelId；两者都拿不到时省略模型段，不编造。
 * - 费用按 [ModelPricing] 估算（自定义单价优先于内置公开价）；查不到单价时
 *   只显示模型与 token，不显示金额。
 */
@Composable
private fun AgentUsageCaption(
    usage: TokenUsageUi,
    modelId: String?,
    modelDisplayName: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val estimate = remember(context, modelId, usage.inputTokens, usage.outputTokens, usage.cachedTokens) {
        ModelPricing.estimateCost(
            context = context,
            modelId = modelId,
            inputTokens = usage.inputTokens,
            outputTokens = usage.outputTokens,
            cachedTokens = usage.cachedTokens,
        )
    }
    val text = remember(modelId, modelDisplayName, usage, estimate) {
        val segments = mutableListOf<String>()
        (modelDisplayName?.takeIf(String::isNotBlank) ?: modelId?.takeIf(String::isNotBlank))
            ?.let { segments += it }
        usage.inputTokens?.let { segments += "输入 ${formatTokenCount(it)}" }
        val outputTokens = usage.outputTokens
        when {
            outputTokens != null -> segments +=
                "输出 ${formatTokenCount(outputTokens)}" +
                    if (usage.outputTokensEstimated) "（估算）" else ""
            // 有其他用量但输出缺失（如断流且无增量可估算）时明确显示 —，不省略误导。
            usage.inputTokens != null || usage.contextTokens != null ||
                usage.cachedTokens != null || usage.reasoningTokens != null ->
                segments += "输出 —"
        }
        // 缓存命中：数量 + 命中率（缓存读 / 提示词总量），服务端未回缓存字段时不编造。
        usage.cachedTokens?.let { cached ->
            val promptTokens = CacheUsageDiagnostics.resolvePromptBreakdown(usage).promptTokens
            val hitRate = if (promptTokens > 0) {
                (cached.toLong().coerceAtMost(promptTokens) * 100 / promptTokens).toInt()
            } else {
                null
            }
            segments += if (hitRate != null) {
                "缓存 ${formatTokenCount(cached)}（命中 $hitRate%）"
            } else {
                "缓存 ${formatTokenCount(cached)}"
            }
        }
        usage.reasoningTokens?.takeIf { it > 0 }?.let { segments += "思考 ${formatTokenCount(it)}" }
        estimate?.let { segments += "约 ${it.formatted()}（估算）" }
        segments.joinToString(" · ").takeIf(String::isNotBlank)
    } ?: return
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** token 数千分位展示，如 `12,345`。 */
private fun formatTokenCount(value: Int): String =
    String.format(java.util.Locale.US, "%,d", value)

/** 思考卡片与运行记录等全宽描边卡片共用的圆角与描边强度，相邻时轮廓一致。 */
private val ChatCardCorner = 12.dp

/** 回答操作按钮的紧凑触控尺寸（28.dp 盒 + 16.dp 图标）；行整体左移 6.dp 对齐正文左边缘。 */
internal val AnswerActionSize = 28.dp
private val AnswerActionCenterOffset = 6.dp

/** 回答下方的轻量操作：图标显式着色，因此禁用态需要自己换成禁用色，否则看起来仍可点。 */
@Composable
internal fun AnswerActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    AnswerActionButtonSlot(
        onClick = onClick,
        enabled = enabled,
        tint = tint,
    ) { resolvedTint ->
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(16.dp),
            tint = resolvedTint,
        )
    }
}

@Composable
internal fun AnswerActionButton(
    icon: VariableSymbol,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    AnswerActionButtonSlot(
        onClick = onClick,
        enabled = enabled,
        tint = tint,
    ) { resolvedTint ->
        Icon(
            painter = rememberSymbolPainter(icon),
            contentDescription = contentDescription,
            modifier = Modifier.size(16.dp),
            tint = resolvedTint,
        )
    }
}

@Composable
private fun AnswerActionButtonSlot(
    onClick: () -> Unit,
    enabled: Boolean,
    tint: Color?,
    icon: @Composable (Color) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val resolvedTint = when {
        !enabled -> MiuixTheme.colorScheme.disabledOnSurface
        tint != null -> tint
        else -> MiuixTheme.colorScheme.onSurfaceVariantActions
    }
    Box(
        modifier = Modifier
            .size(AnswerActionSize)
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        icon(resolvedTint)
    }
}

@Composable
private fun CandidateSwitcher(
    selected: Int,
    count: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 2.dp),
    ) {
        AnswerActionButton(
            icon = MiuixIcons.Symbol.ChevronBackward,
            contentDescription = stringResource(R.string.chat_previous_candidate),
            onClick = { onSelect(selected - 1) },
            enabled = enabled && selected > 0,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = "${selected + 1}/$count",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 28.dp),
        )
        AnswerActionButton(
            icon = MiuixIcons.Symbol.ChevronForward,
            contentDescription = stringResource(R.string.chat_next_candidate),
            onClick = { onSelect(selected + 1) },
            enabled = enabled && selected < count - 1,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

// ── 思考过程 ─────────────────────────────────────────────────────────

@Composable
internal fun ThinkingRow(
    message: ThinkingMessageUi,
    retainedStreamingState: StreamingMarkdownState?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    DisposableEffect(retainedStreamingState) {
        retainedStreamingState?.attachContent()
        onDispose { retainedStreamingState?.detachContent() }
    }
    // null 表示跟随思考生命周期；用户点过之后只认手动选择。
    // 0=折叠，1=小窗口（封顶高度内部滚动），2=全文展开。
    var manualMode by rememberSaveable(message.id) { mutableStateOf<Int?>(null) }
    val onExpandItem = LocalOnChatItemExpand.current
    val streamingState = retainedStreamingState ?: if (message.isStreaming) {
        remember(message.id) { StreamingMarkdownState() }
    } else {
        null
    }
    val completedDocument = streamingState?.snapshot?.completedDocumentFor(message.content)
    // 展开态必须在组合期同步推导：若经 LaunchedEffect 晚一帧收起，思考结束的那一帧尾部窗口
    // 已解除而正文仍展开，会以全文高度闪现一帧，再从该高度执行收起动画。
    // 精简历史时流式思考也不自动展开，只留一行摘要，用户点开仍看全文。
    val compactHistory = LocalAppearanceSettings.current.compactHistoryEnabled
    // 思考默认只露小窗口：封顶高度、内部向下滚动跟随最新内容，上面内容隐藏；
    // 点标题切到全文，再点折叠。工作过程内（compact）同样先小窗口，不无限展开。
    val mode = manualMode ?: when {
        compact -> 1
        message.isStreaming && !compactHistory -> 1
        else -> 0
    }
    val expanded = mode != 0
    val cappedWindow = mode == 1

    val pulse = rememberDrawPhasePulse(active = message.isStreaming, minAlpha = 0.58f)

    // compact 模式渲染在工作过程玻璃卡内；独立出现时同样进玻璃气泡卡，
    // 与工作过程卡保持同一形态。思考小窗口（5 行滚动）逻辑不变。
    val containerModifier = if (compact) {
        modifier.fillMaxWidth()
    } else {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .glassSurface(cornerRadius = 24.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    }

    Column(modifier = containerModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    // 小窗口/折叠点开看全文；全文再点折叠。
                    val next = if (mode == 2) 0 else 2
                    if (next == 2) onExpandItem()
                    manualMode = next
                }
                .then(
                    Modifier.heightIn(min = WorkRowHeight),
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkStepBadge(
                label = stringResource(R.string.work_badge_thinking),
                tone = if (message.isStreaming) WorkNodeTone.Running else WorkNodeTone.Done,
                modifier = Modifier.graphicsLayer { alpha = pulse?.value ?: 1f },
            )
            Spacer(modifier = Modifier.width(6.dp))
            ShimmerText(
                active = message.isStreaming,
                text = if (message.isStreaming) {
                    stringResource(R.string.reasoning_in_progress)
                } else {
                    message.elapsedSeconds?.takeIf { it > 0 }?.let { seconds ->
                        pluralStringResource(
                            R.plurals.reasoning_completed_seconds,
                            seconds,
                            seconds,
                        )
                    } ?: stringResource(R.string.reasoning_completed)
                },
                style = MiuixTheme.textStyles.body2.copy(fontSize = 14.5.sp),
                color = if (message.isStreaming) {
                    MiuixTheme.colorScheme.onSurface
                } else {
                    MiuixTheme.colorScheme.onSurface.copy(alpha = 0.88f)
                },
                modifier = Modifier.weight(1f, fill = false),
            )
            ExpandChevron(
                expanded = expanded,
                contentDescription = stringResource(
                    if (expanded) R.string.reasoning_collapse else R.string.reasoning_expand,
                ),
                modifier = Modifier.padding(start = 4.dp, end = if (compact) 4.dp else 0.dp),
            )
        }

        AnimatedVisibility(
            visible = expanded && message.content.isNotBlank(),
            enter = ExpandDownEnter,
            exit = CollapseUpExit,
        ) {
            Column {
                if (!compact) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    )
                }
                val contentModifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        end = 4.dp,
                        top = if (compact) 3.dp else 8.dp,
                        bottom = 10.dp,
                    )
                ThinkingTailWindow(
                    enabled = cappedWindow,
                    followTail = message.isStreaming && manualMode == null,
                    contentLength = message.content.length,
                    modifier = contentModifier,
                ) {
                    if (streamingState != null && (message.isStreaming || completedDocument == null)) {
                        StreamingMarkdown(
                            state = streamingState,
                            content = message.content,
                            isStreaming = message.isStreaming,
                            tone = MarkdownTone.Thinking,
                        )
                    } else {
                        StaticMarkdown(
                            content = message.content,
                            tone = MarkdownTone.Thinking,
                            parsed = completedDocument,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 思考小窗口：高度封顶，内容在窗口内部纵向滚动；流式跟随时自动滚到底部，
 * 更早的思考滚出窗口隐藏（顶部渐隐提示），不再把卡片无限撑高。
 * 点标题切全文后 [enabled] 为 false，整段直接显示。
 */
@Composable
private fun ThinkingTailWindow(
    enabled: Boolean,
    followTail: Boolean,
    contentLength: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val maxHeight = with(LocalDensity.current) {
        (THINKING_TAIL_WINDOW_LINES * THINKING_LINE_HEIGHT_SP).sp.toDp()
    }
    val scrollState = rememberScrollState()
    LaunchedEffect(contentLength, followTail) {
        if (followTail) {
            // 等新内容排版后滚到底，让最新思考始终露在窗口底部。
            withFrameNanosCompat()
            scrollState.scrollTo(scrollState.maxValue)
        }
    }
    Box(
        modifier = modifier
            .heightIn(max = maxHeight)
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (scrollState.value > 0) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.35f to Color.Black,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
            .verticalScroll(scrollState),
    ) {
        content()
    }
}

private suspend fun withFrameNanosCompat() {
    kotlinx.coroutines.delay(16)
}

private const val THINKING_TAIL_WINDOW_LINES = 5

// ── Run trace：轻量入口行 ─────────────────────────────────────────────

@Composable
private fun RunTraceRow(
    message: RunTraceMessageUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            // 液态玻璃（同 AI 气泡，采样背景做真实模糊）；圆角保持 ChatCardCorner
            // 与相邻思考卡片轮廓一致，开关关闭时退化为实色卡片。
            .glassSurface(
                cornerRadius = ChatCardCorner,
                containerColor = MiuixTheme.colorScheme.surfaceVariant,
            )
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = MiuixTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.ui_available_capacity_743337),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward),
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
    }
}

// ── 工具摘要 ──────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolSummaryInline(
    message: ToolSummaryMessageUi,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) 10.dp else 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        message.tools.forEach { tool ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.surfaceVariant)
                    .border(
                        0.5.dp,
                        MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
                        RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = rememberSymbolPainter(iconForTool(tool)),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MiuixTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = toolDisplayName(tool),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}

// ── 建议语 ────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionChipsRow(
    message: SuggestionChipsMessageUi,
    onSuggestionClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        message.prompts.forEach { prompt ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.surfaceVariant)
                    .border(
                        0.5.dp,
                        MiuixTheme.colorScheme.outline.copy(alpha = 0.55f),
                        RoundedCornerShape(10.dp),
                    )
                    .clickable { onSuggestionClick(prompt) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Ai),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MiuixTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = prompt,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
