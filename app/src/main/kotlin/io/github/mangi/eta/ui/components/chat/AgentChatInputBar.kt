package io.github.mangi.eta.ui.components.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.config.ChatPermissionMode
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.repository.SpeechSettingsRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.markdown.EditorialLineHeightStyle
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.QueuedMessageUi
import io.github.mangi.eta.ui.components.SpeechDictationButton
import io.github.mangi.eta.ui.components.SpeechInputFeedback
import io.github.mangi.eta.ui.components.chat.composer.ComposerGhostArgumentHint
import io.github.mangi.eta.ui.components.chat.composer.ComposerTextFieldSyncEffect
import io.github.mangi.eta.ui.components.chat.composer.composerHardwareKeyHandler
import io.github.mangi.eta.ui.components.chat.composer.drawComposerInlineTokenPills
import io.github.mangi.eta.ui.components.chat.composer.rememberComposerInputTransformation
import io.github.mangi.eta.ui.components.chat.composer.rememberComposerOutputTransformation
import io.github.mangi.eta.ui.components.rememberSpeechInput
import io.github.mangi.eta.ui.model.ComposerCallbacks
import io.github.mangi.eta.ui.model.ComposerTriggerKind
import io.github.mangi.eta.ui.model.ComposerUiState
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPress
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ExpandList
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.MyDevice
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.Send
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.LocalRoleplayChat
import io.github.mangi.eta.ui.components.rememberSymbolVector
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.TopLayer
import io.github.mangi.eta.ui.components.color
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.glassSurface
import io.github.mangi.eta.ui.components.label
import androidx.compose.runtime.getValue
import kotlin.math.roundToInt
import androidx.compose.runtime.setValue

private val SendButtonVisualSize = ChatInputActionIconSize
private val SendIconSize = 16.dp
private val StopIconSize = 13.dp

