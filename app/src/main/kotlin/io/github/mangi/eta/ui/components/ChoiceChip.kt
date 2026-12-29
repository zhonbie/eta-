package io.github.mangi.eta.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 可选中的胶囊标签：用于筛选与少量互斥/多选项。
 * 对齐 Miuix `GlassTabRowDefaults.primaryColors()` 的视觉语义：
 * 未选中为玻璃胶囊（[glassSurface] 轻量档：半透明底 + 高光描边，列表/页面内
 * 不传 backdrop 做实时模糊；玻璃开关关闭时自动回退实色），
 * 选中为实心 `primary` 胶囊 + `onPrimary` 文字，
 * 在页面底、卡片与玻璃弹层上都能清晰辨识选中态并自动跟随 Monet 强调色。
 */
@Composable
internal fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    val selectedContainer by animateColorAsState(
        targetValue = if (enabled) colors.primary else colors.disabledPrimary,
        animationSpec = tween(durationMillis = 160),
        label = "choice_chip_container",
    )
    val content by animateColorAsState(
        targetValue = when {
            !enabled && selected -> colors.disabledOnPrimary
            !enabled -> colors.disabledOnSecondaryVariant
            selected -> colors.onPrimary
            else -> colors.onSurfaceSecondary
        },
        animationSpec = tween(durationMillis = 160),
        label = "choice_chip_content",
    )
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote1,
        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        color = content,
        maxLines = 1,
        modifier = modifier
            .semantics { this.selected = selected }
            .then(
                if (selected) {
                    Modifier.squircleSurface(color = selectedContainer, cornerRadius = 16.dp)
                } else {
                    // 未选中：玻璃胶囊。底色带 alpha，glassSurface 再乘其渐变 alpha，
                    // 保持轻透；深色模式下 surfaceContainer 本身偏亮，文字仍可读。
                    Modifier.glassSurface(
                        cornerRadius = 16.dp,
                        shape = RoundedCornerShape(16.dp),
                        containerColor = colors.surfaceContainer.copy(alpha = 0.55f),
                    )
                },
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}
