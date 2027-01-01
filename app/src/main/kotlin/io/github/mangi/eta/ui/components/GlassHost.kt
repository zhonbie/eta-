package io.github.mangi.eta.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.app.LocalGlassBackgroundBackdrop
import io.github.mangi.eta.ui.app.LocalGlassPageBackdrop
import io.github.mangi.eta.ui.app.LocalGlassSceneBackdrop
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 玻璃宿主的统一 interface（架构深化候选6）。
 *
 * 三套 backdrop（背景专用 / 根场景 / 页面）的采样语义只在这里收敛：
 * - 卡片类前景采样 [backgroundBackdrop]（只录全屏背景，不自引用、不激活场景录制）；
 * - 弹窗/抽屉类浮层采样 [overlayBackdrop]（优先根场景，缺失时回退页面）。
 * 调用方只表达意图（[Modifier.glassCard] / [Modifier.glassOverlay]），
 * 不再各自手工拼 Local*Backdrop 的兜底顺序。
 */
@Stable
internal class GlassHost(
    val backgroundBackdrop: Backdrop?,
    val overlayBackdrop: Backdrop?,
)

@Composable
internal fun rememberGlassHost(): GlassHost {
    val background = LocalGlassBackgroundBackdrop.current
    val overlay = LocalGlassSceneBackdrop.current ?: LocalGlassPageBackdrop.current
    return remember(background, overlay) { GlassHost(background, overlay) }
}

/** 前景玻璃卡片：采样背景专用 backdrop。参数语义与 [glassSurface] 一致。 */
@Composable
internal fun Modifier.glassCard(
    cornerRadius: Dp = 24.dp,
    containerColor: Color = MiuixTheme.colorScheme.surfaceContainer,
    enabled: Boolean = LocalAppearanceSettings.current.glassUiEnabled,
    cardAlphaOverride: Float? = null,
): Modifier = glassSurface(
    enabled = enabled,
    cornerRadius = cornerRadius,
    shape = RoundedCornerShape(cornerRadius),
    containerColor = containerColor,
    backdrop = rememberGlassHost().backgroundBackdrop,
    cardAlphaOverride = cardAlphaOverride,
)

/** 浮层内玻璃容器：采样场景/页面 backdrop（浮层之下的真实画面）。 */
@Composable
internal fun Modifier.glassOverlay(
    cornerRadius: Dp = 24.dp,
    containerColor: Color = MiuixTheme.colorScheme.surfaceContainer,
    enabled: Boolean = LocalAppearanceSettings.current.glassUiEnabled,
    cardAlphaOverride: Float? = null,
): Modifier = glassSurface(
    enabled = enabled,
    cornerRadius = cornerRadius,
    shape = RoundedCornerShape(cornerRadius),
    containerColor = containerColor,
    backdrop = rememberGlassHost().overlayBackdrop,
    cardAlphaOverride = cardAlphaOverride,
)

/** 浮层组件（GlassBottomSheet/GlassDialog 等）要的 backdrop，语义同 [Modifier.glassOverlay]。 */
@Composable
internal fun glassOverlayBackdrop(): Backdrop? = rememberGlassHost().overlayBackdrop
