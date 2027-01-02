package io.github.mangi.eta.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import io.github.mangi.eta.data.model.AppearanceAccentColor
import io.github.mangi.eta.data.model.AppearanceBackgroundMode
import io.github.mangi.eta.data.model.AppearancePaletteStyle
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.model.AppearanceThemeMode
import io.github.mangi.eta.data.model.DEFAULT_APPEARANCE_DENSITY_SCALE
import io.github.mangi.eta.data.model.normalizeAppearanceDensityScale
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.components.ChatBackgroundLayer
import io.github.mangi.eta.ui.components.DefaultBackgroundImageLayer
import io.github.mangi.eta.ui.components.DefaultGradientBackground
import io.github.mangi.eta.ui.components.defaultBackgroundFallbackColor
import io.github.mangi.eta.ui.components.DemandSceneBackdrop
import io.github.mangi.eta.ui.components.LocalSteppedAnimationClock
import io.github.mangi.eta.ui.components.TopLayerHost
import io.github.mangi.eta.ui.components.TopLayerState
import io.github.mangi.eta.ui.components.captureGlassBackdrop
import io.github.mangi.eta.ui.components.extractWallpaperAccentSeedArgb
import io.github.mangi.eta.ui.components.rememberGlassBackdrop
import io.github.mangi.eta.ui.components.rememberSteppedAnimationClock
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
import top.yukonga.miuix.kmp.theme.platformDynamicColors
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.MiuixPopupHost

