package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 可复用的玻璃卡片背景：半透明底色 + 边缘高光描边（上亮下暗的渐变 border）+ 大圆角，
 * [enabled] 关闭时退化为普通实色卡片（实色底 + 细描边），与原有卡片观感一致。
 *
 * 背景模糊分两档，按调用位置选：
 * - 实时模糊档：仅当调用方显式传入 [backdrop] 且设备支持 RuntimeShader 时，走 miuix-glass 的
 *   `glassPanel`（与 ComposerPopupOverlay / ConversationPaneChrome 相同的 material/stroke/style
 *   模式），对 backdrop 做真实采样模糊。**调用方必须保证本组件不在该 backdrop 的录制层之内**
 *   （例如浮在被录制列表之上的静态卡片）；若卡片本身就在被 `layerBackdrop` 录制的内容里
 *   （如聊天 LazyColumn 内的消息卡片、根场景内容里的普通卡片），采样会自引用并让
 *   DemandSceneBackdrop 常态激活、整屏每帧离屏重绘，禁止这样传。
 * - 轻量档（[backdrop] 为 null，默认）：半透明渐变底色 + 顶部内高光 + 渐变描边，不做实时模糊。
 *   长列表里的每条消息都用这一档，避免逐条采样模糊的性能开销；视觉上仍是玻璃质感。
 *
 * 底色 alpha 刻意保持较高（深色约 0.82→0.68、浅色约 0.80→0.64），保证深色模式下
 * 卡片内文字在任意壁纸/背景之上都可读。
 *
 * [enabled] 默认取外观设置里的「玻璃化界面」开关（LocalAppearanceSettings.glassUiEnabled），
 * 调用方一般无需传参；需要局部强制开/关时再显式传入。
 */
@Composable
internal fun Modifier.glassSurface(
    enabled: Boolean = LocalAppearanceSettings.current.glassUiEnabled,
    cornerRadius: Dp = 24.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    containerColor: Color = MiuixTheme.colorScheme.surfaceContainer,
    backdrop: Backdrop? = null,
): Modifier {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f

    if (!enabled) {
        return this
            .clip(shape)
            .background(containerColor, shape)
            .border(
                width = 0.5.dp,
                color = colors.outline.copy(alpha = if (isDark) 0.35f else 0.28f),
                shape = shape,
            )
    }

    // 边缘高光：顶部亮边 → 中部弱描边 → 底部暗边，模拟液态玻璃的折射收边。
    val highlightBrush = Brush.verticalGradient(
        colors = listOf(
            if (isDark) Color.White.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.85f),
            colors.outline.copy(alpha = if (isDark) 0.18f else 0.22f),
            if (isDark) Color.Black.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.10f),
        ),
    )

    // 轻量档 / 无 Shader 时的降级背景：半透明渐变 + 顶部内高光 + 渐变描边。
    // 底色 alpha 再乘外观设置的卡片不透明度（cardAlpha，默认 1），供用户调玻璃通透程度。
    val cardAlpha = LocalAppearanceSettings.current.cardAlpha.coerceIn(0f, 1f)
    val topAlpha = (if (isDark) 0.82f else 0.80f) * cardAlpha
    val bottomAlpha = (if (isDark) 0.68f else 0.64f) * cardAlpha
    val sheenAlpha = if (isDark) 0.10f else 0.28f
    val lightweight = Modifier
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    containerColor.copy(alpha = containerColor.alpha * topAlpha),
                    containerColor.copy(alpha = containerColor.alpha * bottomAlpha),
                ),
            ),
            shape = shape,
        )
        .drawBehind {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = sheenAlpha),
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = size.height * 0.45f,
                ),
                topLeft = Offset.Zero,
                size = size,
            )
        }
        .border(width = 1.dp, brush = highlightBrush, shape = shape)

    if (backdrop == null || !isRuntimeShaderSupported()) {
        return this.then(lightweight)
    }

    // 实时模糊档：照上游 glassPanel 模式（ComposerPopupOverlay），fallback 回轻量档。
    // 注意 glassPanel 的 GlassShape 只支持统一圆角，非对称 shape（如气泡收角）请勿传 backdrop。
    return this
        .glassPanel(
            backdrop = backdrop,
            shape = GlassShape(cornerRadius),
            style = GlassDefaults.style(isDark),
            material = GlassPopupDefaults.material(),
            stroke = GlassPopupDefaults.stroke(),
            shadow = GlassShadows.Regular,
            shading = false,
            fallback = lightweight,
        )
        .border(width = 1.dp, brush = highlightBrush, shape = shape)
}

/**
 * 玻璃卡片容器：[glassSurface] 背景 + 内边距的 Box 封装，供静态卡片直接包裹内容。
 * 参数语义与 [glassSurface] 一致；长列表条目请改用 Modifier 版轻量档，不要传 [backdrop]。
 */
@Composable
internal fun GlassSurface(
    modifier: Modifier = Modifier,
    enabled: Boolean = LocalAppearanceSettings.current.glassUiEnabled,
    cornerRadius: Dp = 24.dp,
    containerColor: Color = MiuixTheme.colorScheme.surfaceContainer,
    backdrop: Backdrop? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .glassSurface(
                enabled = enabled,
                cornerRadius = cornerRadius,
                containerColor = containerColor,
                backdrop = backdrop,
            )
            .padding(contentPadding),
        content = content,
    )
}