/**
 * Agent 输入器始终保持同一空间结构，聚焦、输入和执行过程只改变状态，不搬动操作入口。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AgentChatInputBar(
    conversationKey: String? = null,
    input: String,
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    showContextUsage: Boolean,
    hasMessages: Boolean = showContextUsage,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    availableReasoningEfforts: List<ReasoningEffort>,
    modelDisplayName: String? = null,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi> = emptyList(),
    inputSyncVersion: Int = 0,
    focusInputOnSync: Boolean = true,
    // 空状态快捷卡片的填入通道：版本号递增时把文本填入输入框（不发送），与业务 input 同步互不干扰。
    fillInputText: String? = null,
    fillInputVersion: Int = 0,
    isEditingMessage: Boolean,
    editHasLaterTurns: Boolean,
    preserveFollowingMessages: Boolean,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    onCompactContext: () -> Unit,
    canCompactContext: Boolean,
    onSubmit: (String) -> Unit,
    onInterruptAndSubmit: (String) -> Unit = onSubmit,
    onSteerQueuedMessage: (String) -> Unit = {},
    onRecallQueuedMessage: (String, String) -> Unit = { _, _ -> },
    onRemoveQueuedMessage: (String) -> Unit = {},
    onStop: () -> Unit,
    onAttachImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    onRemoveFileReference: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    composerState: ComposerUiState = ComposerUiState(),
    composerCallbacks: ComposerCallbacks = ComposerCallbacks.Empty,
    onInputBarHeightChanged: ((Int) -> Unit)? = null,
    glassBackdrop: Backdrop? = null,
    placeholderOverride: String? = null,
    modifier: Modifier = Modifier,
    submitEnabled: Boolean = true,
    allowSubmitWhileStreaming: Boolean = true,
    leadingActions: (@Composable () -> Unit)? = null,
    streamingPlaceholderOverride: String? = null,
    inlineComposer: Boolean = false,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val hapticFeedback = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val textFieldState = rememberTextFieldState(initialText = input)
    val speechSettings by remember { SpeechSettingsRepository.settingsFlow() }.collectAsStateWithLifecycle(initialValue = null)
    val recognitionEnabled = speechSettings?.recognitionEnabled == true
    val dictation = rememberSpeechInput(
        onHoldResult = { recognized ->
            val spoken = recognized.trim()
            if (spoken.isEmpty()) return@rememberSpeechInput
            val draft = textFieldState.text.toString()
            val toSubmit = if (draft.isBlank()) {
                spoken
            } else {
                textFieldState.edit {
                    val range = selection
                    replace(range.min, range.max, spoken)
                    selection = TextRange(range.min + spoken.length)
                }
                textFieldState.text.toString().trim()
            }
            if (submitEnabled && (!isStreaming || allowSubmitWhileStreaming)) {
                textFieldState.clearText()
                // 运行中发送即插话加入本轮（steer），不排队等本轮结束。
                if (isStreaming) onInterruptAndSubmit(toSubmit) else onSubmit(toSubmit)
            }
        },
        onResult = { recognized ->
            textFieldState.edit {
                val range = selection
                replace(range.min, range.max, recognized)
                selection = TextRange(range.min + recognized.length)
            }
        },
    )
    val dictationState by dictation.state.collectAsStateWithLifecycle()
    var holdCancelling by remember { mutableStateOf(false) }
    val isHoldingSpeech =
        dictationState.active && dictationState.holdToTalk &&
            dictationState.phase != io.github.mangi.eta.agent.voice.ui.EtaSpeechPhase.RECOGNIZING
    LaunchedEffect(isHoldingSpeech) {
        if (!isHoldingSpeech) holdCancelling = false
    }
    var syncedConversationKey by remember { mutableStateOf(conversationKey) }
    LaunchedEffect(conversationKey) {
        if (conversationKey != syncedConversationKey) {
            syncedConversationKey = conversationKey
            dictation.cancel()
            if (textFieldState.text.toString() != input) {
                textFieldState.setTextAndPlaceCursorAtEnd(input)
            }
        }
    }
    LaunchedEffect(isEditingMessage, recognitionEnabled) { dictation.cancel() }
    var wasEditingMessage by remember { mutableStateOf(isEditingMessage) }
    var syncedVersion by remember { mutableIntStateOf(inputSyncVersion) }
    val canSend = submitEnabled && (!isStreaming || allowSubmitWhileStreaming) &&
        (textFieldState.text.isNotBlank() || pendingImages.isNotEmpty() || pendingFileReferences.isNotEmpty())

    LaunchedEffect(isEditingMessage, inputSyncVersion) {
        // 编辑态与排队消息撤回由外部业务状态驱动；普通输入只保留在本地，避免每个字符把聊天舞台
        // 的消息流、滚动和 Markdown 一起带入重组。
        val versionChanged = inputSyncVersion != syncedVersion
        if (isEditingMessage || wasEditingMessage || versionChanged) {
            textFieldState.setTextAndPlaceCursorAtEnd(input)
        }
        if (isEditingMessage || (versionChanged && input.isNotEmpty() && focusInputOnSync)) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
        wasEditingMessage = isEditingMessage
        syncedVersion = inputSyncVersion
    }

    // 快捷卡片填入：只响应版本号递增，首次组合（或重进页面）不回填旧提示词覆盖草稿。
    var handledFillVersion by remember { mutableIntStateOf(fillInputVersion) }
    LaunchedEffect(fillInputVersion) {
        if (fillInputVersion != handledFillVersion) {
            handledFillVersion = fillInputVersion
            fillInputText?.let { prompt ->
                textFieldState.setTextAndPlaceCursorAtEnd(prompt)
                focusRequester.requestFocus()
                keyboard?.show()
            }
        }
    }

    ComposerTextFieldSyncEffect(
        textFieldState = textFieldState,
        composerState = composerState,
        callbacks = composerCallbacks,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { size ->
                onInputBarHeightChanged?.invoke(size.height)
            },
    ) {
        if (recognitionEnabled) SpeechInputFeedback(dictation, holdCancelling = holdCancelling)
        AnimatedVisibility(
            visible = queuedMessages.isNotEmpty(),
            enter = fadeIn(tween(160)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(150)),
        ) {
            AgentChatQueueStrip(
                queuedMessages = queuedMessages,
                isStreaming = isStreaming,
                onSteer = onSteerQueuedMessage,
                onRecall = { id -> onRecallQueuedMessage(id, textFieldState.text.toString()) },
                onRemove = onRemoveQueuedMessage,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        AnimatedVisibility(
            visible = pendingFileReferences.isNotEmpty(),
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(120)) + shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            PendingFileReferenceStrip(
                references = pendingFileReferences,
                onRemoveReference = onRemoveFileReference,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = pendingImages.isNotEmpty(),
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(120)) + shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            PendingImageStrip(
                images = pendingImages,
                onRemoveImage = onRemoveImage,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = isEditingMessage,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
        ) {
            Text(
                text = if (preserveFollowingMessages) {
                    stringResource(R.string.chat_edit_preserve_following)
                } else if (editHasLaterTurns) {
                    stringResource(R.string.chat_edit_replace_later)
                } else {
                    stringResource(R.string.chat_edit_replace_message)
                },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                // 与输入框内正文同一起点（容器 8dp + 文本区 6dp）。
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
            )
        }

        val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
        val inputBg = if (!isDark && MiuixTheme.colorScheme.surfaceContainer == MiuixTheme.colorScheme.surface) {
            Color(0xFFF5F6F8)
        } else {
            MiuixTheme.colorScheme.surfaceContainer
        }
        val defaultInputBorderColor = MiuixTheme.colorScheme.outline.copy(alpha = 0.5f)
        val inputBorderColor by animateColorAsState(
            targetValue = when {
                isHoldingSpeech && holdCancelling -> StatusError.copy(alpha = 0.45f)
                isHoldingSpeech -> MiuixTheme.colorScheme.primary.copy(alpha = 0.38f)
                else -> defaultInputBorderColor
            },
            animationSpec = tween(durationMillis = 180),
            label = "input_container_border",
        )
        val inputBorderWidth by animateDpAsState(
            targetValue = if (isHoldingSpeech) 1.dp else 0.5.dp,
            animationSpec = tween(durationMillis = 160),
            label = "input_container_border_width",
        )
        val inputShape = remember { GlassShape(24.dp) }
        var inputContainerTopPx by remember { mutableFloatStateOf(0f) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    inputContainerTopPx = coordinates.boundsInWindow().top
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanel(
                        backdrop = glassBackdrop,
                        shape = inputShape,
                        style = GlassDefaults.style(isDark),
                        material = GlassMaterials.puredThinGlass(isDark),
                        stroke = GlassEdgeStrokes.forTheme(
                            isDark = isDark,
                            light = GlassEdgeStrokes.SmallLight,
                            dark = GlassEdgeStrokes.SmallDark,
                        ),
                        shadow = GlassShadows.Regular,
                        shading = false,
                        fallback = Modifier
                            .squircleSurface(
                                color = inputBg,
                                cornerRadius = 24.dp,
                            )
                            .squircleBorder(
                                width = inputBorderWidth,
                                color = inputBorderColor,
                                cornerRadius = 24.dp,
                            ),
                    )
                    .then(
                        if (isHoldingSpeech && glassBackdrop != null && isRuntimeShaderSupported()) {
                            Modifier.border(inputBorderWidth, inputBorderColor, inputShape)
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                val editor: @Composable () -> Unit = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 36.dp)
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        // 占位文字与输入正文共用同一行高，首字输入时基线不跳动。
                        val inputTextStyle = MiuixTheme.textStyles.body1.copy(
                            lineHeight = 22.sp,
                            lineHeightStyle = EditorialLineHeightStyle,
                        )
                        val character = LocalRoleplayChat.current
                        if (textFieldState.text.isBlank()) {
                            val hintColor by animateColorAsState(
                                targetValue = when {
                                    isHoldingSpeech && holdCancelling -> StatusError
                                    isHoldingSpeech -> MiuixTheme.colorScheme.primary
                                    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                                },
                                animationSpec = tween(durationMillis = 150),
                                label = "input_hint_color",
                            )
                            Text(
                                text = when {
                                    isHoldingSpeech && holdCancelling ->
                                        stringResource(R.string.speech_hold_release_to_cancel)
                                    isHoldingSpeech -> stringResource(R.string.voice_release_to_send)
                                    // 角色对话的占位文字跟随角色，避免“交给 Eta”打断沉浸感。
                                    character != null && isStreaming ->
                                        stringResource(R.string.chat_character_typing, character.characterName)
                                    character != null -> stringResource(R.string.chat_character_input_hint, character.characterName)
                                    isStreaming -> streamingPlaceholderOverride ?: stringResource(R.string.chat_steer_placeholder)
                                    !placeholderOverride.isNullOrBlank() -> placeholderOverride
                                    hasMessages -> stringResource(R.string.chat_input_reply_hint)
                                    else -> stringResource(R.string.chat_input_hint)
                                },
                                style = inputTextStyle,
                                color = hintColor,
                            )
                        }
                        val textScrollState = rememberScrollState()
                        var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
                        val composerInputTransformation = rememberComposerInputTransformation(
                            textFieldState = textFieldState,
                            tokens = composerState.inlineTokens,
                            armedTokenId = composerState.armedTokenId,
                            onSyncInlineTokens = composerCallbacks.onSyncInlineTokens,
                        )
                        val composerOutputTransformation = rememberComposerOutputTransformation(
                            tokens = composerState.inlineTokens,
                            armedTokenId = composerState.armedTokenId,
                        )
                        BasicTextField(
                            state = textFieldState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .composerHardwareKeyHandler(
                                    isPopupVisible = composerState.isPopupVisible,
                                    isComposing = { textFieldState.composition != null },
                                    callbacks = composerCallbacks,
                                )
                                .drawComposerInlineTokenPills(
                                    textLayoutResultProvider = { textLayoutResult },
                                    scrollState = textScrollState,
                                    tokens = composerState.inlineTokens,
                                    armedTokenId = composerState.armedTokenId,
                                    primaryColor = MiuixTheme.colorScheme.primary,
                                    isDark = isDark,
                                ),
                            inputTransformation = composerInputTransformation,
                            outputTransformation = composerOutputTransformation,
                            scrollState = textScrollState,
                            onTextLayout = { getResult -> textLayoutResult = getResult() },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                            textStyle = inputTextStyle.copy(color = MiuixTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                            lineLimits = TextFieldLineLimits.MultiLine(
                                minHeightInLines = 1,
                                maxHeightInLines = 6,
                            ),
                        )
                        ComposerGhostArgumentHint(
                            hint = composerState.ghostArgumentHint,
                            leadingCommandToken = composerState.claimedCommandToken,
                            textLayoutResult = textLayoutResult,
                            scrollState = textScrollState,
                            textStyle = inputTextStyle,
                        )
                    }

                }
                if (!inlineComposer) editor()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                        if (isEditingMessage) {
                            IconButton(
                                onClick = onCancelMessageEdit,
                                minWidth = ChatInputActionSize,
                                minHeight = ChatInputActionSize,
                            ) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Close),
                                    contentDescription = stringResource(R.string.ui_cancel_edit_c698df),
                                    modifier = Modifier.size(ChatInputActionIconSize),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        } else if (leadingActions != null) {
                            leadingActions()
                        } else {
                            val triggerFromShortcut: (ComposerTriggerKind) -> Unit = { kind ->
                                focusRequester.requestFocus()
                                keyboard?.show()
                                composerCallbacks.onTriggerShortcut(kind)
                            }
                            // 加号键外圈玻璃圆盘：作为背景层垫在按钮之下，不裁剪按钮自身的弹层锚点动画。
                            Box(contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .glassSurface(
                                            cornerRadius = 17.dp,
                                            shape = CircleShape,
                                            containerColor = MiuixTheme.colorScheme.onSurface
                                                .copy(alpha = 0.14f),
                                        ),
                                )
                                AgentAttachmentPickerButton(
                                    glassBackdrop = glassBackdrop,
                                    inputContainerTopPx = inputContainerTopPx,
                                    onAttachImage = onAttachImage,
                                    onAttachFiles = onAttachFiles,
                                    onAttachFolder = onAttachFolder,
                                    onAttachFilePath = onAttachFilePath,
                                    onTriggerReference = { triggerFromShortcut(ComposerTriggerKind.AT) },
                                    onTriggerCommand = { triggerFromShortcut(ComposerTriggerKind.SLASH) },
                                )
                            }

                            Spacer(modifier = Modifier.width(2.dp))

                            // 权限胶囊不参与权重分配（旧 weight(20f) 会抢占 Spacer 的弹性空间，
                            // 让发送键无法贴右）；只给最大宽度，窄屏时胶囊文字省略号截断，
                            // 中间 Spacer(weight=1f) 独占弹性、发送键贴最右。
                            ChatPermissionModeChip(
                                glassBackdrop = glassBackdrop,
                                inputContainerTopPx = inputContainerTopPx,
                                modifier = Modifier.widthIn(max = 128.dp),
                            )

                            Spacer(modifier = Modifier.width(2.dp))

                            if (availableReasoningEfforts.isNotEmpty()) {
                                ThinkingEffortChip(
                                    effort = reasoningEffort,
                                    options = availableReasoningEfforts,
                                    modelDisplayName = modelDisplayName,
                                    enabled = !isStreaming,
                                    glassBackdrop = glassBackdrop,
                                    inputContainerTopPx = inputContainerTopPx,
                                    onEffortChange = onReasoningEffortChange,
                                    modifier = Modifier.widthIn(max = 110.dp),
                                )
                            }
                        }

                        if (inlineComposer) Box(Modifier.weight(1f)) { editor() }
                        else Spacer(modifier = Modifier.weight(1f))

                        if (showContextUsage && contextUsage.contextTokens != null) {
                            AgentContextUsageButton(
                                usage = contextUsage,
                                inputContainerTopPx = inputContainerTopPx,
                                onCompact = onCompactContext,
                                canCompact = canCompactContext && !isStreaming,
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                        }

                        if (recognitionEnabled) {
                            // 麦克风键外圈玻璃圆盘：背景层垫底，按住说话时的放大/磁吸位移不被裁剪。
                            Box(contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .glassSurface(
                                            cornerRadius = 17.dp,
                                            shape = CircleShape,
                                            containerColor = MiuixTheme.colorScheme.onSurface
                                                .copy(alpha = 0.14f),
                                        ),
                                )
                                SpeechDictationButton(
                                    controller = dictation,
                                    enabled = !isCompacting,
                                    holdCancelling = holdCancelling,
                                    onHoldCancellingChange = { holdCancelling = it },
                                )
                            }
                            Spacer(modifier = Modifier.width(2.dp))
                        }

                        val showStreamingSend = isStreaming && !isCompacting && canSend
                        val submitCurrentDraft: (Boolean) -> Unit = { interrupt ->
                            if (canSend) {
                                dictation.cancel()
                                if (composerState.isPopupVisible) {
                                    composerCallbacks.onDismissPopup()
                                }
                                val submittedText = textFieldState.text.toString()
                                textFieldState.clearText()
                                if (interrupt) {
                                    onInterruptAndSubmit(submittedText)
                                } else {
                                    onSubmit(submittedText)
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = showStreamingSend,
                            enter = fadeIn(tween(140)) + scaleIn(tween(160), initialScale = 0.78f) + expandHorizontally(tween(160)),
                            exit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.78f) + shrinkHorizontally(tween(140)),
                        ) {
                            IconButton(
                                onClick = onStop,
                                minWidth = ChatInputActionSize,
                                minHeight = ChatInputActionSize,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(SendButtonVisualSize)
                                        .glassSurface(
                                            cornerRadius = SendButtonVisualSize / 2,
                                            shape = CircleShape,
                                            containerColor = MiuixTheme.colorScheme.surfaceContainerHigh,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Close),
                                        contentDescription = stringResource(R.string.chat_stop),
                                        modifier = Modifier.size(StopIconSize),
                                        tint = MiuixTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }

                        val showPrimaryStop = isStreaming && !showStreamingSend
                        val sendCircleSize = 32.dp
                        val ink = MiuixTheme.colorScheme.onSurface.copy(alpha = 1f)
                        val sendButtonColor by animateColorAsState(
                            targetValue = when {
                                showPrimaryStop -> MiuixTheme.colorScheme.onSurface
                                canSend -> MiuixTheme.colorScheme.primary
                                else -> ink.copy(alpha = if (isDark) 0.10f else 0.06f)
                            },
                            animationSpec = tween(durationMillis = 160),
                            label = "send_button_color",
                        )
                        if (!inlineComposer || canSend || isStreaming || !recognitionEnabled) Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    enabled = isStreaming || canSend,
                                    onClick = {
                                        if (showPrimaryStop) {
                                            onStop()
                                        } else {
                                            // 运行中点发送 = steer 插话：直接加入本轮，
                                            // 工具间隙/下一步吸收，不中断已完成部分；
                                            // 长按才是排队到下一轮。
                                            submitCurrentDraft(showStreamingSend)
                                        }
                                    },
                                    onLongClick = if (showStreamingSend) {
                                        {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                            submitCurrentDraft(false)
                                        }
                                    } else {
                                        null
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            val glassUiEnabled = LocalAppearanceSettings.current.glassUiEnabled
                            Box(
                                modifier = Modifier
                                    .size(sendCircleSize)
                                    .clip(CircleShape)
                                    .background(sendButtonColor)
                                    .then(
                                        if (glassUiEnabled) {
                                            // 主色圆保留，叠一圈玻璃高光描边（上亮下暗渐变）；
                                            // 玻璃开关关闭时不加描边，保持原实色观感。
                                            Modifier.border(
                                                width = 1.dp,
                                                brush = Brush.verticalGradient(
                                                    colors = listOf(
                                                        Color.White.copy(
                                                            alpha = if (isDark) 0.45f else 0.70f,
                                                        ),
                                                        Color.White.copy(alpha = 0.08f),
                                                        Color.Black.copy(
                                                            alpha = if (isDark) 0.25f else 0.12f,
                                                        ),
                                                    ),
                                                ),
                                                shape = CircleShape,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                AnimatedContent(
                                    targetState = showPrimaryStop,
                                    transitionSpec = {
                                        (fadeIn(tween(130)) + scaleIn(tween(160), initialScale = 0.72f))
                                            .togetherWith(
                                                fadeOut(tween(90)) +
                                                    scaleOut(tween(110), targetScale = 0.72f)
                                            )
                                    },
                                    label = "send_stop_icon",
                                ) { stopIcon ->
                                    Icon(
                                        painter = rememberSymbolPainter(
                                            if (stopIcon) {
                                                MiuixIcons.Symbol.Close
                                            } else {
                                                MiuixIcons.Symbol.Send
                                            },
                                        ),
                                        contentDescription = when {
                                            stopIcon -> stringResource(R.string.chat_stop)
                                            isStreaming -> stringResource(R.string.chat_steer_send)
                                            isEditingMessage && preserveFollowingMessages -> stringResource(R.string.chat_save_message)
                                            else -> stringResource(R.string.chat_send)
                                        },
                                        modifier = Modifier.size(if (stopIcon) 15.dp else 17.dp),
                                        tint = when {
                                            stopIcon -> MiuixTheme.colorScheme.surface
                                            canSend -> MiuixTheme.colorScheme.onPrimary
                                            else -> MiuixTheme.colorScheme.disabledOnSurface
                                        },
                                    )
                                }
                            }
                        }
                }
            }
        }
    }

}

private fun ChatPermissionMode.chipLabel(): String = when (this) {
    ChatPermissionMode.READ_ONLY -> "只查看"
    ChatPermissionMode.WORKSPACE -> "工作区内修改"
    ChatPermissionMode.FULL -> "完全访问"
}

private fun ChatPermissionMode.popupLabel(): String = when (this) {
    ChatPermissionMode.READ_ONLY -> "只查看 · 不执行任何工具"
    ChatPermissionMode.WORKSPACE -> "工作区内修改 · 不操作设备与系统"
    ChatPermissionMode.FULL -> "完全访问 · 全部工具可用"
}

/**
 * 权限档位胶囊：显示当前档位，点击弹出三档选择并持久化到 [Prefs]。
 * 拦截在工具目录与执行入口按档位生效（见 Prefs.effectiveDisabledTools / isToolEnabled），
 * 不改动用户在「工具列表」里的逐项开关。
 */
