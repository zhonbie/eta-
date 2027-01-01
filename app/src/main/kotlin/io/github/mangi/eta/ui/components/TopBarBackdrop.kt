package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.layout.BottomBarBackdropLayout
import io.github.mangi.eta.ui.layout.TopBarBackdropLayout
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported

@Composable
internal fun progressiveTopBarBackdrop(backdrop: Backdrop?): Backdrop? =
    backdrop.takeIf { LocalAppearanceSettings.current.progressiveBlurEnabled && isRuntimeShaderSupported() }

@Composable
internal fun TopBarBackdrop(
    progressiveBackdrop: Backdrop?,
    backgroundColor: Color,
    fallbackBrush: Brush,
    modifier: Modifier = Modifier,
    captureModifier: Modifier = Modifier,
    backdropAlpha: (() -> Float)? = null,
    content: @Composable () -> Unit,
) {
    val alphaModifier = if (backdropAlpha != null) {
        Modifier.graphicsLayer { alpha = backdropAlpha().coerceIn(0f, 1f) }
    } else {
        Modifier
    }
    val background = if (progressiveBackdrop != null) {
        // 遮罩在栏边必须接近不透明，且不乘调用方 alpha：被采样的内容录制层
        // 起点在顶栏下方，模糊带伸到录制层上方时只能钳位拉伸边缘像素，
        // 旧遮罩最厚处也只有 surface 0.35 × 0.56 ≈ 20%，滚动到顶栏下的
        // 黑字/红字就以像素化黑红糊块透出来。归一化 alpha 后顶边约 88%
        // 遮盖、向下渐隐，糊块被压住，背景图/渐变仍在下缘透出。
        val scrimBrush = remember(backgroundColor) {
            val base = backgroundColor.copy(alpha = 1f)
            Brush.verticalGradient(
                0f to base.copy(alpha = 0.88f),
                0.25f to base.copy(alpha = 0.80f),
                0.5f to base.copy(alpha = 0.58f),
                0.75f to base.copy(alpha = 0.30f),
                0.9f to base.copy(alpha = 0.12f),
                1f to Color.Transparent,
            )
        }
        captureModifier
            .then(alphaModifier)
            .progressiveTextureBlur(
                backdrop = progressiveBackdrop,
                shape = RectangleShape,
                gradient = ProgressiveBlur.Top,
                blurRadius = GlassTopAppBarDefaults.ProgressiveBlurRadius.value,
            )
            .drawWithContent {
                drawContent()
                drawRect(brush = scrimBrush)
            }
    } else {
        alphaModifier.background(fallbackBrush)
    }
    TopBarBackdropLayout(
        modifier = modifier,
        backgroundHeight = { height ->
            if (progressiveBackdrop != null) height + GlassTopAppBarDefaults.ProgressiveBlurOverhang.roundToPx()
            else height + GlassTopAppBarDefaults.BandOverhang.roundToPx()
        },
        backgroundModifier = background,
        content = content,
    )
}

@Composable
internal fun BottomBarBackdrop(
    progressiveBackdrop: Backdrop?,
    backgroundColor: Color,
    fallbackBrush: Brush,
    modifier: Modifier = Modifier,
    captureModifier: Modifier = Modifier,
    backdropAlpha: (() -> Float)? = null,
    content: @Composable () -> Unit,
) {
    val alphaModifier = if (backdropAlpha != null) {
        Modifier.graphicsLayer { alpha = backdropAlpha().coerceIn(0f, 1f) }
    } else {
        Modifier
    }
    val background = if (progressiveBackdrop != null) {
        // 同顶栏：底边遮罩归一化到接近不透明，避免录制层边缘像素被拉伸成糊块透出。
        val scrimBrush = remember(backgroundColor) {
            val base = backgroundColor.copy(alpha = 1f)
            Brush.verticalGradient(
                0f to Color.Transparent,
                0.1f to base.copy(alpha = 0.12f),
                0.25f to base.copy(alpha = 0.30f),
                0.5f to base.copy(alpha = 0.58f),
                0.75f to base.copy(alpha = 0.80f),
                1f to base.copy(alpha = 0.88f),
            )
        }
        captureModifier
            .then(alphaModifier)
            .progressiveTextureBlur(
                backdrop = progressiveBackdrop,
                shape = RectangleShape,
                gradient = ProgressiveBlur.Bottom,
                blurRadius = GlassTopAppBarDefaults.ProgressiveBlurRadius.value,
            )
            .drawWithContent {
                drawContent()
                drawRect(brush = scrimBrush)
            }
    } else {
        alphaModifier.background(fallbackBrush)
    }
    BottomBarBackdropLayout(
        modifier = modifier,
        backgroundHeight = { height ->
            if (progressiveBackdrop != null) height + GlassTopAppBarDefaults.ProgressiveBlurOverhang.roundToPx()
            else height + GlassTopAppBarDefaults.BandOverhang.roundToPx()
        },
        backgroundModifier = background,
        content = content,
    )
}
