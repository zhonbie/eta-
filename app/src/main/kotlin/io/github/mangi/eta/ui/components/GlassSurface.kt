package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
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
import io.github.mangi.eta.ui.app.LocalGlassBackgroundBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 可复用的液态玻璃背景：真实背景模糊采样 + 半透明色调 + 明显高光描边 + 大圆角，
 * [enabled] 关闭时退化为普通实色卡片（实色底 + 细描边），与原有卡片观感一致。
 *
 * 背景模糊分两档：
 * - 实时模糊档（默认）：[backdrop] 默认取根层提供的背景专用 backdrop
 *   （LocalGlassBackgroundBackdrop，只录制全屏背景层：主题底色 + 用户背景图）。
 *   它不包含任何前景内容，因此气泡、卡片、胶囊即使位于页面/场景录制层之内，
 *   采样它也不会自引用，更不会让 DemandSceneBackdrop 常态激活整屏离屏重绘；
 *   背景层是静态图，录制成本与滚动无关，每帧只有可见玻璃件的采样着色。
 *   设备支持 RuntimeShader 时走 miuix-glass 的 `glassPanel`（与上游
 *   ComposerPopupOverlay / ConversationPaneChrome 相同的 material/stroke/style
 *   模式）做真实采样模糊，再叠一层乘了卡片不透明度的半透明色调，
 *   保证深色模式下文字在任意壁纸之上可读、且透明度滑杆真实生效。
 * - 轻量档（[backdrop] 显式传 null，或无 Shader / 无背景宿主时降级）：
 *   半透明渐变底色 + 顶部内高光 + 渐变描边，不做实时模糊。非对称圆角
 *   （用户气泡收角、分组卡首尾项）必须走这一档，因为 glassPanel 的
 *   GlassShape 只支持统一圆角。
 *
 * 底色 alpha 刻意明显低于实色（轻量档渐变均值深色约 0.56、浅色约 0.54，
 * 再乘卡片不透明度），背景图能透出来、玻璃感肉眼可见；同时保留足够色调
 * 保证文字对比度。卡片不透明度（cardAlpha，0.2~1，默认 0.65）同时作用于
 * 两档：实时档乘在色调层上，轻量档乘在渐变底色与 sheen 上；玻璃关时
 * 底色 alpha 取 cardAlpha 钳到 0.75~1，背景仍能微微透出又不至于看不清字。
 *
 * [enabled] 默认取外观设置里的「玻璃化界面」开关（LocalAppearanceSettings.glassUiEnabled），
 * 调用方一般无需传参；需要局部强制开/关时再显式传入。
 * [cardAlphaOverride] 供外观设置页拖动滑杆时实时预览本卡透明度，平时传 null。
 */
