package io.github.mangi.eta.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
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
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "ChatBackgroundImage"
private const val CHAT_BACKGROUND_DIR = "chat_background"
private const val CHAT_BACKGROUND_FILE = "chat_background_image"

// 背景图全屏 Crop 显示，长边降采样到约 1440px 足够清晰，又避免原图常驻内存。
private const val CHAT_BACKGROUND_TARGET_LONG_EDGE_PX = 1440
// 导入校验阶段只需小尺寸解码确认可读，避免大图一次性占满内存。
private const val VALIDATION_LONG_EDGE_PX = 256

private fun chatBackgroundFile(context: Context): File =
    File(File(context.filesDir, CHAT_BACKGROUND_DIR), CHAT_BACKGROUND_FILE)

private fun terminalBackgroundFile(context: Context): File =
    File(File(context.filesDir, CHAT_BACKGROUND_DIR), "terminal_background_image")

internal suspend fun importTerminalBackgroundImage(context: Context, uri: Uri): String? {
    val target = terminalBackgroundFile(context)
    val temp = File(target.parentFile, "terminal_background_image.tmp")
    val ok = withContext(Dispatchers.IO) {
        runCatching {
            target.parentFile?.mkdirs()
            val input = context.contentResolver.openInputStream(uri) ?: return@runCatching false
            input.use { stream -> temp.outputStream().use { stream.copyTo(it) } }
            if (temp.length() <= 0L || !isDecodableImageFile(temp)) return@runCatching false
            if (!temp.renameTo(target)) { temp.copyTo(target, overwrite = true); temp.delete() }
            true
        }.getOrDefault(false)
    }
    if (!ok) temp.delete()
    return if (ok) target.absolutePath else null
}

internal suspend fun clearTerminalBackgroundImage(context: Context) {
    withContext(Dispatchers.IO) { runCatching { terminalBackgroundFile(context).delete() } }
}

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
            if (temp.length() <= 0L) return@runCatching false
            if (!isDecodableImageFile(temp)) return@runCatching false
            if (temp.renameTo(target)) {
                true
            } else {
                temp.copyTo(target, overwrite = true)
                temp.delete()
                true
            }
        }.getOrElse { error ->
            Log.w(TAG, "importChatBackgroundImage failed for $uri", error)
            false
        }
        if (!imported) temp.delete()
        if (imported) target.absolutePath else null
    }

/**
 * 校验文件是否为可解码图片：先走 BitmapFactory 只读 bounds，失败再用 ImageDecoder
 * 以小尺寸软件解码兜底（minSdk 34，API 28+ 可用）。任何异常都记日志并视为失败。
 */
private fun isDecodableImageFile(file: File): Boolean {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }
        .onFailure { Log.w(TAG, "BitmapFactory bounds failed: ${file.absolutePath}", it) }
    if (bounds.outWidth > 0 && bounds.outHeight > 0) return true
    return runCatching {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val width = info.size.width
            val height = info.size.height
            val longEdge = maxOf(width, height)
            if (width > 0 && height > 0 && longEdge > VALIDATION_LONG_EDGE_PX) {
                val scale = VALIDATION_LONG_EDGE_PX.toFloat() / longEdge
                decoder.setTargetSize(
                    (width * scale).roundToInt().coerceAtLeast(1),
                    (height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
        val valid = bitmap.width > 0 && bitmap.height > 0
        bitmap.recycle()
        valid
    }.getOrElse { error ->
        Log.w(TAG, "ImageDecoder validation failed: ${file.absolutePath}", error)
        false
    }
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
    runCatching { BitmapFactory.decodeFile(path, bounds) }
        .onFailure { Log.w(TAG, "BitmapFactory bounds failed while decoding: $path", it) }
    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >=
            CHAT_BACKGROUND_TARGET_LONG_EDGE_PX
        ) {
            sample *= 2
        }
        val bitmap = runCatching {
            BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        }.onFailure { Log.w(TAG, "BitmapFactory.decodeFile threw: $path", it) }.getOrNull()
        if (bitmap != null) {
            return@runCatching applyExifOrientation(file, bitmap)
        }
        Log.w(TAG, "BitmapFactory.decodeFile returned null, falling back to ImageDecoder: $path")
    }
    decodeWithImageDecoder(file)
}.getOrElse { error ->
    Log.w(TAG, "decodeChatBackgroundBitmap failed: $path", error)
    null
}

/**
 * BitmapFactory 解不出来的图（部分 HEIF/WebP、非标准 JPEG 等）改用 ImageDecoder 兜底。
 * ImageDecoder 自带 EXIF 方向处理，无需再 applyExifOrientation；按长边 1440 目标尺寸降采样。
 */
private fun decodeWithImageDecoder(file: File): Bitmap? = runCatching {
    val source = ImageDecoder.createSource(file)
    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val width = info.size.width
        val height = info.size.height
        val longEdge = maxOf(width, height)
        if (width > 0 && height > 0 && longEdge > CHAT_BACKGROUND_TARGET_LONG_EDGE_PX) {
            val scale = CHAT_BACKGROUND_TARGET_LONG_EDGE_PX.toFloat() / longEdge
            decoder.setTargetSize(
                (width * scale).roundToInt().coerceAtLeast(1),
                (height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }
    if (bitmap.width <= 0 || bitmap.height <= 0) {
        bitmap.recycle()
        null
    } else {
        bitmap
    }
}.getOrElse { error ->
    Log.w(TAG, "ImageDecoder decode failed: ${file.absolutePath}", error)
    null
}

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

/** 内置默认背景图层：全屏 Crop + 同款薄遮罩，玻璃采样与自定义图一致。 */
@Composable
internal fun DefaultBackgroundImageLayer(
    isDark: Boolean,
    modifier: Modifier = Modifier,
    scrimAlpha: Float = 0.08f,
) {
    Box(modifier = modifier) {
        Image(
            painter = androidx.compose.ui.res.painterResource(
                io.github.mangi.eta.R.drawable.default_background,
            ),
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

/** 终端壁纸层：自定义图或默认背景图，按不透明度垫在终端文字下。 */
@Composable
internal fun TerminalWallpaperLayer(
    path: String?,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    val a = alpha.coerceIn(0f, 1f)
    if (a <= 0f) return
    if (path.isNullOrBlank()) {
        Box(modifier = modifier) {
            Image(
                painter = androidx.compose.ui.res.painterResource(
                    io.github.mangi.eta.R.drawable.default_background,
                ),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = a,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        val file = File(path)
        val cacheKey = "$path#${file.lastModified()}#${file.length()}"
        val image by produceState(initialValue = ChatBackgroundImageCache.peek(cacheKey), cacheKey) {
            value = ChatBackgroundImageCache.load(path, cacheKey)
        }
        val bitmap = image ?: return
        Box(modifier = modifier) {
            Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop, alpha = a, modifier = Modifier.fillMaxSize())
        }
    }
}
