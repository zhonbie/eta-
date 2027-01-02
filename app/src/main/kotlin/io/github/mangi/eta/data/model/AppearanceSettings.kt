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
    // 简洁模式：只隐藏勾选模块的入口，不删数据、不停功能；关掉即恢复。旧数据无此字段时默认关。
    val simpleModeEnabled: Boolean = false,
    // 简洁模式下要隐藏入口的模块集合；旧数据无此字段时用默认低频模块集合。
    val simpleModeHiddenModules: Set<SimpleModeModule> = DEFAULT_SIMPLE_MODE_HIDDEN_MODULES,
    // 跟随背景图取色：用全局背景图提取的主色作强调色种子，优先级高于 accentColor。
    val wallpaperAccentEnabled: Boolean = false,
    // 背景图主色种子（ARGB）缓存，换图时后台重算并覆盖；null 表示尚未提取或无背景图。
    val wallpaperAccentSeedArgb: Int? = null,
    // 桌面图标样式（activity-alias 切换），旧数据默认人物图。
    val launcherIconStyle: AppearanceLauncherIconStyle = AppearanceLauncherIconStyle.CHARACTER,
    // 精简历史：对话里思考/工具的工作过程默认只显示一行摘要（进行中也不自动展开），
    // 点开仍能看完整工具详情。旧数据无此字段时默认关。
    val compactHistoryEnabled: Boolean = false,
    // 全局背景模式：null 为旧数据（有自定义图按 CUSTOM、无图按新默认图 DEFAULT_IMAGE）。
    // DEFAULT_IMAGE=内置默认背景图，GRADIENT=浅蓝紫渐变（原默认），CUSTOM=用户自选图。
    val backgroundMode: AppearanceBackgroundMode? = null,
    // 启动动画：默认开，播内置视频；可关，也可换成用户自选视频。
    val startupAnimationEnabled: Boolean = true,
    // 用户自选启动动画视频在应用私有目录的绝对路径，null 表示用内置默认动画。
    val startupAnimationCustomPath: String? = null,
    // 终端壁纸：null=用默认背景图，路径=自定义图；开关关=纯色终端。
    val terminalWallpaperEnabled: Boolean = true,
    val terminalBackgroundImagePath: String? = null,
    // 终端壁纸不透明度 0~1，默认 0.35 保文字可读。
    val terminalBackgroundAlpha: Float = 0.35f,
    // 工作过程、子智能体和工具时间线标题的渐变颜色（ARGB）。
    val workGradientStartArgb: Int = 0xFF2F6BFF.toInt(),
    val workGradientEndArgb: Int = 0xFF7C3AED.toInt(),
) {
    /** 实际生效的背景模式，兼容旧数据无 backgroundMode 字段。 */
    val effectiveBackgroundMode: AppearanceBackgroundMode
        get() = backgroundMode ?: if (chatBackgroundImagePath.isNullOrBlank()) {
            AppearanceBackgroundMode.DEFAULT_IMAGE
        } else {
            AppearanceBackgroundMode.CUSTOM
        }

    /** 是否有可用的自选强调色种子（非系统强调色，或已提取到背景图主色）。 */
    val hasCustomAccentSeed: Boolean
        get() = accentColor != AppearanceAccentColor.SYSTEM ||
            (wallpaperAccentEnabled && wallpaperAccentSeedArgb != null)

    /** 简洁模式是否隐藏该模块入口。只藏入口，功能与数据不受影响。 */
    fun isSimpleModeModuleHidden(module: SimpleModeModule): Boolean =
        simpleModeEnabled && module in simpleModeHiddenModules
}

/** 简洁模式可隐藏入口的模块。persistedValue 落盘，新增模块只能往后加、不要改已有值。 */
@Serializable
enum class SimpleModeModule(val persistedValue: String) {
    CODING_AGENTS("coding_agents"),
    CONNECTORS("connectors"),
    MCP_SERVERS("mcp_servers"),
    CHARACTERS("characters"),
    SCHEDULED_TASKS("scheduled_tasks"),
    SUBAGENTS("subagents"),
    SPACES("spaces"),
    COMFYUI("comfyui"),
    IMAGE_GEN("image_gen"),
    LINUX_ENVIRONMENT("linux_environment"),
    TOOLS("tools"),
    WEB_TOOLS("web_tools"),
    TOKEN_USAGE("token_usage"),
    BALANCE("balance"),
    MEMORY("memory");

    companion object {
        fun fromPersistedValue(value: String?): SimpleModeModule? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/** 简洁模式默认隐藏的低频模块；用户可在外观设置里逐项勾选增减。 */
val DEFAULT_SIMPLE_MODE_HIDDEN_MODULES: Set<SimpleModeModule> = setOf(
    SimpleModeModule.CODING_AGENTS,
    SimpleModeModule.CONNECTORS,
    SimpleModeModule.MCP_SERVERS,
    SimpleModeModule.CHARACTERS,
    SimpleModeModule.SCHEDULED_TASKS,
    SimpleModeModule.SUBAGENTS,
    SimpleModeModule.SPACES,
    SimpleModeModule.COMFYUI,
)

/** 桌面图标样式，与 AndroidManifest 里的 activity-alias 一一对应。 */
@Serializable
enum class AppearanceLauncherIconStyle(val persistedValue: String) {
    CHARACTER("character"),
    NANAN("nanan"),
    NANAN_DARK("nanan_dark"),
    // 「白泽」两字透明底（无背景），深浅桌面靠白字面+深描边可读。
    BAIZE_TEXT("baize_text"),
    // 「白泽」书法黑底。
    BAIZE_CALLIGRAPHY("baize_calligraphy");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceLauncherIconStyle =
            entries.firstOrNull { it.persistedValue == value } ?: CHARACTER
    }
}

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

/** 全局背景模式。persistedValue 落盘，新增只能往后加、不要改已有值。 */
@Serializable
enum class AppearanceBackgroundMode(val persistedValue: String) {
    DEFAULT_IMAGE("default_image"),
    GRADIENT("gradient"),
    CUSTOM("custom");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceBackgroundMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}