@Composable
fun AgentAppTheme(
    appearance: AppearanceSettings,
    provideGlassHost: Boolean = false,
    captureSceneBackdrop: Boolean = provideGlassHost,
    applyDensityScale: Boolean = true,
    onResolvedDarkModeChange: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (appearance.themeMode) {
        AppearanceThemeMode.SYSTEM -> systemDark
        AppearanceThemeMode.LIGHT -> false
        AppearanceThemeMode.DARK -> true
    }
    // 跟随背景图取色但种子缓存为空（旧数据/刚打开开关）时后台提取主色并回填，
    // 之后换图由外观设置页在导入成功后重算覆盖；提取失败保持原配色。
    LaunchedEffect(
        appearance.wallpaperAccentEnabled,
        appearance.chatBackgroundImagePath,
        appearance.wallpaperAccentSeedArgb,
    ) {
        val path = appearance.chatBackgroundImagePath
        if (appearance.wallpaperAccentEnabled && !path.isNullOrBlank() &&
            appearance.wallpaperAccentSeedArgb == null
        ) {
            val seed = extractWallpaperAccentSeedArgb(path)
            if (seed != null) {
                AppearanceSettingsRepository.update { current ->
                    if (current.chatBackgroundImagePath == path &&
                        current.wallpaperAccentSeedArgb == null
                    ) {
                        current.copy(wallpaperAccentSeedArgb = seed)
                    } else {
                        current
                    }
                }
            }
        }
    }
    val controller = rememberAppearanceThemeController(
        appearance = appearance,
        isDark = isDark,
        preserveSystemMode = true,
    )

    var lastNotifiedDarkMode by remember { mutableStateOf<Boolean?>(null) }
    SideEffect {
        if (lastNotifiedDarkMode != isDark) {
            lastNotifiedDarkMode = isDark
            onResolvedDarkModeChange(isDark)
        }
    }

    MiuixTheme(controller = controller) {
        // MiuixTheme 的 LocalColors 持有原地更新的 mutableStateOf 属性；直接读取并派生纯黑配色，
        // 让 Compose 快照跟踪所有 53 个色值字段，避免以可变 Colors 引用做 remember key 导致切换遗漏。
        val baseColors = MiuixTheme.colorScheme
        val themedColors = applyPureBlackBackground(baseColors, appearance, isDark)
        val baseDensity = LocalDensity.current
        val effectiveScale = if (applyDensityScale) {
            normalizeAppearanceDensityScale(appearance.densityScale)
        } else {
            DEFAULT_APPEARANCE_DENSITY_SCALE
        }
        val appDensity = remember(baseDensity, effectiveScale) {
            if (effectiveScale == DEFAULT_APPEARANCE_DENSITY_SCALE) {
                baseDensity
            } else {
                Density(
                    density = baseDensity.density * effectiveScale,
                    fontScale = baseDensity.fontScale,
                )
            }
        }

        MiuixTheme(colors = themedColors) {
            CompositionLocalProvider(
                LocalContentColor provides themedColors.onBackground,
                LocalAppearanceSettings provides appearance,
                LocalResolvedDarkMode provides isDark,
                LocalPlatformDensity provides baseDensity,
                LocalDensity provides appDensity,
                LocalSteppedAnimationClock provides rememberSteppedAnimationClock(),
            ) {
                if (provideGlassHost) {
                    val surfaceColor = themedColors.surface
                    // 全局背景图：铺在根层所有主要页面之下（聊天/设置/二级页统一透出），
                    // 并单独录制成背景专用 backdrop，供气泡/卡片/胶囊采样做真实模糊；
                    // 背景层不含前景，采样不会自引用。无图时只录制主题底色，
                    // 玻璃件采样到的即纯色底，效果退化为半透明色调 + 高光描边。
                    // 背景模式：默认图（新默认）/ 渐变（原默认）/ 自定义图。
                    // 自定义模式但路径为空时回退默认图，不留空白底。
                    val backgroundMode = appearance.effectiveBackgroundMode
                    val hasCustomBackgroundImage =
                        backgroundMode == AppearanceBackgroundMode.CUSTOM &&
                            !appearance.chatBackgroundImagePath.isNullOrBlank()
                    val hasDefaultBackgroundImage =
                        backgroundMode == AppearanceBackgroundMode.DEFAULT_IMAGE ||
                            (backgroundMode == AppearanceBackgroundMode.CUSTOM &&
                                appearance.chatBackgroundImagePath.isNullOrBlank())
                    val hasBackgroundImage = hasCustomBackgroundImage || hasDefaultBackgroundImage
                    // 渐变模式用浅蓝紫渐变作全局背景；纯黑模式是用户显式选择，不叠渐变。
                    val useDefaultGradient = !hasBackgroundImage &&
                        !(appearance.pureBlackEnabled && isDark)
                    // 有背景图时 backdrop 填充/fallback 全透明：垫实色会在发送消息等
                    // 重组、场景采样未挂载时整屏盖住背景图（变白）；默认渐变时
                    // fallback 用渐变代表色；纯黑时保持主题实色。
                    val backdropColor = when {
                        hasBackgroundImage -> Color.Transparent
                        useDefaultGradient -> defaultBackgroundFallbackColor(isDark)
                        else -> surfaceColor
                    }
                    val backgroundBackdrop = rememberGlassBackdrop()
                    val delegateBackdrop = if (captureSceneBackdrop) rememberGlassBackdrop() else null
                    val sceneBackdrop = remember(delegateBackdrop, backdropColor) {
                        delegateBackdrop?.let { DemandSceneBackdrop(it, fallbackColor = backdropColor) }
                    }
                    val topLayer = remember { TopLayerState() }
                    var hasActiveMiuixPopup by remember { mutableStateOf(false) }
                    var hasActiveTopLayerOverlay by remember { mutableStateOf(false) }
                    val hasActiveOverlay = captureSceneBackdrop && (hasActiveMiuixPopup || hasActiveTopLayerOverlay)
                    val captureActive = captureSceneBackdrop && (hasActiveOverlay || sceneBackdrop?.isActive == true)
                    if (sceneBackdrop != null) {
                        SideEffect {
                            sceneBackdrop.fallbackColor = backdropColor
                            sceneBackdrop.setDelegateAttached(captureActive)
                        }
                        LaunchedEffect(sceneBackdrop.isActive, hasActiveOverlay) {
                            if (!sceneBackdrop.isActive || hasActiveOverlay) return@LaunchedEffect
                            while (sceneBackdrop.isActive && !hasActiveOverlay) {
                                delay(250L)
                                sceneBackdrop.refreshIdleState()
                            }
                        }
                    }
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        // 根层背景层始终绘制（图/渐变/纯黑底），Scaffold 透明不盖它。
                        containerColor = Color.Transparent,
                        contentWindowInsets = WindowInsets(0),
                        popupHost = {
                            Box(
                                modifier = Modifier.onSizeChanged { size ->
                                    if (captureSceneBackdrop) {
                                        hasActiveMiuixPopup = size.width > 0 && size.height > 0
                                    }
                                },
                            ) {
                                MiuixPopupHost()
                            }
                        },
                    ) {
                        CompositionLocalProvider(
                            LocalGlassSceneBackdrop provides sceneBackdrop,
                            LocalGlassBackgroundBackdrop provides backgroundBackdrop,
                            LocalTopLayer provides topLayer,
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .captureGlassBackdrop(
                                            if (captureActive) delegateBackdrop else null,
                                        ),
                                ) {
                                    // 背景层位于场景录制层内，弹窗玻璃采样到的也是带背景的画面；
                                    // 同时被 backgroundBackdrop 单独录制，供前景玻璃件采样。
                                    // 有背景图只铺图（不叠渐变覆盖）；无图铺默认深紫蓝
                                    // 渐变；纯黑模式只垫主题底色。
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(backdropColor)
                                            .captureGlassBackdrop(backgroundBackdrop),
                                    ) {
                                        if (hasCustomBackgroundImage) {
                                            ChatBackgroundLayer(
                                                path = appearance.chatBackgroundImagePath,
                                                isDark = isDark,
                                                modifier = Modifier.fillMaxSize(),
                                                scrimAlpha = appearance.backgroundScrimAlpha,
                                            )
                                        } else if (hasDefaultBackgroundImage) {
                                            DefaultBackgroundImageLayer(
                                                isDark = isDark,
                                                modifier = Modifier.fillMaxSize(),
                                                scrimAlpha = appearance.backgroundScrimAlpha,
                                            )
                                        } else if (useDefaultGradient) {
                                            DefaultGradientBackground(
                                                isDark = isDark,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                    content()
                                }
                                TopLayerHost(
                                    state = topLayer,
                                    onActiveOverlayChanged = {
                                        if (captureSceneBackdrop) hasActiveTopLayerOverlay = it
                                    },
                                )
                            }
                        }
                    }
                } else {
                    content()
                }
            }
        }
    }
}