@Composable
private fun ChatPermissionModeChip(
    glassBackdrop: Backdrop?,
    inputContainerTopPx: Float,
    modifier: Modifier = Modifier,
) {
    var mode by remember { mutableStateOf(Prefs.chatPermissionMode()) }
    var showPopup by remember { mutableStateOf(false) }
    var chipTopPx by remember { mutableFloatStateOf(0f) }
    var chipBottomPx by remember { mutableFloatStateOf(0f) }
    var measuredPopupHeightPx by remember { mutableFloatStateOf(0f) }
    val popupAnchor = rememberGlassPopupAnchor()
    val haptic = LocalHapticFeedback.current
    val restricted = mode != ChatPermissionMode.FULL

    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val ink = colors.onSurface.copy(alpha = 1f)
    val contentColor by animateColorAsState(
        targetValue = if (restricted) {
            colors.primary
        } else {
            ink.copy(alpha = if (isDark) 0.58f else 0.54f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "permission_content",
    )
    // 玻璃胶囊底色：glassSurface 色调层按底色 alpha 叠加，故给足 alpha 保持状态色可辨；
    // 玻璃开关关闭时 glassSurface 自动回退为该色实底 + 细描边。
    val bgColor by animateColorAsState(
        targetValue = if (restricted) {
            colors.primary.copy(alpha = if (isDark) 0.32f else 0.24f)
        } else {
            ink.copy(alpha = 0.16f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "permission_bg",
    )

    val modeIcon = when (mode) {
        ChatPermissionMode.READ_ONLY -> MiuixIcons.Symbol.Show
        ChatPermissionMode.WORKSPACE -> MiuixIcons.Symbol.Folder
        ChatPermissionMode.FULL -> MiuixIcons.Symbol.MyDevice
    }
    val popupLayout = rememberInputBarPopupLayout(
        inputContainerTopPx = inputContainerTopPx,
        anchorTopPx = chipTopPx,
        anchorBottomPx = chipBottomPx,
        measuredHeightPx = measuredPopupHeightPx,
    )
    val interactionSource = remember { MutableInteractionSource() }
    val chipContent: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = rememberSymbolPainter(modeIcon),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = contentColor,
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = mode.chipLabel(),
                style = MiuixTheme.textStyles.footnote1.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.ExpandList),
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = contentColor,
            )
        }
    }

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .glassPopupAnchor(
                    anchor = popupAnchor,
                    cornerRadius = 15.dp,
                )
                .onGloballyPositioned {
                    val bounds = it.boundsInWindow()
                    chipTopPx = bounds.top
                    chipBottomPx = bounds.bottom
                }
                .heightIn(min = 30.dp)
                .glassSurface(
                    cornerRadius = 15.dp,
                    shape = CircleShape,
                    containerColor = bgColor,
                )
                .glassPress(interactionSource)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = { showPopup = true },
                )
                .semantics {
                    contentDescription = "权限档位：${mode.chipLabel()}，点击切换"
                }
                .padding(horizontal = 8.dp, vertical = 5.dp),
        ) {
            chipContent()
        }
        val overlayBackdrop = currentGlassOverlayBackdrop() ?: glassBackdrop
        val optionIcons = listOf(
            rememberSymbolVector(MiuixIcons.Symbol.Show),
            rememberSymbolVector(MiuixIcons.Symbol.Folder),
            rememberSymbolVector(MiuixIcons.Symbol.MyDevice),
        )
        TopLayer {
            GlassTransformPopup(
                show = showPopup,
                onDismissRequest = { showPopup = false },
                anchor = popupAnchor,
                backdrop = overlayBackdrop,
                gap = popupLayout.gap,
                sizing = GlassPopupSizing(maxHeight = popupLayout.maxHeight),
                onMeasured = { measuredPopupHeightPx = it.height },
                anchorContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .heightIn(min = 30.dp)
                            .glassSurface(
                                cornerRadius = 15.dp,
                                shape = CircleShape,
                                containerColor = bgColor,
                            )
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        chipContent()
                    }
                },
            ) {
                ChatPermissionMode.entries.forEachIndexed { index, option ->
                    GlassPopupItem(
                        text = option.popupLabel(),
                        icon = optionIcons[index],
                        selected = option == mode,
                        onClick = {
                            showPopup = false
                            if (option != mode) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                // 先落盘再更新展示，写失败时保持旧档位，避免界面与实际拦截不一致。
                                if (Prefs.setChatPermissionMode(option)) {
                                    mode = option
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun ReasoningEffort.chineseLabel(): String = when (this) {
    ReasoningEffort.OFF -> "关闭"
    ReasoningEffort.DEFAULT -> "默认"
    ReasoningEffort.MINIMAL -> "极低"
    ReasoningEffort.LOW -> "低"
    ReasoningEffort.MEDIUM -> "中"
    ReasoningEffort.HIGH -> "高"
    ReasoningEffort.XHIGH -> "极高"
    ReasoningEffort.MAX -> "Max"
}

private fun ReasoningEffort.chineseDescription(): String = when (this) {
    ReasoningEffort.OFF -> "不进行深度思考，回复更快"
    ReasoningEffort.DEFAULT -> "使用模型默认的思考强度"
    ReasoningEffort.MINIMAL, ReasoningEffort.LOW -> "轻度思考，兼顾速度与质量"
    ReasoningEffort.MEDIUM -> "适度思考，平衡速度与深度"
    ReasoningEffort.HIGH, ReasoningEffort.XHIGH, ReasoningEffort.MAX ->
        "思考更深入，可能需要更长时间"
}

/**
 * 思考强度胶囊：点击弹出深度思考卡片，拖动蓝紫渐变滑动条切换档位，
 * 右侧紫色 ∞ 圆钮一键切到最高档。切换走 [onEffortChange] 原有通道，
 * 由上层归一化后写入当前会话并持久化，发送时按该档位组装请求。
 */
@Composable
private fun ThinkingEffortChip(
    effort: ReasoningEffort,
    options: List<ReasoningEffort>,
    modelDisplayName: String?,
    enabled: Boolean,
    glassBackdrop: Backdrop?,
    inputContainerTopPx: Float,
    onEffortChange: (ReasoningEffort) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    var chipTopPx by remember { mutableFloatStateOf(0f) }
    var chipBottomPx by remember { mutableFloatStateOf(0f) }
    var measuredPopupHeightPx by remember { mutableFloatStateOf(0f) }
    val active = effort != ReasoningEffort.OFF
    val interactive = enabled && options.isNotEmpty()
    val popupAnchor = rememberGlassPopupAnchor()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(interactive) {
        if (!interactive) showPopup = false
    }

    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val ink = colors.onSurface.copy(alpha = 1f)
    val contentColor by animateColorAsState(
        targetValue = if (active) {
            colors.primary
        } else {
            ink.copy(alpha = if (isDark) 0.58f else 0.54f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "thinking_content",
    )
    // 玻璃胶囊底色：glassSurface 色调层按底色 alpha 叠加，故给足 alpha 保持状态色可辨；
    // 玻璃开关关闭时 glassSurface 自动回退为该色实底 + 细描边。
    val bgColor by animateColorAsState(
        targetValue = if (active) {
            colors.primary.copy(alpha = if (isDark) 0.32f else 0.24f)
        } else {
            ink.copy(alpha = 0.16f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "thinking_bg",
    )

    val chipLabel = when (effort) {
        ReasoningEffort.OFF -> stringResource(R.string.reasoning_chip_off)
        ReasoningEffort.DEFAULT -> stringResource(R.string.reasoning_chip_default)
        else -> effort.chineseLabel()
    }
    val accessibilityLabel = stringResource(R.string.chat_reasoning_effort, effort.chineseLabel())
    val interactionSource = remember { MutableInteractionSource() }
    val popupLayout = rememberInputBarPopupLayout(
        inputContainerTopPx = inputContainerTopPx,
        anchorTopPx = chipTopPx,
        anchorBottomPx = chipBottomPx,
        measuredHeightPx = measuredPopupHeightPx,
    )
    val chipContent: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.ic_atom),
                contentDescription = null,
                modifier = Modifier.size(14.5.dp),
                tint = contentColor,
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = chipLabel,
                style = MiuixTheme.textStyles.footnote1.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .glassPopupAnchor(
                    anchor = popupAnchor,
                    cornerRadius = 15.dp,
                )
                .onGloballyPositioned {
                    val bounds = it.boundsInWindow()
                    chipTopPx = bounds.top
                    chipBottomPx = bounds.bottom
                }
                .heightIn(min = 30.dp)
                .glassSurface(
                    cornerRadius = 15.dp,
                    shape = CircleShape,
                    containerColor = bgColor,
                )
                .glassPress(interactionSource, enabled = interactive)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = interactive,
                    role = Role.Button,
                    onClick = { showPopup = true },
                )
                .semantics {
                    contentDescription = accessibilityLabel
                }
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            chipContent()
        }
        val overlayBackdrop = currentGlassOverlayBackdrop() ?: glassBackdrop
        TopLayer {
            GlassTransformPopup(
                show = showPopup && interactive,
                onDismissRequest = { showPopup = false },
                anchor = popupAnchor,
                backdrop = overlayBackdrop,
                gap = popupLayout.gap,
                sizing = GlassPopupSizing(
                    minWidth = 280.dp,
                    maxWidth = 340.dp,
                    maxHeight = popupLayout.maxHeight,
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                onMeasured = { measuredPopupHeightPx = it.height },
                anchorContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .heightIn(min = 30.dp)
                            .glassSurface(
                                cornerRadius = 15.dp,
                                shape = CircleShape,
                                containerColor = bgColor,
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        chipContent()
                    }
                },
            ) {
                ThinkingEffortSliderCard(
                    effort = effort,
                    options = options,
                    modelDisplayName = modelDisplayName,
                    onEffortChange = { selected ->
                        if (selected != effort) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onEffortChange(selected)
                        }
                    },
                )
            }
        }
    }
}

/** 深度思考卡片：档位名 + 模型名 + 说明 + 渐变滑动条 + ∞ 最高档圆钮。 */
@Composable
private fun ThinkingEffortSliderCard(
    effort: ReasoningEffort,
    options: List<ReasoningEffort>,
    modelDisplayName: String?,
    onEffortChange: (ReasoningEffort) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val selectedIndex = options.indexOf(effort).takeIf { it >= 0 } ?: 0
    val fraction = if (options.size <= 1) {
        0f
    } else {
        selectedIndex.toFloat() / (options.size - 1)
    }
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(durationMillis = 160),
        label = "thinking_slider_fraction",
    )
    val gradient = remember {
        Brush.horizontalGradient(
            colors = listOf(Color(0xFF4F7CFF), Color(0xFF8B5CF6), Color(0xFFC026D3)),
        )
    }
    val highest = options.lastOrNull()

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = effort.chineseLabel(),
            style = MiuixTheme.textStyles.title3.copy(
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = colors.onSurface,
            maxLines = 1,
        )
        if (!modelDisplayName.isNullOrBlank()) {
            Text(
                text = modelDisplayName,
                style = MiuixTheme.textStyles.footnote1.copy(
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                ),
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = effort.chineseDescription(),
            style = MiuixTheme.textStyles.footnote1.copy(
                fontSize = 13.sp,
                lineHeight = 18.sp,
            ),
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 6.dp),
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
        ) {
            // 不用带约束的 Box：GlassTransformPopup 会对弹层内容做 intrinsic 测量，
            // 它在 intrinsic 测量时抛 IllegalStateException 导致点胶囊闪退；
            // 改普通 Box + onSizeChanged 量宽，首帧 trackWidthPx=0 时 usableWidth 钳到 0.dp 防负宽度。
            val density = LocalDensity.current
            var trackWidthPx by remember { mutableIntStateOf(0) }
            val thumbSize = 28.dp
            val trackWidth = with(density) { trackWidthPx.toDp() }
            val usableWidth = (trackWidth - thumbSize).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .onSizeChanged { trackWidthPx = it.width }
                    .semantics {
                        contentDescription =
                            "思考强度滑动条，当前${effort.chineseLabel()}，拖动切换档位"
                    }
                    .pointerInput(options) {
                        if (options.size <= 1) return@pointerInput
                        fun selectAt(x: Float) {
                            if (size.width <= 0) return
                            val ratio = (x / size.width.toFloat()).coerceIn(0f, 1f)
                            val index = (ratio * (options.size - 1)).roundToInt()
                                .coerceIn(0, options.lastIndex)
                            onEffortChange(options[index])
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            selectAt(down.position.x)
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: break
                                if (!change.pressed) break
                                selectAt(change.position.x)
                                change.consume()
                            }
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                // 未走满的轨道用弱化色打底，渐变只铺到圆钮位置。
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(colors.onSurface.copy(alpha = 0.14f)),
                )
                Box(
                    modifier = Modifier
                        .width(thumbSize / 2 + usableWidth * animatedFraction)
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(gradient),
                )
                // 各档位刻度点，帮助对齐停靠位置。
                if (options.size > 1) {
                    options.indices.forEach { index ->
                        val tickFraction = index.toFloat() / (options.size - 1)
                        Box(
                            modifier = Modifier
                                .offset(
                                    x = thumbSize / 2 +
                                        usableWidth * tickFraction - 2.dp,
                                )
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.65f)),
                        )
                    }
                }
                // 白色圆钮。
                Box(
                    modifier = Modifier
                        .offset(x = usableWidth * animatedFraction)
                        .size(thumbSize)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(
                            width = 0.5.dp,
                            color = Color.Black.copy(alpha = 0.12f),
                            shape = CircleShape,
                        ),
                )
            }

            if (highest != null) {
                Spacer(modifier = Modifier.width(12.dp))
                val isHighest = effort == highest
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xFFA855F7), Color(0xFF7C3AED)),
                            ),
                        )
                        .then(
                            if (isHighest) {
                                Modifier.border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                            } else {
                                Modifier
                            },
                        )
                        .clickable(role = Role.Button) { onEffortChange(highest) }
                        .semantics {
                            contentDescription = "最高档${highest.chineseLabel()}"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "∞",
                        style = MiuixTheme.textStyles.title3.copy(
                            fontSize = 22.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color.White,
                    )
                }
            }
        }

        if (options.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, end = 54.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = options.first().chineseLabel(),
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 11.sp),
                    color = colors.onSurfaceVariantSummary,
                )
                Text(
                    text = options.last().chineseLabel(),
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 11.sp),
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }
    }
}


