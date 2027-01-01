package io.github.mangi.eta.ui.pet.desktop

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Device-local display choices. Enabling the overlay always remains a user action. */
internal data class PetDesktopSettings(
    val enabled: Boolean = false,
    val opacity: Float = 1f,
    val fadeIdle: Boolean = true,
    val dockIdle: Boolean = true,
    val alwaysShow: Boolean = false,
    val continuousIdleAnimation: Boolean = false,
    val singleTapAsk: Boolean = false,
    val screenshotToCurrent: Boolean = false,
    val hiddenUntil: Long = 0L,
    val appShortcuts: List<String> = emptyList(),
    val positionX: Float = .96f,
    val positionY: Float = .70f,
)

internal object PetDesktopPrefs {
    private const val NAME = "pet_desktop"
    private val mutableSettings = MutableStateFlow(PetDesktopSettings())
    val settings: StateFlow<PetDesktopSettings> = mutableSettings.asStateFlow()
    private var initialized = false

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        mutableSettings.value = normalize(PetDesktopSettings(
            enabled = prefs.getBoolean("enabled", false),
            opacity = prefs.getFloat("opacity", 1f),
            fadeIdle = prefs.getBoolean("fade_idle", true),
            dockIdle = prefs.getBoolean("dock_idle", true),
            alwaysShow = prefs.getBoolean("always_show", false),
            continuousIdleAnimation = prefs.getBoolean("continuous_idle", false),
            singleTapAsk = prefs.getBoolean("tap_ask", false),
            screenshotToCurrent = prefs.getBoolean("screenshot_current", false),
            hiddenUntil = prefs.getLong("hidden_until", 0L),
            appShortcuts = prefs.getString("shortcuts", "").orEmpty().split('\n').filter(String::isNotBlank),
            positionX = prefs.getFloat("position_x", .96f),
            positionY = prefs.getFloat("position_y", .70f),
        ))
        initialized = true
    }

    @Synchronized
    fun update(context: Context, transform: (PetDesktopSettings) -> PetDesktopSettings) {
        init(context)
        val next = normalize(transform(mutableSettings.value))
        if (next == mutableSettings.value) return
        mutableSettings.value = next
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", next.enabled)
            .putFloat("opacity", next.opacity)
            .putBoolean("fade_idle", next.fadeIdle)
            .putBoolean("dock_idle", next.dockIdle)
            .putBoolean("always_show", next.alwaysShow)
            .putBoolean("continuous_idle", next.continuousIdleAnimation)
            .putBoolean("tap_ask", next.singleTapAsk)
            .putBoolean("screenshot_current", next.screenshotToCurrent)
            .putLong("hidden_until", next.hiddenUntil)
            .putString("shortcuts", next.appShortcuts.joinToString("\n"))
            .putFloat("position_x", next.positionX)
            .putFloat("position_y", next.positionY)
            .apply()
    }

    private fun normalize(value: PetDesktopSettings): PetDesktopSettings = value.copy(
        opacity = if (value.opacity.isFinite()) value.opacity.coerceIn(.05f, 1f) else 1f,
        hiddenUntil = value.hiddenUntil.coerceAtLeast(0L),
        appShortcuts = value.appShortcuts.map(String::trim).filter(String::isNotBlank).distinct().take(2),
        positionX = if (value.positionX.isFinite()) value.positionX.coerceIn(0f, 1f) else .96f,
        positionY = if (value.positionY.isFinite()) value.positionY.coerceIn(0f, 1f) else .70f,
    )
}
