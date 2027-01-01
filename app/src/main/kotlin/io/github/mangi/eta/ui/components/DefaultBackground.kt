package io.github.mangi.eta.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * 无背景图时的默认全局背景：浅蓝紫渐变（浅蓝 → 浅紫 → 近白蓝紫，带两团柔光），
 * 让玻璃卡片的模糊采样有内容可采、轮廓看得见，不再是纯色底上糊一层。
 * 浅色模式用浅蓝紫原色（深色文字可读）；深色模式用同色系中蓝紫一档，
 * 不再是深紫蓝，保证浅色文字与玻璃卡片在底色上仍可读。
 * 用户设了背景图时根层只铺背景图，本层不绘制、不覆盖。
 */
@Composable
internal fun DefaultGradientBackground(
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = if (isDark) {
        listOf(
            Color(0xFF7E8FD0),
            Color(0xFF6B7AC4),
            Color(0xFF5768B4),
            Color(0xFF46569E),
        )
    } else {
        listOf(
            Color(0xFFDCE7FB),
            Color(0xFFE3E4F8),
            Color(0xFFEAE6F7),
            Color(0xFFF1EFF9),
        )
    }
    val glowTop = if (isDark) Color(0xFFA9B8EC) else Color(0xFFF0E4FA)
    val glowBottom = if (isDark) Color(0xFF8FA8E4) else Color(0xFFCFE0F8)
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(colors = colors),
        ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // 右上紫色柔光、左下蓝色柔光，模拟参考图的波浪光感；
            // 用径向渐变 alpha 衰减，不依赖模糊滤镜。
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glowTop.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * 0.08f),
                    radius = size.width * 0.85f,
                ),
                radius = size.width * 0.85f,
                center = Offset(size.width * 0.85f, size.height * 0.08f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glowBottom.copy(alpha = 0.50f), Color.Transparent),
                    center = Offset(size.width * 0.10f, size.height * 0.92f),
                    radius = size.width * 0.95f,
                ),
                radius = size.width * 0.95f,
                center = Offset(size.width * 0.10f, size.height * 0.92f),
            )
        }
    }
}

/** 默认渐变的代表色：玻璃 backdrop 未挂载采样时的 fallback，避免闪回主题实色。 */
internal fun defaultBackgroundFallbackColor(isDark: Boolean): Color =
    if (isDark) Color(0xFF5768B4) else Color(0xFFE3E4F8)
