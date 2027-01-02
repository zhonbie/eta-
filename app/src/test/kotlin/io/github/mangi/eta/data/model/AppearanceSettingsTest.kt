package io.github.mangi.eta.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceSettingsTest {
    @Test
    fun defaultsPreserveExistingAppearanceBehavior() {
        val settings = AppearanceSettings()

        assertEquals(AppearanceThemeMode.SYSTEM, settings.themeMode)
        assertFalse(settings.monetEnabled)
        assertTrue(settings.progressiveBlurEnabled)
        assertTrue(settings.swipeDismissEnabled)
        assertTrue(settings.predictiveBackEnabled)
    }

    @Test
    fun newAppearanceFieldsDefaultToLegacyBehavior() {
        // 旧外观数据没有这些字段时，默认值必须保持原有行为：
        // 简洁模式关、壁纸取色关、桌面图标人物图。
        val settings = AppearanceSettings()

        assertFalse(settings.simpleModeEnabled)
        assertEquals(DEFAULT_SIMPLE_MODE_HIDDEN_MODULES, settings.simpleModeHiddenModules)
        assertFalse(settings.wallpaperAccentEnabled)
        assertFalse(settings.compactHistoryEnabled)
        assertEquals(null, settings.wallpaperAccentSeedArgb)
        assertEquals(AppearanceLauncherIconStyle.CHARACTER, settings.launcherIconStyle)
        assertFalse(settings.hasCustomAccentSeed)
        assertFalse(settings.isSimpleModeModuleHidden(SimpleModeModule.CONNECTORS))
    }

    @Test
    fun backgroundModeDefaultsToDefaultImageAndStartupAnimationOn() {
        val settings = AppearanceSettings()
        assertEquals(null, settings.backgroundMode)
        assertEquals(AppearanceBackgroundMode.DEFAULT_IMAGE, settings.effectiveBackgroundMode)
        assertTrue(settings.startupAnimationEnabled)
        assertEquals(null, settings.startupAnimationCustomPath)
        // 旧数据有自定义图时保持自定义，不被新默认图覆盖。
        assertEquals(
            AppearanceBackgroundMode.CUSTOM,
            AppearanceSettings(chatBackgroundImagePath = "/tmp/bg.jpg").effectiveBackgroundMode,
        )
        assertEquals(
            AppearanceBackgroundMode.GRADIENT,
            AppearanceSettings(backgroundMode = AppearanceBackgroundMode.GRADIENT)
                .effectiveBackgroundMode,
        )
        assertEquals(
            AppearanceBackgroundMode.DEFAULT_IMAGE,
            AppearanceBackgroundMode.fromPersistedValue("default_image"),
        )
        assertEquals(null, AppearanceBackgroundMode.fromPersistedValue("unknown"))
    }

    @Test
    fun simpleModeHidesOnlyCheckedModules() {
        val settings = AppearanceSettings(
            simpleModeEnabled = true,
            simpleModeHiddenModules = setOf(SimpleModeModule.SPACES, SimpleModeModule.COMFYUI),
        )

        assertTrue(settings.isSimpleModeModuleHidden(SimpleModeModule.SPACES))
        assertTrue(settings.isSimpleModeModuleHidden(SimpleModeModule.COMFYUI))
        assertFalse(settings.isSimpleModeModuleHidden(SimpleModeModule.CONNECTORS))
        assertFalse(
            settings.copy(simpleModeEnabled = false)
                .isSimpleModeModuleHidden(SimpleModeModule.SPACES),
        )
    }

    @Test
    fun customAccentSeedDetectionCoversAccentAndWallpaper() {
        assertTrue(
            AppearanceSettings(accentColor = AppearanceAccentColor.PURPLE).hasCustomAccentSeed,
        )
        assertTrue(
            AppearanceSettings(
                wallpaperAccentEnabled = true,
                wallpaperAccentSeedArgb = 0xFF336699.toInt(),
            ).hasCustomAccentSeed,
        )
        // 壁纸取色开了但还没提取到种子时不算自选种子，保持经典/系统配色。
        assertFalse(AppearanceSettings(wallpaperAccentEnabled = true).hasCustomAccentSeed)
    }

    @Test
    fun invalidPersistedEnumsFallBackToStableDefaults() {
        assertEquals(AppearanceThemeMode.SYSTEM, AppearanceThemeMode.fromPersistedValue("unknown"))
        assertEquals(AppearancePaletteStyle.TONAL_SPOT, AppearancePaletteStyle.fromPersistedValue(null))
        assertEquals(AppearancePaletteStyle.CMF, AppearancePaletteStyle.fromPersistedValue("cmf"))
        assertEquals(AppearanceAccentColor.SYSTEM, AppearanceAccentColor.fromPersistedValue(""))
        assertEquals(
            AppearanceLauncherIconStyle.CHARACTER,
            AppearanceLauncherIconStyle.fromPersistedValue("unknown"),
        )
        assertEquals(
            AppearanceLauncherIconStyle.NANAN_DARK,
            AppearanceLauncherIconStyle.fromPersistedValue("nanan_dark"),
        )
        assertEquals(SimpleModeModule.COMFYUI, SimpleModeModule.fromPersistedValue("comfyui"))
        assertEquals(null, SimpleModeModule.fromPersistedValue("unknown"))
    }
}
