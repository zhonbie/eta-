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

/** 首页品牌徽标：白泽书法（透明底白字）。 */
@Composable
internal fun EtaMascotLogo(
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    logoWidth: Dp? = null,
) {
    val width = logoWidth ?: if (compact) 88.dp else 120.dp
    Image(
        painter = painterResource(R.drawable.baize_logo),
        contentDescription = "白泽",
        modifier = modifier.size(width = width, height = width),
        contentScale = ContentScale.Crop,
    )
}
