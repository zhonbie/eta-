package io.github.mangi.eta.ui.pet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.SystemNoticeCode
import io.github.mangi.eta.ui.model.SystemNoticeMessageUi
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 输入栏预留高度：宠物拖动范围不进入这一带，避免遮挡输入。 */
private val PET_BOTTOM_RESERVE = 124.dp
private val PET_BUBBLE_HEIGHT = 46.dp

/**
 * 对话界面悬浮宠物：可拖动（位置持久化）、点一下互动、
 * 按对话状态做动作并冒气泡（安静模式只做动作）。
 */
@Composable
internal fun ChatPetOverlay(
    messages: List<AgentChatMessageUi>,
    isStreaming: Boolean,
    modifier: Modifier = Modifier,
    runtimeMood: PetMood? = null,
    runtimeBubble: String? = null,
    runtimeTier: Int = 0,
    runtimeRevision: Long = 0L,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { PetPrefs.init(context) }
    val settings = PetPrefs.settings
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(settings.hiddenUntil) {
        if (settings.hiddenUntil > clock) {
            delay((settings.hiddenUntil - System.currentTimeMillis()).coerceAtLeast(0L))
            clock = System.currentTimeMillis()
        }
    }
    if (settings.selectedId == PET_ID_NONE || settings.hiddenUntil > clock) return

    val imported = remember(settings.selectedId) { PetPackStore(context).get(settings.selectedId) }
    if (settings.selectedId.startsWith(PetPackStore.IMPORTED_PREFIX) && imported == null) return

    var showMenu by remember { mutableStateOf(false) }
    if (showMenu) PetChatMenu(onDismiss = { showMenu = false })
    var tapUntilMs by remember(settings.selectedId) { mutableLongStateOf(0L) }
    var reaction by remember(settings.selectedId) { mutableStateOf<PetAnimation?>(null) }
    var tapBubbleIndex by remember { mutableStateOf(0) }
    var lastTapAt by remember(settings.selectedId) { mutableLongStateOf(0L) }
    var tapStreak by remember(settings.selectedId) { mutableStateOf(0) }
    var dragging by remember(settings.selectedId) { mutableStateOf(false) }
    var revision by remember(settings.selectedId) { mutableLongStateOf(0L) }
    var transientMood by remember { mutableStateOf<PetMood?>(null) }
    var wasStreaming by remember { mutableStateOf(isStreaming) }

    // 一轮结束：成功蹦一下、失败垂头，各停留几秒再回待机。
    LaunchedEffect(isStreaming) {
        if (wasStreaming && !isStreaming) {
            transientMood = if (lastTurnFailed(messages)) PetMood.Failed else PetMood.Done
            delay(imported?.autoReturnMs?.get(transientMood?.stateKey)?.toLong() ?: 2800L)
            transientMood = null
        }
        wasStreaming = isStreaming
    }
    LaunchedEffect(tapUntilMs) {
        if (tapUntilMs > 0L) {
            delay((tapUntilMs - System.currentTimeMillis()).coerceAtLeast(0L))
            tapUntilMs = 0L
        }
    }

    val now = System.currentTimeMillis()
    val mood = when {
        tapUntilMs > now -> PetMood.Tap
        runtimeMood != null -> runtimeMood
        isStreaming && messages.any {
            it is ToolActivityMessageUi && it.status == ToolActivityStatusUi.Running
        } -> PetMood.Tool
        isStreaming -> PetMood.Thinking
        transientMood != null -> transientMood!!
        else -> PetMood.Idle
    }

    val animationOverride = if (dragging) imported?.reactions?.get("drag")?.firstOrNull()
        else reaction?.name?.takeIf { mood == PetMood.Tap }
    val currentTap by rememberUpdatedState<(Boolean) -> Unit>({ right ->
        val touched = System.currentTimeMillis()
        tapStreak = if (touched - lastTapAt <= 1100) tapStreak + 1 else 1
        lastTapAt = touched
        val side = if (right) "tapRight" else "tapLeft"
        reaction = when {
            tapStreak >= 6 -> imported?.reaction("annoyed").also { tapStreak = 0 }
            tapStreak >= 4 -> imported?.reaction("tickle2") ?: imported?.reaction("tickle")
            tapStreak >= 3 -> imported?.reaction("tickle")
            else -> null
        } ?: imported?.reaction(side)
        tapBubbleIndex++
        revision++
        tapUntilMs = touched + (reaction?.let { imported?.actionDuration(it) } ?: 1800L)
    })

    val bubbleText = if (settings.quietMode) {
        null
    } else {
        runtimeBubble ?: when (mood.basicMood) {
            PetMood.Thinking -> stringResource(R.string.pet_bubble_thinking)
            PetMood.Tool -> stringResource(R.string.pet_bubble_tool)
            PetMood.Done -> stringResource(R.string.pet_bubble_done)
            PetMood.Failed -> stringResource(R.string.pet_bubble_failed)
            PetMood.Tap -> stringResource(
                when (tapBubbleIndex % 4) {
                    0 -> R.string.pet_bubble_tap_1
                    1 -> R.string.pet_bubble_tap_2
                    2 -> R.string.pet_bubble_tap_3
                    else -> R.string.pet_bubble_tap_4
                },
            )
            else -> null
        }
    }

    val density = LocalDensity.current
    val petSize = settings.sizeDp.dp
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val maxHeightPx = with(density) { maxHeight.toPx() }
        val petPx = with(density) { petSize.toPx() }
        val bubblePx = with(density) { PET_BUBBLE_HEIGHT.toPx() }
        val reservePx = with(density) { PET_BOTTOM_RESERVE.toPx() }
        val columnWidthPx = petPx + with(density) { 56.dp.toPx() }
        val rangeX = (maxWidthPx - columnWidthPx).coerceAtLeast(0f)
        val rangeY = (maxHeightPx - bubblePx - petPx - reservePx).coerceAtLeast(0f)

        var offsetX by remember { mutableStateOf(settings.fracX * rangeX) }
        var offsetY by remember { mutableStateOf(settings.fracY * rangeY) }
        // 尺寸/区域变化时夹回界内；外部改了保存位置（设置页）也跟随。
        LaunchedEffect(rangeX, rangeY, settings.fracX, settings.fracY) {
            offsetX = (settings.fracX * rangeX).coerceIn(0f, rangeX)
            offsetY = (settings.fracY * rangeY).coerceIn(0f, rangeY)
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .width(with(density) { columnWidthPx.toDp() }),
        ) {
            Box(
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier.height(PET_BUBBLE_HEIGHT),
            ) {
                if (bubbleText != null) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 150.dp)
                            .background(
                                MiuixTheme.colorScheme.surface,
                                RoundedCornerShape(14.dp),
                            )
                            .border(
                                1.dp,
                                MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.35f),
                                RoundedCornerShape(14.dp),
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = bubbleText,
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            PetFigure(
                petId = settings.selectedId,
                mood = mood,
                imported = imported,
                animationName = animationOverride,
                live = true,
                roam = !isStreaming && bubbleText == null && !showMenu && !dragging,
                tier = runtimeTier,
                playbackRevision = if (mood == PetMood.Tap) revision else runtimeRevision,
                modifier = Modifier
                    .size(petSize)
                    .pointerInput(settings.selectedId) {
                        detectTapGestures(
                            onLongPress = { showMenu = true },
                            onTap = { currentTap(it.x > size.width / 2f) },
                        )
                    }
                    .pointerInput(rangeX, rangeY) {
                        detectDragGestures(
                            onDragStart = { dragging = true },
                            onDragCancel = { dragging = false },
                            onDragEnd = {
                                dragging = false
                                PetPrefs.update(context) { current ->
                                    current.copy(
                                        fracX = if (rangeX > 0f) {
                                            (offsetX / rangeX).coerceIn(0f, 1f)
                                        } else {
                                            current.fracX
                                        },
                                        fracY = if (rangeY > 0f) {
                                            (offsetY / rangeY).coerceIn(0f, 1f)
                                        } else {
                                            current.fracY
                                        },
                                    )
                                }
                            },
                        ) { change, dragAmount ->
                            change.consume()
                            offsetX = (offsetX + dragAmount.x).coerceIn(0f, rangeX)
                            offsetY = (offsetY + dragAmount.y).coerceIn(0f, rangeY)
                        }
                    },
            )
        }
    }
}

private fun lastTurnFailed(messages: List<AgentChatMessageUi>): Boolean {
    val tail = messages.takeLast(6)
    return tail.any { message ->
        (message is SystemNoticeMessageUi && message.code == SystemNoticeCode.RuntimeFailed) ||
            (message is ToolActivityMessageUi && message.status == ToolActivityStatusUi.Failed)
    } && tail.none { it is ThinkingMessageUi && it.isStreaming }
}

/** Codex uses its own transcript. Only matching engine/session status drives this surface. */
@Composable
internal fun RuntimeChatPetOverlay(engine: String, conversationId: String) {
    val runtime by PetRuntimeState.state.collectAsState()
    val matches = runtime.engine == engine && runtime.conversationId == conversationId
    ChatPetOverlay(
        messages = emptyList(), isStreaming = matches && runtime.running,
        runtimeMood = if (matches) runtime.mood else PetMood.Idle,
        runtimeBubble = runtime.bubble.takeIf { matches },
        runtimeTier = if (matches) runtime.subagentCount else 0,
        runtimeRevision = if (matches) runtime.updatedAt else 0L,
    )
}
