package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

const val MIN_APPEARANCE_DENSITY_SCALE = 0.8f
const val MAX_APPEARANCE_DENSITY_SCALE = 1.1f
const val DEFAULT_APPEARANCE_DENSITY_SCALE = 1f

fun normalizeAppearanceDensityScale(value: Float): Float {
    if (!value.isFinite()) return DEFAULT_APPEARANCE_DENSITY_SCALE
    val clamped = value.coerceIn(MIN_APPEARANCE_DENSITY_SCALE, MAX_APPEARANCE_DENSITY_SCALE)
    return (clamped * 100f).roundToInt() / 100f
}

const val MIN_APPEARANCE_CARD_ALPHA = 0.2f
const val MAX_APPEARANCE_CARD_ALPHA = 1f
const val DEFAULT_APPEARANCE_CARD_ALPHA = 0.65f

fun normalizeAppearanceCardAlpha(value: Float): Float {
    if (!value.isFinite()) return DEFAULT_APPEARANCE_CARD_ALPHA
    val clamped = value.coerceIn(MIN_APPEARANCE_CARD_ALPHA, MAX_APPEARANCE_CARD_ALPHA)
    return (clamped * 100f).roundToInt() / 100f
}

const val MIN_APPEARANCE_BACKGROUND_SCRIM_ALPHA = 0f
const val MAX_APPEARANCE_BACKGROUND_SCRIM_ALPHA = 0.5f
const val DEFAULT_APPEARANCE_BACKGROUND_SCRIM_ALPHA = 0.08f

fun normalizeAppearanceBackgroundScrimAlpha(value: Float): Float {
    if (!value.isFinite()) return DEFAULT_APPEARANCE_BACKGROUND_SCRIM_ALPHA
    val clamped = value.coerceIn(
        MIN_APPEARANCE_BACKGROUND_SCRIM_ALPHA,
        MAX_APPEARANCE_BACKGROUND_SCRIM_ALPHA,
    )
    return (clamped * 100f).roundToInt() / 100f
}

@Serializable
data class AppearanceSettings(
    val themeMode: AppearanceThemeMode = AppearanceThemeMode.SYSTEM,
    val monetEnabled: Boolean = false,
    val paletteStyle: AppearancePaletteStyle = AppearancePaletteStyle.TONAL_SPOT,
    val accentColor: AppearanceAccentColor = AppearanceAccentColor.SYSTEM,
    val pureBlackEnabled: Boolean = false,
    val progressiveBlurEnabled: Boolean = true,
    // 玻璃化界面：卡片类组件使用半透明玻璃质感；默认开启，旧数据无此字段时按默认值兼容。
    val glassUiEnabled: Boolean = true,
    val swipeDismissEnabled: Boolean = true,
    val predictiveBackEnabled: Boolean = true,
    val densityScale: Float = DEFAULT_APPEARANCE_DENSITY_SCALE,
    // 聊天背景图：应用私有目录内图片文件的绝对路径，null 表示未设置。
    val chatBackgroundImagePath: String? = null,
    // 玻璃卡片不透明度（0.2~1.0，默认 0.65 让全局背景透出来），消费端在 GlassSurface 中乘到卡片背景色上。
    val cardAlpha: Float = DEFAULT_APPEARANCE_CARD_ALPHA,
    // 背景图暗化强度（0~0.5，默认 0.08 只留很薄一层保文字可读），外观设置可调。
    val backgroundScrimAlpha: Float = DEFAULT_APPEARANCE_BACKGROUND_SCRIM_ALPHA,
)

@Serializable
enum class AppearanceThemeMode(val persistedValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceThemeMode =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}

@Serializable
enum class AppearancePaletteStyle(val persistedValue: String) {
    TONAL_SPOT("tonal_spot"),
    NEUTRAL("neutral"),
    VIBRANT("vibrant"),
    EXPRESSIVE("expressive"),
    RAINBOW("rainbow"),
    FRUIT_SALAD("fruit_salad"),
    MONOCHROME("monochrome"),
    FIDELITY("fidelity"),
    CONTENT("content"),
    CMF("cmf");

    companion object {
        fun fromPersistedValue(value: String?): AppearancePaletteStyle =
            entries.firstOrNull { it.persistedValue == value } ?: TONAL_SPOT
    }
}

@Serializable
enum class AppearanceAccentColor(val persistedValue: String) {
    SYSTEM("system"),
    BLUE("blue"),
    PURPLE("purple"),
    PINK("pink"),
    RED("red"),
    ORANGE("orange"),
    YELLOW("yellow"),
    GREEN("green"),
    TEAL("teal");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceAccentColor =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}
