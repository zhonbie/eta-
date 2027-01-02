package io.github.mangi.eta.ui.pet.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.pet.ImportedPet
import io.github.mangi.eta.ui.pet.PetFigure
import io.github.mangi.eta.ui.pet.PetMood
import io.github.mangi.eta.ui.pet.PetSettings
import kotlin.math.hypot

internal data class PetDesktopUi(
    val mood: PetMood = PetMood.Idle,
    val opacity: Float = 1f,
    val playing: Boolean = true,
    val animationName: String? = null,
    val tier: Int = 0,
    val playbackRevision: Long = 0L,
    val bubble: String? = null,
    val menuOpen: Boolean = false,
    val askOpen: Boolean = false,
    val engine: String = "eta",
    val askText: String = "",
    val shortcuts: List<Pair<String, String>> = emptyList(),
)

private val panelColor = Color(0xF5F7F4FF)
private val inkColor = Color(0xFF29263B)
private val borderColor = Color(0x33796BA0)

@Composable
internal fun PetDesktopContent(
    settings: PetSettings,
    imported: ImportedPet?,
    ui: PetDesktopUi,
    onTap: (Offset, Boolean) -> Unit,
    onWheelStart: () -> Unit,
    onWheelFinish: (PetWheelRelease) -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onAction: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onPromptChange: (String) -> Unit,
    onDismissBubble: () -> Unit,
) {
    var selectedAction by remember { mutableStateOf<String?>(null) }
    var petCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val targets = remember { mutableMapOf<String, PetWheelTarget>() }
    val density = LocalDensity.current.density
    val currentTap by rememberUpdatedState(onTap)
    val currentWheelStart by rememberUpdatedState(onWheelStart)
    val currentWheelFinish by rememberUpdatedState(onWheelFinish)
    val currentDrag by rememberUpdatedState(onDrag)
    val currentDragEnd by rememberUpdatedState(onDragEnd)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (ui.askOpen) {
            val prompt = ui.askText
            Column(
                Modifier.width(250.dp).background(panelColor, RoundedCornerShape(18.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(18.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    BasicText(
                        text = stringResource(R.string.pet_desktop_ask_engine, ui.engine),
                        style = TextStyle(color = inkColor, fontSize = 12.sp),
                    )
                    ActionText(stringResource(R.string.pet_desktop_close)) { onAction("close") }
                }
                BasicTextField(
                    value = prompt,
                    onValueChange = onPromptChange,
                    modifier = Modifier.fillMaxWidth().height(90.dp)
                        .background(Color.White, RoundedCornerShape(10.dp)).padding(9.dp),
                    textStyle = TextStyle(color = inkColor, fontSize = 15.sp),
                    decorationBox = { field ->
                        Box {
                            if (prompt.isEmpty()) BasicText(
                                stringResource(R.string.pet_desktop_ask_hint),
                                style = TextStyle(color = inkColor.copy(alpha = .5f), fontSize = 14.sp),
                            )
                            field()
                        }
                    },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ActionText(stringResource(R.string.pet_desktop_voice)) { onAction("voice") }
                    ActionText(stringResource(R.string.pet_desktop_new)) { onAction("new") }
                    ActionText(stringResource(R.string.pet_desktop_send)) {
                        if (prompt.isNotBlank()) onSubmit(prompt.trim())
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        } else if (!ui.bubble.isNullOrBlank()) {
            Column(
                Modifier.width(240.dp).background(panelColor, RoundedCornerShape(16.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(16.dp)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                BasicText(
                    text = ui.bubble,
                    style = TextStyle(color = inkColor, fontSize = 13.sp),
                    modifier = Modifier.height(88.dp).verticalScroll(rememberScrollState())
                        .pointerInput(ui.bubble) {
                            var horizontal = 0f
                            detectDragGestures(
                                onDragStart = { horizontal = 0f },
                                onDragEnd = { if (horizontal < -45f) onDismissBubble() },
                            ) { change, amount ->
                                if (kotlin.math.abs(amount.x) > kotlin.math.abs(amount.y)) {
                                    horizontal += amount.x
                                    change.consume()
                                }
                            }
                        },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ActionText(stringResource(R.string.pet_desktop_open)) { onAction("open") }
                    ActionText(stringResource(R.string.pet_desktop_ask)) { onAction("ask") }
                    ActionText(stringResource(R.string.pet_desktop_close), onDismissBubble)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        if (ui.menuOpen) {
            Box(Modifier.size(250.dp, 152.dp)) {
                val actions = listOf(
                    Triple("ask", R.string.pet_desktop_ask, Alignment.BottomStart),
                    Triple("new", R.string.pet_desktop_new, Alignment.CenterStart),
                    Triple("screenshot", R.string.pet_desktop_screenshot, Alignment.TopCenter),
                    Triple("settings", R.string.pet_desktop_settings, Alignment.CenterEnd),
                    Triple("hide", R.string.pet_desktop_hide, Alignment.BottomEnd),
                )
                actions.forEach { (action, label, alignment) ->
                    Box(
                        Modifier.align(alignment).size(72.dp)
                            .onGloballyPositioned { coordinates ->
                                val center = coordinates.localToScreen(Offset(coordinates.size.width / 2f, coordinates.size.height / 2f))
                                targets[action] = PetWheelTarget(action, center.x, center.y, minOf(coordinates.size.width, coordinates.size.height) / 2f)
                            }
                            .background(if (selectedAction == action) Color(0xFFE2D7FF) else panelColor, CircleShape)
                            .border(if (selectedAction == action) 2.dp else 1.dp, borderColor, CircleShape)
                            .clickable { onAction(action) }.padding(6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            stringResource(label),
                            style = TextStyle(color = inkColor, fontSize = 12.sp),
                        )
                    }
                }
            }
            ui.shortcuts.forEach { (packageName, label) ->
                ActionText(label) { onAction("app:$packageName") }
            }
        }
        PetFigure(
            petId = settings.selectedId,
            mood = ui.mood,
            imported = imported,
            playing = ui.playing,
            animationName = ui.animationName,
            tier = ui.tier,
            live = true,
            playbackRevision = ui.playbackRevision,
            modifier = Modifier.size(settings.sizeDp.dp).alpha(ui.opacity)
                .onGloballyPositioned { petCoordinates = it }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        fun screen(position: Offset): Offset = petCoordinates?.takeIf { it.isAttached }
                            ?.localToScreen(position) ?: position
                        val origin = screen(down.position)
                        var last = origin
                        var phase = 0 // stationary press, tap, drag, or cancellation
                        val beforeLongPress = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (phase == 0) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || change.isConsumed || event.changes.count { it.pressed } > 1) {
                                    phase = 3
                                } else {
                                    val position = screen(change.position)
                                    if (!change.pressed) phase = 1
                                    else if (hypot((position.x - origin.x).toDouble(), (position.y - origin.y).toDouble()) > viewConfiguration.touchSlop) {
                                        phase = 2
                                        currentDrag(position.x - last.x, position.y - last.y)
                                    }
                                    last = position
                                    change.consume()
                                }
                            }
                            phase
                        }
                        if (beforeLongPress == 1) currentTap(origin, down.position.x > size.width / 2f)
                        else if (beforeLongPress == 2) {
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (change.isConsumed || !change.pressed || event.changes.count { it.pressed } > 1) break
                                    val position = screen(change.position)
                                    currentDrag(position.x - last.x, position.y - last.y)
                                    last = position
                                    change.consume()
                                }
                            } finally {
                                currentDragEnd()
                            }
                        } else if (beforeLongPress == null) {
                            val wheel = PetWheelGesture(origin.x, origin.y, viewConfiguration.touchSlop, 24f * density)
                            currentWheelStart()
                            var result: PetWheelRelease = PetWheelRelease.Cancel
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (change.isConsumed || event.changes.count { it.pressed } > 1) break
                                    val position = screen(change.position)
                                    selectedAction = wheel.update(position.x, position.y, targets.values)
                                    change.consume()
                                    if (!change.pressed) {
                                        result = wheel.release()
                                        break
                                    }
                                }
                            } finally {
                                selectedAction = null
                                currentWheelFinish(result)
                            }
                        }
                    }
                },
        )
    }
}

@Composable
private fun ActionText(text: String, onClick: () -> Unit) {
    BasicText(
        text = text,
        style = TextStyle(color = Color(0xFF67559E), fontSize = 13.sp),
        modifier = Modifier.clickable(onClick = onClick).padding(5.dp),
    )
}