private val DefaultLightHomePaneColor = Color(0xFFF3F3F3)
private val DefaultDarkHomeCanvasColor = Color(0xFF141414)
private val DefaultDarkHomePaneColor = Color(0xFF1C1C1C)

/**
 * 首页聊天舞台的局部 Miuix 主题投影：
 * - 设置等二级页保留 Miuix 原生配色（经典深色下为 `#000000` + `#242424` 卡片）；
 * - 浅色下将 `surfaceVariant` 定为 Miuix 柔和浅灰（经典 `#F3F3F3` / Monet `surfaceContainer`），
 *   让白色玻璃按钮、搜索胶囊、快捷功能卡片与选中对话白块都能在浅灰底上通透浮起，避免白底叠白玻璃发灰；
 * - 经典深色下对齐 Miuix Monet 深色 HCT tone 阶梯，采用纯中性炭灰 `#141414` 作为阅读画布、
 *   `#1C1C1C` 作为侧边栏与轻卡片的 `surfaceVariant`，避免纯黑眩光并让 `surface` / `surfaceVariant` /
 *   `surfaceContainer` / `surfaceContainerHigh` 四层层级自然贯通所有 Miuix 与聊天组件。
 */
@Composable
internal fun HomeChatTheme(content: @Composable () -> Unit) {
    val homeColors = resolveHomeChatColors(
        baseColors = MiuixTheme.colorScheme,
        appearance = LocalAppearanceSettings.current,
        isDark = LocalResolvedDarkMode.current,
    )
    MiuixTheme(colors = homeColors) {
        CompositionLocalProvider(
            LocalContentColor provides homeColors.onBackground,
            content = content,
        )
    }
}

