package io.github.mangi.eta.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R

/**
 * 首页品牌徽标：难安。
 *
 * 资源使用方形透明画布，横向徽标位于中心，启动页可完整显示；
 * 首页按横图比例中心裁切，避免徽标被压扁或拉伸。
 */
@Composable
internal fun EtaMascotLogo(
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    logoWidth: Dp? = null,
) {
    val width = logoWidth ?: if (compact) 116.dp else 156.dp
    val logoHeight = if (logoWidth != null) width * 0.39f else if (compact) 45.dp else 61.dp

    Image(
        painter = painterResource(R.drawable.nanan_logo),
        contentDescription = "难安",
        modifier = modifier.size(width = width, height = logoHeight),
        contentScale = ContentScale.Crop,
    )
}
