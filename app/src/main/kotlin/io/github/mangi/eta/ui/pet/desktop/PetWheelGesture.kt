package io.github.mangi.eta.ui.pet.desktop

import kotlin.math.hypot

/** Screen-space targets remain valid when opening the wheel resizes its overlay window. */
internal data class PetWheelTarget(val action: String, val centerX: Float, val centerY: Float, val radius: Float) {
    fun contains(x: Float, y: Float): Boolean = radius > 0f &&
        hypot((x - centerX).toDouble(), (y - centerY).toDouble()) <= radius
}

internal sealed interface PetWheelRelease {
    data object KeepOpen : PetWheelRelease
    data object Cancel : PetWheelRelease
    data class Execute(val action: String) : PetWheelRelease
}

/** Tracks deliberate movement after a long press. A stationary release leaves the clickable menu open. */
internal class PetWheelGesture(
    private val originX: Float,
    private val originY: Float,
    private val movementSlop: Float,
    private val cancelRadius: Float,
) {
    private var moved = false
    var selectedAction: String? = null
        private set

    fun update(x: Float, y: Float, targets: Collection<PetWheelTarget>): String? {
        if (!x.isFinite() || !y.isFinite()) {
            moved = true
            selectedAction = null
            return null
        }
        val distance = hypot((x - originX).toDouble(), (y - originY).toDouble())
        if (distance > movementSlop) moved = true
        selectedAction = if (moved && distance > cancelRadius) {
            targets.filter { it.contains(x, y) }
                .minByOrNull { hypot((x - it.centerX).toDouble(), (y - it.centerY).toDouble()) }
                ?.action
        } else null
        return selectedAction
    }

    fun release(): PetWheelRelease = when {
        !moved -> PetWheelRelease.KeepOpen
        selectedAction != null -> PetWheelRelease.Execute(selectedAction!!)
        else -> PetWheelRelease.Cancel
    }
}
