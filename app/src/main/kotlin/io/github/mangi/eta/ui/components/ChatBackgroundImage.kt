package io.github.mangi.eta.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CHAT_BACKGROUND_DIR = "chat_background"
private const val CHAT_BACKGROUND_FILE = "chat_background_image"

// 背景图全屏 Crop 显示，长边降采样到约 1440px 足够清晰，又避免原图常驻内存。
private const val CHAT_BACKGROUND_TARGET_LONG_EDGE_PX = 1440

private fun chatBackgroundFile(context: Context): File =
    File(File(context.filesDir, CHAT_BACKGROUND_DIR), CHAT_BACKGROUND_FILE)

/**
 * 把选中的图片复制到应用私有目录 filesDir/chat_background/，固定文件名覆盖旧图。
 * 先落临时文件并校验可解码再替换，坏图不会顶掉旧背景；成功返回绝对路径，失败返回 null。
 */
internal suspend fun importChatBackgroundImage(context: Context, uri: Uri): String? =
    withContext(Dispatchers.IO) {
        val target = chatBackgroundFile(context)
        val temp = File(target.parentFile, "$CHAT_BACKGROUND_FILE.tmp")
        val imported = runCatching {
            target.parentFile?.mkdirs()
            val input = context.contentResolver.openInputStream(uri) ?: return@runCatching false
            input.use { stream ->
                temp.outputStream().use { output -> stream.copyTo(output) }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching false
            if (temp.renameTo(target)) {
                true
            } else {
                temp.copyTo(target, overwrite = true)
                temp.delete()
                true
            }
        }.getOrDefault(false)
        if (!imported) temp.delete()
        if (imported) target.absolutePath else null
    }

/** 删除已保存的全局背景图文件；设置中的路径由调用方一并置 null。 */
internal suspend fun clearChatBackgroundImage(context: Context) {
    withContext(Dispatchers.IO) {
        runCatching { chatBackgroundFile(context).delete() }
    }
}

/**
 * 背景图只存在一张，单条目缓存即可。固定文件名覆盖旧图时路径不变，
 * 缓存键带上文件修改时间与大小，换图后重组即可命中新图。
 */
private object ChatBackgroundImageCache {
    @Volatile
    private var cachedKey: String? = null

    @Volatile
    private var cachedImage: ImageBitmap? = null

    fun peek(key: String): ImageBitmap? = if (cachedKey == key) cachedImage else null

    suspend fun load(path: String, key: String): ImageBitmap? = withContext(Dispatchers.IO) {
        peek(key)?.let { return@withContext it }
        val bitmap = decodeChatBackgroundBitmap(path) ?: return@withContext null
        bitmap.asImageBitmap().also { image ->
            cachedKey = key
            cachedImage = image
        }
    }
}

private fun decodeChatBackgroundBitmap(path: String): Bitmap? = runCatching {
    val file = File(path)
    if (!file.isFile) return@runCatching null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >=
        CHAT_BACKGROUND_TARGET_LONG_EDGE_PX
    ) {
        sample *= 2
    }
    val bitmap = BitmapFactory.decodeFile(
        path,
        BitmapFactory.Options().apply { inSampleSize = sample },
    ) ?: return@runCatching null
    applyExifOrientation(file, bitmap)
}.getOrNull()

/** 相册照片常带 EXIF 方向标记，BitmapFactory 不处理会横置显示，这里按标记摆正。 */
private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
    val orientation = runCatching {
        ExifInterface(file).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.postRotate(180f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        else -> return bitmap
    }
    val oriented = runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
    if (oriented !== bitmap) bitmap.recycle()
    return oriented
}

/**
 * 全局背景层：全屏 Crop 垫图 + 一层可调薄遮罩（默认 8%，外观设置可调）保证文字可读又不压暗背景。
 * 无图、文件不存在或解码失败时不绘制任何内容，保持原有界面。
 * 由根层 AgentAppTheme 统一铺设在所有主要页面之下，并录制为背景专用
 * backdrop 供气泡/卡片/胶囊采样做真实模糊。
 */
@Composable
internal fun ChatBackgroundLayer(
    path: String?,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    scrimAlpha: Float = 0.08f,
) {
    if (path.isNullOrBlank()) return
    // 每次重组都取文件戳：覆盖换图后路径不变，靠戳变化触发重新解码。
    val file = File(path)
    val cacheKey = "$path#${file.lastModified()}#${file.length()}"
    val image by produceState(
        initialValue = ChatBackgroundImageCache.peek(cacheKey),
        cacheKey,
    ) {
        value = ChatBackgroundImageCache.load(path, cacheKey)
    }
    val bitmap = image ?: return
    Box(modifier = modifier) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (isDark) {
                        Color.Black.copy(alpha = scrimAlpha.coerceIn(0f, 0.5f))
                    } else {
                        Color.White.copy(alpha = scrimAlpha.coerceIn(0f, 0.5f))
                    },
                ),
        )
    }
}