internal fun resolveHomeChatColors(
    baseColors: Colors,
    appearance: AppearanceSettings,
    isDark: Boolean,
): Colors {
    if (!isDark) {
        val lightPane = if (appearance.monetEnabled || appearance.hasCustomAccentSeed) {
            baseColors.surfaceContainer
        } else {
            DefaultLightHomePaneColor
        }
        return baseColors.copy(surfaceVariant = lightPane)
    }
    val pureBlack = (appearance.monetEnabled || appearance.hasCustomAccentSeed) &&
        appearance.pureBlackEnabled
    val isClassicDark = !appearance.monetEnabled && !appearance.hasCustomAccentSeed &&
        baseColors.surface.luminance() <= 0.004f
    val canvas = when {
        pureBlack -> Color.Black
        isClassicDark -> DefaultDarkHomeCanvasColor
        else -> baseColors.surface
    }
    val paneSurface = when {
        pureBlack -> lerp(Color.Black, baseColors.surfaceContainer, 0.75f)
        isClassicDark -> DefaultDarkHomePaneColor
        else -> lerp(canvas, baseColors.surfaceContainer, 0.50f)
    }
    return if (isClassicDark) {
        val ink = baseColors.onSurface.copy(alpha = 1f)
        baseColors.copy(
            background = canvas,
            surface = canvas,
            surfaceVariant = paneSurface,
            // 对齐 Miuix Monet 深色阶梯（65% / 45%+），保证过程摘要、时间与细小操作图标在炭灰底上清晰易读。
            onSurfaceVariantSummary = ink.copy(alpha = 0.65f),
            onSurfaceVariantActions = ink.copy(alpha = 0.48f),
        )
    } else {
        baseColors.copy(
            background = if (pureBlack) Color.Black else baseColors.background,
            surface = canvas,
            surfaceVariant = paneSurface,
        )
    }
}

@Composable
internal fun rememberAppearanceThemeColors(
    appearance: AppearanceSettings,
    isDark: Boolean,
): Colors {
    val rawColors = rememberAppearanceThemeController(
        appearance = appearance,
        isDark = isDark,
        preserveSystemMode = false,
    ).currentColors()
    return remember(
        rawColors,
        appearance.monetEnabled,
        appearance.pureBlackEnabled,
        appearance.hasCustomAccentSeed,
        isDark,
    ) {
        applyPureBlackBackground(rawColors, appearance, isDark)
    }
}

