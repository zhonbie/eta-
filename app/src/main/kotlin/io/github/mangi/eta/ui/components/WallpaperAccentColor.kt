package io.github.mangi.eta.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.util.Log
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "WallpaperAccentColor"

// 提取主色只需小图：长边降采样到约 96px，像素量足够分桶又不占内存。
private const val WALLPAPER_ACCENT_TARGET_LONG_EDGE_PX = 96
private const val HUE_BUCKET_COUNT = 36

/**
 * 背景图主色种子缓存：背景图只有一张，单条目即可。
 * 缓存键带文件修改时间与大小，固定文件名覆盖换图后也能命中新图。
 */
private object WallpaperAccentColorCache {
    @Volatile
    private var cachedKey: String? = null

    @Volatile
    private var cachedSeedArgb: Int? = null

    fun peek(key: String): Int? = if (cachedKey == key) cachedSeedArgb else null

    fun store(key: String, seedArgb: Int?) {
        cachedKey = key
        cachedSeedArgb = seedArgb
    }
}

/**
 * 后台提取背景图主色作强调色种子（ARGB），结果单条目缓存；
 * 调用方再把种子落盘到 AppearanceSettings，重启后直接用、不必重算。
 * 文件不存在或解码失败返回 null，调用方保持原配色。
 */
internal suspend fun extractWallpaperAccentSeedArgb(path: String): Int? =
    withContext(Dispatchers.Default) {
        val file = File(path)
        if (!file.isFile) return@withContext null
        val cacheKey = "$path#${file.lastModified()}#${file.length()}"
        WallpaperAccentColorCache.peek(cacheKey)?.let { return@withContext it }
        val bitmap = decodeWallpaperAccentBitmap(file) ?: return@withContext null
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            dominantAccentArgb(pixels).also { seed ->
                WallpaperAccentColorCache.store(cacheKey, seed)
            }
        } finally {
            bitmap.recycle()
        }
    }

private fun decodeWallpaperAccentBitmap(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }
        .onFailure { Log.w(TAG, "bounds failed: ${file.absolutePath}", it) }
    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >=
            WALLPAPER_ACCENT_TARGET_LONG_EDGE_PX
        ) {
            sample *= 2
        }
        val bitmap = runCatching {
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        }.onFailure { Log.w(TAG, "decodeFile failed: ${file.absolutePath}", it) }.getOrNull()
        if (bitmap != null) return bitmap
    }
    // BitmapFactory 解不出的图（部分 HEIF/WebP 等）用 ImageDecoder 小尺寸软件解码兜底。
    return runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val width = info.size.width
            val height = info.size.height
            val longEdge = max(width, height)
            if (width > 0 && height > 0 && longEdge > WALLPAPER_ACCENT_TARGET_LONG_EDGE_PX) {
                val scale = WALLPAPER_ACCENT_TARGET_LONG_EDGE_PX.toFloat() / longEdge
                decoder.setTargetSize(
                    (width * scale).roundToInt().coerceAtLeast(1),
                    (height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
    }.onFailure { Log.w(TAG, "ImageDecoder failed: ${file.absolutePath}", it) }.getOrNull()
}

/**
 * 从像素里挑主色种子：按色相分 36 桶，饱和度越高、明度越接近中间的像素权重越大，
 * 取权重最大的桶做加权平均；整图接近灰阶时退回全图平均色。无可用像素返回 null。
 * 纯函数，不依赖 Android 图形类，可单测。
 */
internal fun dominantAccentArgb(pixels: IntArray): Int? {
    if (pixels.isEmpty()) return null
    val bucketWeight = DoubleArray(HUE_BUCKET_COUNT)
    val bucketRed = DoubleArray(HUE_BUCKET_COUNT)
    val bucketGreen = DoubleArray(HUE_BUCKET_COUNT)
    val bucketBlue = DoubleArray(HUE_BUCKET_COUNT)
    var totalCount = 0L
    var totalRed = 0L
    var totalGreen = 0L
    var totalBlue = 0L
    for (pixel in pixels) {
        val alpha = (pixel ushr 24) and 0xFF
        if (alpha < 200) continue
        val red = (pixel ushr 16) and 0xFF
        val green = (pixel ushr 8) and 0xFF
        val blue = pixel and 0xFF
        totalCount++
        totalRed += red
        totalGreen += green
        totalBlue += blue
        val maxChannel = max(red, max(green, blue))
        val minChannel = min(red, min(green, blue))
        val delta = maxChannel - minChannel
        if (maxChannel == 0 || delta == 0) continue
        val saturation = delta.toFloat() / maxChannel
        if (saturation < 0.12f) continue
        val hue = when (maxChannel) {
            red -> 60f * (((green - blue).toFloat() / delta) % 6f)
            green -> 60f * ((blue - red).toFloat() / delta + 2f)
            else -> 60f * ((red - green).toFloat() / delta + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val value = maxChannel / 255f
        // 明度太暗或太亮的像素不适合做种子，权重打折；饱和度平方放大鲜明色。
        val lightnessFactor = 1f - abs(value - 0.6f).coerceAtMost(0.6f) / 0.6f * 0.65f
        val weight = (saturation * saturation * lightnessFactor).toDouble()
        val bucket = (hue / 360f * HUE_BUCKET_COUNT).toInt().coerceIn(0, HUE_BUCKET_COUNT - 1)
        bucketWeight[bucket] += weight
        bucketRed[bucket] += red * weight
        bucketGreen[bucket] += green * weight
        bucketBlue[bucket] += blue * weight
    }
    if (totalCount == 0L) return null
    val bestBucket = bucketWeight.indices.maxByOrNull { bucketWeight[it] } ?: -1
    val red: Int
    val green: Int
    val blue: Int
    if (bestBucket >= 0 && bucketWeight[bestBucket] > 0.0) {
        val weight = bucketWeight[bestBucket]
        red = (bucketRed[bestBucket] / weight).roundToInt()
        green = (bucketGreen[bestBucket] / weight).roundToInt()
        blue = (bucketBlue[bestBucket] / weight).roundToInt()
    } else {
        red = (totalRed / totalCount).toInt()
        green = (totalGreen / totalCount).toInt()
        blue = (totalBlue / totalCount).toInt()
    }
    return normalizeSeedArgb(red, green, blue)
}

/** 种子色明度钳制：太暗提亮、太亮压暗，保证 miuix 种子配色有足够色阶空间。 */
private fun normalizeSeedArgb(red: Int, green: Int, blue: Int): Int {
    val maxChannel = max(red, max(green, blue))
    val minChannel = min(red, min(green, blue))
    val scale = when {
        maxChannel in 1..89 -> 120f / maxChannel
        minChannel > 205 -> 205f / minChannel
        else -> 1f
    }
    fun channel(value: Int): Int = (value * scale).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (channel(red) shl 16) or (channel(green) shl 8) or channel(blue)
}
