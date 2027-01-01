package io.github.mangi.eta.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.icons.CouiIcons
import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.R
import io.github.mangi.eta.data.update.AppLatestRelease
import io.github.mangi.eta.data.update.AppUpdateChecker
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 关于白泽：顶部大卡片（白泽 + 版本）+ 版本/包名/上游/许可证列表 +
 * 检查更新 / 问题反馈 / 源代码三行真实功能。
 * 检查更新走 [AppUpdateChecker]；反馈与源代码打开白泽自己的 GitHub 仓库。
 */
@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val appVersionName = BuildConfig.VERSION_NAME
    val openUrl: (String) -> Unit = { url ->
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    var checkingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AppLatestRelease?>(null) }
    var retainedUpdate by remember { mutableStateOf<AppLatestRelease?>(null) }
    if (availableUpdate != null) retainedUpdate = availableUpdate
    val checkForUpdate: () -> Unit = {
        if (!checkingUpdate) {
            checkingUpdate = true
            coroutineScope.launch {
                val release = runCatching {
                    withContext(Dispatchers.IO) { AppUpdateChecker.fetchLatest() }
                }.getOrNull()
                checkingUpdate = false
                when {
                    release == null -> Toast.makeText(
                        context.applicationContext,
                        context.getString(R.string.ui_update_check_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                    AppUpdateChecker.isNewer(release.version, appVersionName) ->
                        availableUpdate = release
                    else -> Toast.makeText(
                        context.applicationContext,
                        context.getString(R.string.ui_update_already_latest),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    ScaffoldPage(
        title = "关于",
        onBack = onBack,
        overlay = {
            val activeUpdate = availableUpdate ?: retainedUpdate
            GlassDialog(
                show = availableUpdate != null,
                backdrop = currentGlassOverlayBackdrop(),
                title = stringResource(R.string.ui_update_available_title),
                summary = activeUpdate?.let { update ->
                    stringResource(
                        R.string.ui_update_available_message,
                        update.version,
                        appVersionName,
                    )
                },
                onDismissRequest = { availableUpdate = null },
                onDismissFinished = { if (availableUpdate == null) retainedUpdate = null },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.ui_update_go_download),
                    confirmEnabled = activeUpdate != null,
                    onCancel = { availableUpdate = null },
                    onConfirm = {
                        val target = activeUpdate
                        availableUpdate = null
                        if (target != null) openUrl(target.url)
                    },
                )
            }
        },
    ) {
        item(key = "about_hero") {
            AboutHeroCard(versionName = appVersionName)
        }
        item(key = "about_info") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    AboutInfoRow(
                        label = "版本",
                        value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    )
                    AboutDivider()
                    AboutInfoRow(label = "包名", value = context.packageName)
                    AboutDivider()
                    AboutInfoRow(
                        label = "上游项目",
                        value = "Mangi-11/Eta ↗",
                        onClick = { openUrl("https://github.com/Mangi-11/Eta") },
                    )
                    AboutDivider()
                    AboutInfoRow(label = "许可证", value = "GPL-3.0 / AGPL-3.0",
                        onClick = { openUrl("https://github.com/zhonbie/eta-/blob/fix/commander-workflow/THIRD_PARTY_NOTICES.md") })
                }
            }
        }
        item(key = "about_actions") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    AboutActionRow(
                        icon = CouiIcons.Filled.AppUpdate,
                        iconTint = Color(0xFF1DB954),
                        title = "检查更新",
                        summary = if (checkingUpdate) "正在检查…" else null,
                        enabled = !checkingUpdate,
                        onClick = checkForUpdate,
                    )
                    AboutDivider()
                    AboutActionRow(
                        icon = CouiIcons.Filled.Pen,
                        title = "问题反馈",
                        summary = null,
                        onClick = { openUrl("https://github.com/zhonbie/eta-/issues") },
                    )
                    AboutDivider()
                    AboutActionRow(
                        icon = CouiIcons.Filled.Favorite,
                        title = "源代码",
                        summary = "白泽的源代码在 GitHub 上，欢迎查看",
                        onClick = { openUrl("https://github.com/zhonbie/eta-") },
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutHeroCard(versionName: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF2563EB),
                        Color(0xFF0EA5E9),
                        Color(0xFF14B8A6),
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(900f, 600f),
                ),
            ),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            // 右侧点阵 + 右下同心圆弧，照参考卡片的装饰。
            val dotColor = Color.White.copy(alpha = 0.28f)
            val startX = size.width * 0.55f
            val stepX = size.width * 0.075f
            val stepY = size.height * 0.14f
            for (row in 0..5) {
                for (col in 0..5) {
                    drawCircle(
                        color = dotColor,
                        radius = 3.5f,
                        center = Offset(startX + col * stepX, size.height * 0.14f + row * stepY),
                    )
                }
            }
            val arcCenter = Offset(size.width * 0.98f, size.height * 1.05f)
            listOf(0.34f, 0.48f, 0.62f).forEach { fraction ->
                drawCircle(
                    color = Color.White.copy(alpha = 0.16f),
                    radius = size.width * fraction,
                    center = arcCenter,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5f),
                )
            }
        }
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "BAIZE · ANDROID AGENT",
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 13.sp,
            )
            Text(
                text = "白泽",
                color = Color.White,
                fontSize = 54.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "你的随身 AI 智能体",
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 16.sp,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "v$versionName",
                    color = Color.White,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun AboutInfoRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, fontSize = 16.sp)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = value,
            fontSize = 15.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
        )
    }
}

@Composable
private fun AboutActionRow(
    icon: ImageVector,
    title: String,
    summary: String?,
    onClick: () -> Unit,
    iconTint: Color? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            colorFilter = iconTint?.let { ColorFilter.tint(it) },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp),
        ) {
            Text(text = title, fontSize = 16.sp)
            if (summary != null) {
                Text(
                    text = summary,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                )
            }
        }
        Text(
            text = "›",
            fontSize = 22.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
        )
    }
}

@Composable
private fun AboutDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(0.5.dp)
            .background(MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.5f)),
    )
}