@Composable
private fun rememberAppearanceThemeController(
    appearance: AppearanceSettings,
    isDark: Boolean,
    preserveSystemMode: Boolean,
): ThemeController {
    // 强调色与 Monet 解耦：关 Monet 时选了非系统强调色（或跟随背景图取色且已有种子），
    // 也走 miuix 种子配色（Monet* 模式 + keyColor）；只有系统强调色且关 Monet 才用经典配色。
    // 有背景图时种子只染控件/高光，背景图仍由根层 ChatBackgroundLayer 原样铺设，不盖图；
    // 液态玻璃采样的是背景 backdrop，与种子配色互不影响，可共存。
    val wallpaperSeedColor = if (appearance.wallpaperAccentEnabled) {
        appearance.wallpaperAccentSeedArgb?.let { Color(it) }
    } else {
        null
    }
    val useSeedScheme = appearance.monetEnabled || wallpaperSeedColor != null ||
        appearance.accentColor != AppearanceAccentColor.SYSTEM
    val colorSchemeMode = when {
        !preserveSystemMode && useSeedScheme && isDark -> ColorSchemeMode.MonetDark
        !preserveSystemMode && useSeedScheme -> ColorSchemeMode.MonetLight
        !preserveSystemMode && isDark -> ColorSchemeMode.Dark
        !preserveSystemMode -> ColorSchemeMode.Light
        !useSeedScheme && appearance.themeMode == AppearanceThemeMode.LIGHT -> ColorSchemeMode.Light
        !useSeedScheme && appearance.themeMode == AppearanceThemeMode.DARK -> ColorSchemeMode.Dark
        !useSeedScheme -> ColorSchemeMode.System
        appearance.themeMode == AppearanceThemeMode.LIGHT -> ColorSchemeMode.MonetLight
        appearance.themeMode == AppearanceThemeMode.DARK -> ColorSchemeMode.MonetDark
        else -> ColorSchemeMode.MonetSystem
    }
    val systemSeedColor = if (
        appearance.monetEnabled &&
        appearance.accentColor == AppearanceAccentColor.SYSTEM &&
        appearance.paletteStyle != AppearancePaletteStyle.TONAL_SPOT
    ) {
        platformDynamicColors(isDark).primary
    } else {
        null
    }
    val keyColor = when {
        wallpaperSeedColor != null -> wallpaperSeedColor
        appearance.accentColor != AppearanceAccentColor.SYSTEM ->
            appearance.accentColor.seedColor()
        appearance.monetEnabled -> systemSeedColor
        else -> null
    }
    return remember(colorSchemeMode, keyColor, appearance.paletteStyle, isDark) {
        ThemeController(
            colorSchemeMode = colorSchemeMode,
            keyColor = keyColor,
            colorSpec = ThemeColorSpec.Spec2025,
            paletteStyle = appearance.paletteStyle.toMiuixPaletteStyle(),
            isDark = isDark,
        )
    }
}

private fun applyPureBlackBackground(
    colors: Colors,
    appearance: AppearanceSettings,
    isDark: Boolean,
): Colors = if (
    (appearance.monetEnabled || appearance.hasCustomAccentSeed) &&
    appearance.pureBlackEnabled && isDark
) {
    colors.copy(
        background = Color.Black,
        surface = Color.Black,
    )
} else {
    colors
}

private fun AppearancePaletteStyle.toMiuixPaletteStyle(): ThemePaletteStyle = when (this) {
    AppearancePaletteStyle.TONAL_SPOT -> ThemePaletteStyle.TonalSpot
    AppearancePaletteStyle.NEUTRAL -> ThemePaletteStyle.Neutral
    AppearancePaletteStyle.VIBRANT -> ThemePaletteStyle.Vibrant
    AppearancePaletteStyle.EXPRESSIVE -> ThemePaletteStyle.Expressive
    AppearancePaletteStyle.RAINBOW -> ThemePaletteStyle.Rainbow
    AppearancePaletteStyle.FRUIT_SALAD -> ThemePaletteStyle.FruitSalad
    AppearancePaletteStyle.MONOCHROME -> ThemePaletteStyle.Monochrome
    AppearancePaletteStyle.FIDELITY -> ThemePaletteStyle.Fidelity
    AppearancePaletteStyle.CONTENT -> ThemePaletteStyle.Content
    AppearancePaletteStyle.CMF -> ThemePaletteStyle.Cmf
}

private fun AppearanceAccentColor.seedColor(): Color = when (this) {
    AppearanceAccentColor.SYSTEM, AppearanceAccentColor.BLUE -> Color(0xFF4285F4)
    AppearanceAccentColor.PURPLE -> Color(0xFF7C4DFF)
    AppearanceAccentColor.PINK -> Color(0xFFE91E63)
    AppearanceAccentColor.RED -> Color(0xFFEA4335)
    AppearanceAccentColor.ORANGE -> Color(0xFFFF5722)
    AppearanceAccentColor.YELLOW -> Color(0xFFFBBC04)
    AppearanceAccentColor.GREEN -> Color(0xFF34A853)
    AppearanceAccentColor.TEAL -> Color(0xFF00BCD4)
}
