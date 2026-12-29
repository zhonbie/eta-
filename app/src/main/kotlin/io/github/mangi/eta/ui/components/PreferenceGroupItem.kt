package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 长列表保持逐项组合，仅对分组首尾绘制分组卡片标准圆角，避免将大量动态行塞入单个容器。 */
@Composable
internal fun PreferenceGroupItem(
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val radius = CardDefaults.CornerRadius
    val glassEnabled = LocalAppearanceSettings.current.glassUiEnabled
    val isDark = colors.background.luminance() < 0.5f
    val surface = if (isFirst || isLast) {
        Modifier.glassSurface(
            enabled = glassEnabled,
            shape = RoundedCornerShape(
                topStart = if (isFirst) radius else 0.dp,
                topEnd = if (isFirst) radius else 0.dp,
                bottomStart = if (isLast) radius else 0.dp,
                bottomEnd = if (isLast) radius else 0.dp,
            ),
            containerColor = colors.surfaceContainer,
            // 首尾项是非对称圆角，glassPanel 只支持统一圆角，走轻量档。
            backdrop = null,
        )
    } else if (glassEnabled) {
        // 中间项与首尾玻璃渐变中段同色半透明，避免描边接缝。
        Modifier.background(
            colors.surfaceContainer.copy(
                alpha = (if (isDark) 0.67f else 0.64f) *
                    LocalAppearanceSettings.current.cardAlpha,
            ),
        )
    } else {
        Modifier.background(colors.surfaceContainer)
    }
    CompositionLocalProvider(LocalContentColor provides colors.onSurfaceContainer) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = if (isLast) 12.dp else 0.dp)
                .then(surface),
        ) {
            content()
        }
    }
}
