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
 * 无背景图时的默认全局背景：深紫蓝渐变（紫 → 靛 → 深蓝，带两团柔光），
 * 让玻璃卡片的模糊采样有内容可采、轮廓看得见，不再是纯色底上糊一层。
 * 深色模式用深紫蓝原色；浅色模式用同色系浅一档，保证深色文字可读。
 * 用户设了背景图时根层只铺背景图，本层不绘制、不覆盖。
 */
@Composable
internal fun DefaultGradientBackground(
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = if (isDark) {
        listOf(
            Color(0xFF6D4A9E),
            Color(0xFF4A3578),
            Color(0xFF2A2A63),
            Color(0xFF16265C),
        )
    } else {
        listOf(
            Color(0xFFC9B8EC),
            Color(0xFFA9B4EA),
            Color(0xFF8FA3E4),
            Color(0xFF7E93DC),
        )
    }
    val glowTop = if (isDark) Color(0xFFB07CC6) else Color(0xFFE3CFF5)
    val glowBottom = if (isDark) Color(0xFF2E5AAC) else Color(0xFFBFD4F2)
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
    if (isDark) Color(0xFF2A2A63) else Color(0xFFA9B4EA)