@Composable
internal fun Modifier.glassSurface(
    enabled: Boolean = LocalAppearanceSettings.current.glassUiEnabled,
    cornerRadius: Dp = 24.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    containerColor: Color = MiuixTheme.colorScheme.surfaceContainer,
    backdrop: Backdrop? = LocalGlassBackgroundBackdrop.current,
    cardAlphaOverride: Float? = null,
): Modifier {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val cardAlpha = (cardAlphaOverride ?: LocalAppearanceSettings.current.cardAlpha)
        .coerceIn(0f, 1f)

    if (!enabled) {
        // 玻璃关时也不是全实色：底色 alpha 按卡片不透明度钳到 0.75~1，
        // 全局背景能透一点出来，滑杆在关玻璃时同样有反馈。
        return this
            .clip(shape)
            .background(
                containerColor.copy(
                    alpha = containerColor.alpha * cardAlpha.coerceIn(0.75f, 1f),
                ),
                shape,
            )
            .border(
                width = 0.5.dp,
                color = colors.outline.copy(alpha = if (isDark) 0.35f else 0.28f),
                shape = shape,
            )
    }

    // 边缘高光：顶部亮边 → 中部弱描边 → 底部暗边，模拟液态玻璃的折射收边。
    // 描边加宽到 1.25dp 并提高亮边 alpha，让玻璃轮廓在纯色底上也一眼可见。
    val highlightBrush = Brush.verticalGradient(
        colors = listOf(
            if (isDark) Color.White.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.95f),
            colors.outline.copy(alpha = if (isDark) 0.25f else 0.30f),
            if (isDark) Color.Black.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.14f),
        ),
    )

    // 轻量档 / 无 Shader 时的降级背景：半透明渐变 + 顶部内高光 + 渐变描边。
    // 渐变均值深色约 0.56、浅色约 0.54，再乘外观设置的卡片不透明度
    // （cardAlpha，默认 0.65），供用户调玻璃通透程度；sheen 同样乘
    // cardAlpha 并封顶，避免低不透明度时顶部白雾反而把背景盖实。
    val topAlpha = (if (isDark) 0.64f else 0.62f) * cardAlpha
    val bottomAlpha = (if (isDark) 0.48f else 0.46f) * cardAlpha
    val sheenAlpha = (if (isDark) 0.10f else 0.20f) * cardAlpha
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
        .border(width = 1.25.dp, brush = highlightBrush, shape = shape)

    if (backdrop == null || !isRuntimeShaderSupported()) {
        return this.then(lightweight)
    }

    // 实时模糊档：照上游 glassPanel 模式（ComposerPopupOverlay），fallback 回轻量档。
    // glassPanel 的材质本身不带调用方底色，故在其上叠半透明色调层：
    // 不透明底色（气泡/卡片）取约 1/3 色调保可读，本身带 alpha 的底色
    // （权限/思考胶囊的状态色）按其 alpha 叠加保状态可辨；两者都乘 cardAlpha，
    // 透明度滑杆在实时档同样肉眼可见。
    val tintAlpha = if (containerColor.alpha >= 0.99f) {
        (if (isDark) 0.30f else 0.28f) * cardAlpha
    } else {
        containerColor.alpha * 0.85f * cardAlpha
    }
    return this
        .glassPanel(
            backdrop = backdrop,
            shape = GlassShape(cornerRadius),
            style = GlassDefaults.style(isDark),
            // 用输入栏同款 puredThinGlass 薄材质，比弹窗材质更透，背景图透得出来。
            material = GlassMaterials.puredThinGlass(isDark),
            stroke = GlassPopupDefaults.stroke(),
            shadow = GlassShadows.Regular,
            shading = false,
            fallback = lightweight,
        )
        .background(containerColor.copy(alpha = tintAlpha), shape)
        .border(width = 1.25.dp, brush = highlightBrush, shape = shape)
}

/**
 * 玻璃卡片容器：[glassSurface] 背景 + 内边距的 Box 封装，供静态卡片直接包裹内容。
 * 参数语义与 [glassSurface] 一致；非对称圆角请传 backdrop = null 走轻量档。
 */
@Composable
internal fun GlassSurface(
    modifier: Modifier = Modifier,
    enabled: Boolean = LocalAppearanceSettings.current.glassUiEnabled,
    cornerRadius: Dp = 24.dp,
    containerColor: Color = MiuixTheme.colorScheme.surfaceContainer,
    backdrop: Backdrop? = LocalGlassBackgroundBackdrop.current,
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

/**
 * 玻璃分组卡：Miuix [Card] 的玻璃版替代，参数与 Card 的常用子集对齐
 * （modifier / insideMargin / onClick），底色改为 [glassSurface]，
 * 因此各页面卡片统一获得背景模糊、半透明与卡片不透明度滑杆效果；
 * 玻璃开关关闭时 [glassSurface] 自动回退实色，与原 Card 一致。
 */
@Composable
internal fun GlassCard(
    modifier: Modifier = Modifier,
    insideMargin: PaddingValues? = null,
    onClick: (() -> Unit)? = null,
    cardAlphaOverride: Float? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glassModifier = modifier.glassSurface(
        cornerRadius = CardDefaults.CornerRadius,
        cardAlphaOverride = cardAlphaOverride,
    )
    val transparentColors = CardDefaults.defaultColors(color = Color.Transparent)
    when {
        insideMargin != null && onClick != null -> Card(
            modifier = glassModifier,
            cornerRadius = CardDefaults.CornerRadius,
            insideMargin = insideMargin,
            colors = transparentColors,
            onClick = onClick,
            content = content,
        )
        insideMargin != null -> Card(
            modifier = glassModifier,
            cornerRadius = CardDefaults.CornerRadius,
            insideMargin = insideMargin,
            colors = transparentColors,
            content = content,
        )
        onClick != null -> Card(
            modifier = glassModifier,
            cornerRadius = CardDefaults.CornerRadius,
            colors = transparentColors,
            onClick = onClick,
            content = content,
        )
        else -> Card(
            modifier = glassModifier,
            cornerRadius = CardDefaults.CornerRadius,
            colors = transparentColors,
            content = content,
        )
    }
}