@Composable
private fun PendingImageStrip(
    images: List<PendingImageUi>,
    onRemoveImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val imagePreviewer = LocalChatImagePreviewer.current
    val itemBounds = remember { HashMap<String, Rect>() }
    var previousCount by remember { mutableIntStateOf(images.size) }
    LaunchedEffect(images.size) {
        if (images.size > previousCount && images.isNotEmpty()) {
            listState.animateScrollToItem(images.lastIndex)
        }
        previousCount = images.size
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(
            items = images,
            key = { _, item -> item.id },
        ) { index, image ->
            Box(
                modifier = Modifier
                    .animateItem(
                        fadeInSpec = null,
                        placementSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                        fadeOutSpec = tween(durationMillis = 120),
                    )
                    .attachmentItemEntrance()
                    .size(64.dp)
                    .onGloballyPositioned { coords ->
                        if (coords.isAttached) itemBounds[image.id] = coords.boundsInWindow()
                    }
                    .graphicsLayer {
                        alpha = if (imagePreviewer?.isPresenting(PendingImagesGroupKey, index) == true) 0f else 1f
                    }
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .border(
                        width = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    .then(
                        if (imagePreviewer != null) {
                            Modifier.clickable {
                                imagePreviewer.open(
                                    images = images.map { it.dataUrl },
                                    initialIndex = index,
                                    groupKey = PendingImagesGroupKey,
                                    sourceBoundsProvider = { page -> images.getOrNull(page)?.let { itemBounds[it.id] } },
                                    sourceCornerRadius = 12.dp,
                                )
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                rememberDataUrlBitmap(image.dataUrl)?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.chat_view_image),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                // 可见圆点保持小巧，触控区放大到右上角 32dp，避免误触缩略图。
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp)
                        .clickable(interactionSource = null, indication = null) { onRemoveImage(image.id) },
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(4.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.58f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Close),
                            contentDescription = stringResource(R.string.ui_remove_image_089db3),
                            modifier = Modifier.size(11.dp),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}

private const val PendingImagesGroupKey = "pending_images_strip"
