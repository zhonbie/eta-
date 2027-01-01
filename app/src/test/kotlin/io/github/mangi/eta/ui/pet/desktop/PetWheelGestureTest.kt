package io.github.mangi.eta.ui.pet.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PetWheelGestureTest {
    private val targets = listOf(
        PetWheelTarget("ask", 70f, 100f, 20f),
        PetWheelTarget("new", 130f, 100f, 20f),
    )

    @Test
    fun releasingAfterLongPressWithoutMovingKeepsMenuOpen() {
        val gesture = gesture()
        assertNull(gesture.update(102f, 100f, targets))
        assertEquals(PetWheelRelease.KeepOpen, gesture.release())
    }

    @Test
    fun releasesTheActionUnderThePointer() {
        val gesture = gesture()
        assertEquals("ask", gesture.update(70f, 100f, targets))
        assertEquals("new", gesture.update(130f, 100f, targets))
        assertEquals(PetWheelRelease.Execute("new"), gesture.release())
    }

    @Test
    fun draggingBackToThePetOrOutsideTheMenuCancelsTheAction() {
        for ((x, y) in listOf(100f to 100f, 100f to 160f)) {
            val gesture = gesture()
            assertEquals("ask", gesture.update(70f, 100f, targets))
            assertNull(gesture.update(x, y, targets))
            assertEquals(PetWheelRelease.Cancel, gesture.release())
        }
    }

    private fun gesture() = PetWheelGesture(100f, 100f, movementSlop = 8f, cancelRadius = 24f)
}
