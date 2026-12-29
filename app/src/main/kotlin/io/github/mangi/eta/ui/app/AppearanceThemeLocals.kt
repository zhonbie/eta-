package io.github.mangi.eta.ui.app

import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Density
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.ui.components.TopLayerState
import top.yukonga.miuix.kmp.blur.Backdrop

internal val LocalAppearanceSettings = compositionLocalOf { AppearanceSettings() }
internal val LocalResolvedDarkMode = compositionLocalOf { false }
internal val LocalPlatformDensity = compositionLocalOf<Density?> { null }
internal val LocalHorizontalCutoutSides = compositionLocalOf { WindowInsetsSides.Horizontal }
internal val LocalShowTopBarBackButton = compositionLocalOf { true }
internal val LocalGlassSceneBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * 背景专用 backdrop：只录制根层全屏背景（主题底色 + 用户背景图），不含任何前景。
 * 气泡/卡片/胶囊采样它做真实背景模糊，不会自引用、也不会激活场景录制。
 */
internal val LocalGlassBackgroundBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalGlassPageBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalTopLayer = staticCompositionLocalOf<TopLayerState?> { null }
