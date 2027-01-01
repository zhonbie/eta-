package io.github.mangi.eta.ui.pet.desktop

/** Kept independent of Android so permission and visibility changes are deterministic. */
internal object PetDesktopPolicy {
    const val RECENT_ACTIVITY_MS = 5 * 60_000L
    const val FADE_IDLE_MS = 10_000L
    const val DOCK_IDLE_MS = 30_000L
    const val SLEEP_IDLE_MS = 60_000L

    fun shouldShow(
        settings: PetDesktopSettings,
        now: Long,
        allowed: Boolean,
        screenOn: Boolean,
        locked: Boolean,
        appForeground: Boolean,
        automationBusy: Boolean,
        running: Boolean,
        hasBubble: Boolean,
        lastActivity: Long,
        captureHiddenUntil: Long,
        temporarilyYielded: Boolean,
    ): Boolean = settings.enabled && allowed && screenOn && !locked && !appForeground &&
        !automationBusy && !temporarilyYielded && now >= settings.hiddenUntil &&
        now >= captureHiddenUntil &&
        (settings.alwaysShow || running || hasBubble || now - lastActivity < RECENT_ACTIVITY_MS)

    fun opacity(settings: PetDesktopSettings, idleFor: Long, running: Boolean): Float =
        settings.opacity * if (settings.fadeIdle && !running && idleFor >= FADE_IDLE_MS) .6f else 1f
}
