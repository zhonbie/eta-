package io.github.mangi.eta.ui.pet.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PetDesktopPolicyTest {
    @Test
    fun runtimeAndPrivacyConditionsOverrideAlwaysShow() {
        val settings = PetDesktopSettings(enabled = true, alwaysShow = true)
        assertTrue(show(settings))
        assertFalse(show(settings, allowed = false))
        assertFalse(show(settings, screenOn = false))
        assertFalse(show(settings, locked = true))
        assertFalse(show(settings, foreground = true))
        assertFalse(show(settings, automation = true))
        assertFalse(show(settings, yielded = true))
        assertFalse(show(settings.copy(hiddenUntil = 1_000_001L)))
        assertFalse(show(settings, captureUntil = 1_000_001L))
    }

    @Test
    fun attentionModeExpiresAndWorkOrBubblesBringItBack() {
        val settings = PetDesktopSettings(enabled = true)
        assertFalse(show(settings, lastActivity = 600_000L))
        assertTrue(show(settings, lastActivity = 999_999L))
        assertTrue(show(settings, lastActivity = 600_000L, running = true))
        assertTrue(show(settings, lastActivity = 600_000L, bubble = true))
    }

    @Test
    fun idleOpacityKeepsBusyPetAtSelectedBrightness() {
        val settings = PetDesktopSettings(opacity = .5f)
        assertEquals(.5f, PetDesktopPolicy.opacity(settings, 20_000, true))
        assertEquals(.3f, PetDesktopPolicy.opacity(settings, 20_000, false))
        assertEquals(.5f, PetDesktopPolicy.opacity(settings.copy(fadeIdle = false), 20_000, false))
    }

    private fun show(
        settings: PetDesktopSettings,
        allowed: Boolean = true,
        screenOn: Boolean = true,
        locked: Boolean = false,
        foreground: Boolean = false,
        automation: Boolean = false,
        running: Boolean = false,
        bubble: Boolean = false,
        lastActivity: Long = 999_999L,
        captureUntil: Long = 0L,
        yielded: Boolean = false,
    ) = PetDesktopPolicy.shouldShow(
        settings, 1_000_000L, allowed, screenOn, locked, foreground, automation,
        running, bubble, lastActivity, captureUntil, yielded,
    )
}
