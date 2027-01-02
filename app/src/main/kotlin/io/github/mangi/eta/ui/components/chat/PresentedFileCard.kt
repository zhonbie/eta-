package io.github.mangi.eta.ui.components.chat

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import io.github.mangi.eta.agent.media.PresentedFilePayload
import io.github.mangi.eta.agent.tool.chat.AgentPresentFileTools
import io.github.mangi.eta.ui.components.glassCard
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 白泽发给用户的文件卡片：预览 / 打开 / 分享 / 保存到下载。
 * 只渲染受管目录 presented_files/ 内的副本，历史载荷被篡改指向任意
 * 路径时拒绝打开（与执行端安全校验形成双侧边界）。
 */
@Composable
internal fun PresentedFileCard(
    messageId: String,
    payload: PresentedFilePayload,
    assistantOverlay: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember(payload.filePath) {
        val managedRoot = File(context.applicationContext.filesDir, AgentPresentFileTools.MANAGED_DIR)
            .canonicalFile
        val candidate = runCatching { File(payload.filePath).canonicalFile }.getOrNull()
        candidate?.takeIf {
            it.path.startsWith(managedRoot.path + File.separator) && it.isFile
        }
    }
    var expanded by rememberSaveable(messageId) { mutableStateOf(false) }
    var saving by remember(messageId) { mutableStateOf(false) }
    val previewable = file != null && payload.kind in setOf(
        PresentedFilePayload.KIND_IMAGE,
        PresentedFilePayload.KIND_HTML,
        PresentedFilePayload.KIND_TEXT,
        PresentedFilePayload.KIND_PDF,
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (assistantOverlay) 12.dp else 20.dp, vertical = 4.dp)
            .glassCard(cornerRadius = 20.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = payload.displayName.substringAfterLast('.', "FILE")
                        .uppercase().take(4).ifBlank { "FILE" },
                    style = MiuixTheme.textStyles.footnote2.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = MiuixTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(brush = workTitleGradient())) { append(payload.displayName) }
                    },
                    style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = file != null) {
                        file?.let { openPresentedFile(context, it, payload) }
                    },
                )
                Text(
                    text = if (file == null) {
                        "文件已不可用"
                    } else {
                        "${kindLabel(payload.kind)} · ${formatPresentedBytes(payload.bytes)}"
                    },
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }
        }
        if (expanded && file != null) {
            PresentedFilePreview(file = file, payload = payload)
        }
        if (file != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (previewable) {
                    FileCardAction(if (expanded) "收起" else "预览") { expanded = !expanded }
                }
                FileCardAction("打开") { openPresentedFile(context, file, payload) }
                FileCardAction("分享") { sharePresentedFile(context, file, payload) }
                FileCardAction(if (saving) "保存中…" else "保存到下载", enabled = !saving) {
                    saving = true
                    scope.launch {
                        try {
                            val ok = withContext(Dispatchers.IO) {
                                savePresentedFileToDownloads(context, file, payload)
                            }
                            Toast.makeText(
                                context,
                                if (ok) "已保存到下载" else "保存失败",
                                Toast.LENGTH_SHORT,
                            ).show()
                        } finally {
                            saving = false
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileCardAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
            color = MiuixTheme.colorScheme.primary,
        )
    }
}

private const val HTML_PREVIEW_URL = "https://file-preview.invalid/document.html"

@Composable
private fun PresentedFilePreview(file: File, payload: PresentedFilePayload) {
    when (payload.kind) {
        PresentedFilePayload.KIND_IMAGE -> {
            var bitmap by remember(file.path) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(file.path) {
                bitmap = withContext(Dispatchers.IO) { decodeSampledBitmap(file, 1024) }
            }
            bitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = payload.displayName,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp)),
                )
            } ?: PreviewPlaceholder("图片预览加载中…")
        }
        PresentedFilePayload.KIND_HTML -> {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = false
                        settings.allowContentAccess = false
                        settings.allowFileAccess = false
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                if (request.url.scheme == "data") return null
                                if (request.isForMainFrame && request.url.toString() == HTML_PREVIEW_URL) {
                                    try {
                                        return WebResourceResponse("text/html", "UTF-8", file.inputStream())
                                    } catch (_: IOException) {
                                        // The copy may have been removed since the card was created.
                                    }
                                }
                                return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(byteArrayOf()))
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ): Boolean = true
                        }
                        loadUrl(HTML_PREVIEW_URL)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .clip(RoundedCornerShape(14.dp)),
                onRelease = { it.destroy() },
            )
        }
        PresentedFilePayload.KIND_PDF -> {
            var bitmap by remember(file.path) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(file.path) {
                bitmap = withContext(Dispatchers.IO) { renderPdfFirstPage(file) }
            }
            bitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = payload.displayName,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp)),
                )
            } ?: PreviewPlaceholder("PDF 预览加载中…")
        }
        else -> {
            var text by remember(file.path) { mutableStateOf<String?>(null) }
            LaunchedEffect(file.path) {
                text = withContext(Dispatchers.IO) {
                    runCatching {
                        file.inputStream().use { input ->
                            val buffer = ByteArray(32 * 1024)
                            val read = input.read(buffer)
                            if (read <= 0) "" else String(buffer, 0, read, Charsets.UTF_8)
                        }
                    }.getOrDefault("")
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = text ?: "加载中…",
                        style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewPlaceholder(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

private fun kindLabel(kind: String): String = when (kind) {
    PresentedFilePayload.KIND_IMAGE -> "图片"
    PresentedFilePayload.KIND_HTML -> "网页"
    PresentedFilePayload.KIND_TEXT -> "文本"
    PresentedFilePayload.KIND_PDF -> "PDF"
    PresentedFilePayload.KIND_DOCUMENT -> "文档"
    PresentedFilePayload.KIND_ARCHIVE -> "压缩包"
    PresentedFilePayload.KIND_AUDIO -> "音频"
    PresentedFilePayload.KIND_VIDEO -> "视频"
    else -> "文件"
}

internal fun formatPresentedBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format("%.1f KiB", bytes / 1024.0)
    else -> String.format("%.1f MiB", bytes / (1024.0 * 1024))
}

private fun presentedFileUri(context: Context, file: File) =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

private fun openPresentedFile(context: Context, file: File, payload: PresentedFilePayload) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(presentedFileUri(context, file), payload.mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "没有能打开此文件的应用", Toast.LENGTH_SHORT).show()
    }
}

private fun sharePresentedFile(context: Context, file: File, payload: PresentedFilePayload) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = payload.mimeType
        putExtra(Intent.EXTRA_STREAM, presentedFileUri(context, file))
        putExtra(Intent.EXTRA_TITLE, payload.displayName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(
            Intent.createChooser(intent, payload.displayName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "没有可分享的应用", Toast.LENGTH_SHORT).show()
    }
}

private fun savePresentedFileToDownloads(
    context: Context,
    file: File,
    payload: PresentedFilePayload,
): Boolean {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, payload.displayName)
        put(MediaStore.Downloads.MIME_TYPE, payload.mimeType)
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    var pendingUri: android.net.Uri? = null
    return try {
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        pendingUri = uri
        val copied = resolver.openOutputStream(uri)?.use { output ->
            file.inputStream().use { input -> input.copyTo(output) }
        } ?: return false
        if (copied != payload.bytes) return false
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        if (resolver.update(uri, values, null, null) != 1) return false
        pendingUri = null
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    } finally {
        pendingUri?.let { runCatching { resolver.delete(it, null, null) } }
    }
}

private fun decodeSampledBitmap(file: File, maxEdge: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxEdge || bounds.outHeight / (sample * 2) >= maxEdge) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(
        file.path,
        BitmapFactory.Options().apply { inSampleSize = sample },
    )
}

private fun renderPdfFirstPage(file: File): Bitmap? = runCatching {
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            if (renderer.pageCount == 0) return@use null
            renderer.openPage(0).use { page ->
                val width = 900
                val height = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    }
}.getOrNull()
