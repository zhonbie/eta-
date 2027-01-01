package io.github.mangi.eta.ui.pet

import android.graphics.BitmapFactory
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 宠物形象：白龙 GPT 用真实动作包精灵图（assets/pets/bailong/，来源 hunmer/aboutme-pets
 * 与 lokicorvus/crosspet，CC BY-NC-SA 4.0 署名、非商用、相同方式共享，老大自用）；
 * 其余内置三只 Canvas 自绘；导入宠物按 pack.json 的 fps 播序列帧。mood 决定动作。
 */
@Composable
internal fun PetFigure(
    petId: String,
    mood: PetMood,
    modifier: Modifier = Modifier,
    imported: ImportedPet? = null,
    animationName: String? = null,
    playing: Boolean = true,
    tier: Int = 0,
) {
    if (imported != null) {
        ImportedPetFigure(pet = imported, mood = mood, modifier = modifier, animationName = animationName, playing = playing, tier = tier)
        return
    }
    if (petId == PET_ID_BAILONG) {
        BailongSpriteFigure(mood = mood.basicMood, modifier = modifier, playing = playing)
        return
    }
    val phase = if (playing) {
        val transition = rememberInfiniteTransition(label = "pet")
        val animated by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "petPhase",
        )
        animated
    } else 0f
    Canvas(modifier = modifier) {
        drawBuiltinPet(petId = petId, mood = mood, phase = phase)
    }
}


/** 白龙精灵图规格：每状态一张 WebP 大图，36 帧（原 12fps 抽 6fps，6 秒循环），6 列。 */
private data class BailongSheet(val frameWidth: Int, val frameHeight: Int)

private fun bailongSheet(mood: PetMood): BailongSheet = when (mood.basicMood) {
    PetMood.Idle -> BailongSheet(176, 225)
    PetMood.Thinking -> BailongSheet(176, 175)
    PetMood.Tool -> BailongSheet(176, 157)
    PetMood.Done -> BailongSheet(176, 205)
    PetMood.Failed -> BailongSheet(176, 211)
    PetMood.Tap -> BailongSheet(176, 237)
    else -> BailongSheet(176, 225)
}

private const val BAILONG_COLUMNS = 6
private const val BAILONG_FRAME_COUNT = 36
private const val BAILONG_FPS = 6

@Composable
private fun BailongSpriteFigure(mood: PetMood, modifier: Modifier, playing: Boolean) {
    val context = LocalContext.current
    val sheet = bailongSheet(mood)
    val bitmap = remember(mood) {
        runCatching {
            context.assets.open("pets/bailong/${mood.packKey}.webp").use {
                BitmapFactory.decodeStream(it)
            }
        }.getOrNull()
    }
    var frameIndex by remember(mood) { mutableIntStateOf(0) }
    LaunchedEffect(mood, playing) {
        if (!playing) return@LaunchedEffect
        frameIndex = 0
        while (true) {
            delay(1000L / BAILONG_FPS)
            frameIndex = (frameIndex + 1) % BAILONG_FRAME_COUNT
        }
    }
    if (bitmap == null) {
        // 精灵图缺失时回退自绘白龙，不白屏。
        val transition = rememberInfiniteTransition(label = "petFallback")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "petFallbackPhase",
        )
        Canvas(modifier = modifier) {
            drawBuiltinPet(petId = PET_ID_BAILONG, mood = mood, phase = phase)
        }
        return
    }
    Canvas(modifier = modifier) {
        val scale = minOf(size.width / sheet.frameWidth, size.height / sheet.frameHeight)
        val dstW = (sheet.frameWidth * scale).toInt().coerceAtLeast(1)
        val dstH = (sheet.frameHeight * scale).toInt().coerceAtLeast(1)
        drawImage(
            image = bitmap.asImageBitmap(),
            srcOffset = IntOffset(
                (frameIndex % BAILONG_COLUMNS) * sheet.frameWidth,
                (frameIndex / BAILONG_COLUMNS) * sheet.frameHeight,
            ),
            srcSize = IntSize(sheet.frameWidth, sheet.frameHeight),
            dstOffset = IntOffset(
                ((size.width - dstW) / 2f).toInt(),
                (size.height - dstH).toInt(),
            ),
            dstSize = IntSize(dstW, dstH),
        )
    }
}

@Composable
private fun ImportedPetFigure(
    pet: ImportedPet,
    mood: PetMood,
    modifier: Modifier,
    animationName: String?,
    playing: Boolean,
    tier: Int,
) {
    val animation = remember(pet, mood, animationName, tier) { pet.animationFor(mood, animationName, tier) }
    var frameIndex by remember(pet.id, animation?.name) { mutableIntStateOf(0) }
    LaunchedEffect(pet.id, animation, playing) {
        if (!playing || animation == null || animation.frames.size <= 1) return@LaunchedEffect
        while (true) {
            delay(animation.frames[frameIndex.coerceIn(animation.frames.indices)].durationMs.toLong())
            if (frameIndex + 1 == animation.frames.size && !animation.loop) break
            frameIndex = (frameIndex + 1) % animation.frames.size
        }
    }
    val frame = animation?.frames?.getOrNull(frameIndex)
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, pet.id, frame) {
        value = if (frame == null) null else withContext(Dispatchers.IO) { PetFrameBitmaps.decode(pet.dir, frame) }
    }
    Canvas(modifier = modifier) {
        val image = bitmap ?: return@Canvas
        val canvasW = pet.canvasWidth.takeIf { it > 0 } ?: image.width.toFloat()
        val canvasH = pet.canvasHeight.takeIf { it > 0 } ?: image.height.toFloat()
        val box = animation?.box ?: PetArtBox(0f, 0f, canvasW, canvasH)
        val anchorX = if (pet.canvasWidth > 0) pet.anchorX else canvasW / 2
        val baseline = if (pet.canvasHeight > 0) pet.baseline else canvasH
        val scale = minOf(size.width / canvasW, size.height / canvasH)
        drawImage(
            image = image.asImageBitmap(),
            dstOffset = IntOffset(
                (size.width / 2 + (box.x - anchorX) * scale).toInt(),
                (size.height - (baseline - box.y) * scale).toInt(),
            ),
            dstSize = IntSize((box.width * scale).toInt().coerceAtLeast(1), (box.height * scale).toInt().coerceAtLeast(1)),
            filterQuality = if (pet.pixelArt) FilterQuality.None else FilterQuality.Low,
        )
    }
}

/** Region decoding avoids allocating the whole sprite atlas on every animation frame. */
internal object PetFrameBitmaps {
    private val cache = object : android.util.LruCache<String, android.graphics.Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap): Int = value.allocationByteCount
    }

    fun decode(dir: File, frame: PetSpriteFrame): android.graphics.Bitmap? {
        val file = File(dir, frame.sheet)
        val key = "${file.absolutePath}:${file.lastModified()}:${frame.x}:${frame.y}:${frame.width}:${frame.height}"
        cache.get(key)?.let { return it }
        val bitmap = runCatching {
            if (frame.width > 0 && frame.height > 0) {
                @Suppress("DEPRECATION")
                val decoder = android.graphics.BitmapRegionDecoder.newInstance(file.absolutePath, false)
                    ?: return@runCatching null
                try {
                    if (frame.x + frame.width > decoder.width || frame.y + frame.height > decoder.height) return@runCatching null
                    var sample = 1
                    while (frame.width / sample > 512 || frame.height / sample > 512) sample *= 2
                    decoder.decodeRegion(android.graphics.Rect(frame.x, frame.y, frame.x + frame.width, frame.y + frame.height),
                        BitmapFactory.Options().apply { inSampleSize = sample })
                } finally {
                    decoder.recycle()
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) sample *= 2
                BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }.getOrNull()
        bitmap?.let { cache.put(key, it) }
        return bitmap
    }
}

private data class PetPalette(
    val body: Color,
    val belly: Color,
    val accent: Color,
    val earInner: Color,
    val eye: Color,
    val blush: Color,
)

private fun paletteFor(petId: String): PetPalette = when (petId) {
    PET_ID_MOTUAN -> PetPalette(
        body = Color(0xFF3A3F52), belly = Color(0xFF565E7A),
        accent = Color(0xFFFFC24B), earInner = Color(0xFF8E7CC3),
        eye = Color(0xFFFFE9A8), blush = Color(0xFF7A6FA8),
    )
    else -> PetPalette( // 难安小兽：奶白 + 紫
        body = Color(0xFFF4EFFA), belly = Color(0xFFFFFFFF),
        accent = Color(0xFF7C5CD6), earInner = Color(0xFFD9C8F5),
        eye = Color(0xFF3B2E5A), blush = Color(0xFFF2B8C6),
    )
}

private fun DrawScope.drawBuiltinPet(petId: String, mood: PetMood, phase: Float) {
    val u = size.minDimension
    if (u <= 0f) return
    val cx = size.width / 2f
    val groundY = size.height * 0.92f
    val t = phase * 2f * PI.toFloat()

    // 动作参数：呼吸浮动、眨眼、完成跳跃、失败垂头、点击压扁。
    val breath = sin(t) * 0.012f
    val jump = if (mood == PetMood.Done) abs(sin(t * 1.5f)) * 0.10f else 0f
    val droop = if (mood == PetMood.Failed) 0.045f else 0f
    val squash = if (mood == PetMood.Tap) 1f - abs(sin(t * 2f)) * 0.14f else 1f
    val toolBounce = if (mood == PetMood.Tool) abs(sin(t * 3f)) * 0.03f else 0f
    val lift = (breath + jump + toolBounce - droop) * u
    val blink = phase in 0.46f..0.50f || phase in 0.92f..0.96f

    // 地面影子（跳起时变小变淡）
    val shadowScale = 1f - jump * 2.2f
    drawOval(
        color = Color.Black.copy(alpha = 0.14f * shadowScale.coerceIn(0.4f, 1f)),
        topLeft = Offset(cx - u * 0.30f * shadowScale, groundY - u * 0.035f),
        size = Size(u * 0.60f * shadowScale, u * 0.07f),
    )

    if (petId == PET_ID_BAILONG) {
        drawWhiteDragon(cx = cx, groundY = groundY - lift, u = u, mood = mood, blink = blink, squash = squash, phase = phase)
    } else if (petId == PET_ID_BAIZE) {
        drawPixelBaize(cx = cx, groundY = groundY - lift, u = u, mood = mood, blink = blink, squash = squash, phase = phase)
    } else {
        drawRoundPet(
            petId = petId, palette = paletteFor(petId), cx = cx,
            groundY = groundY - lift, u = u, mood = mood,
            blink = blink, squash = squash, phase = phase,
        )
    }
    drawMoodMarks(cx = cx, topY = groundY - lift - u * 0.88f, u = u, mood = mood, phase = phase)
}

/** 圆滚滚小兽（难安小兽 / 墨团猫共用骨架，配色与角/耳不同）。 */
private fun DrawScope.drawRoundPet(
    petId: String,
    palette: PetPalette,
    cx: Float,
    groundY: Float,
    u: Float,
    mood: PetMood,
    blink: Boolean,
    squash: Float,
    phase: Float,
) {
    val bodyW = u * 0.62f / squash
    val bodyH = u * 0.66f * squash
    val bodyTop = groundY - bodyH
    val earDroop = if (mood == PetMood.Failed) u * 0.06f else 0f
    val tailWag = sin(phase * 2f * PI.toFloat() * 2f) * u * 0.03f

    // 尾巴
    drawLine(
        color = palette.accent,
        start = Offset(cx + bodyW * 0.42f, groundY - u * 0.10f),
        end = Offset(cx + bodyW * 0.62f + tailWag, groundY - u * 0.30f),
        strokeWidth = u * 0.07f,
        cap = StrokeCap.Round,
    )
    drawCircle(
        color = palette.accent,
        radius = u * 0.055f,
        center = Offset(cx + bodyW * 0.62f + tailWag, groundY - u * 0.32f),
    )

    // 耳朵 / 角
    if (petId == PET_ID_MOTUAN) {
        listOf(-1f, 1f).forEach { side ->
            val ear = Path().apply {
                moveTo(cx + side * bodyW * 0.34f, bodyTop + u * 0.10f + earDroop)
                lineTo(cx + side * bodyW * 0.46f, bodyTop - u * 0.13f + earDroop * 1.6f)
                lineTo(cx + side * bodyW * 0.10f, bodyTop + u * 0.02f + earDroop)
                close()
            }
            drawPath(ear, palette.body)
            val inner = Path().apply {
                moveTo(cx + side * bodyW * 0.33f, bodyTop + u * 0.06f + earDroop)
                lineTo(cx + side * bodyW * 0.41f, bodyTop - u * 0.07f + earDroop * 1.6f)
                lineTo(cx + side * bodyW * 0.19f, bodyTop + u * 0.01f + earDroop)
                close()
            }
            drawPath(inner, palette.earInner)
        }
    } else {
        // 难安小兽：两只小弯角 + 呆毛
        listOf(-1f, 1f).forEach { side ->
            drawArc(
                color = palette.accent,
                startAngle = if (side < 0) 200f else -20f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(cx + side * bodyW * 0.30f - u * 0.09f, bodyTop - u * 0.12f + earDroop),
                size = Size(u * 0.18f, u * 0.18f),
                style = Stroke(width = u * 0.045f, cap = StrokeCap.Round),
            )
        }
        drawLine(
            color = palette.accent,
            start = Offset(cx, bodyTop + u * 0.01f),
            end = Offset(cx + u * 0.05f, bodyTop - u * 0.11f + earDroop),
            strokeWidth = u * 0.035f,
            cap = StrokeCap.Round,
        )
        drawCircle(palette.accent, u * 0.035f, Offset(cx + u * 0.06f, bodyTop - u * 0.12f + earDroop))
    }

    // 身体 + 肚皮
    drawOval(
        color = palette.body,
        topLeft = Offset(cx - bodyW / 2f, bodyTop),
        size = Size(bodyW, bodyH),
    )
    drawOval(
        color = palette.belly,
        topLeft = Offset(cx - bodyW * 0.30f, groundY - bodyH * 0.52f),
        size = Size(bodyW * 0.60f, bodyH * 0.48f),
    )
    // 围巾/项圈
    drawRoundRect(
        color = palette.accent,
        topLeft = Offset(cx - bodyW * 0.34f, bodyTop + bodyH * 0.34f),
        size = Size(bodyW * 0.68f, u * 0.075f),
        cornerRadius = CornerRadius(u * 0.04f, u * 0.04f),
    )
    if (petId == PET_ID_MOTUAN) {
        drawCircle(Color(0xFFFFC24B), u * 0.045f, Offset(cx, bodyTop + bodyH * 0.46f))
    }

    // 脚
    listOf(-1f, 1f).forEach { side ->
        drawOval(
            color = palette.accent.copy(alpha = 0.85f),
            topLeft = Offset(cx + side * bodyW * 0.26f - u * 0.075f, groundY - u * 0.045f),
            size = Size(u * 0.15f, u * 0.06f),
        )
    }

    // 手：工具状态举起右手挥动，其余垂在两侧
    val wave = if (mood == PetMood.Tool || mood == PetMood.Done) {
        sin(phase * 2f * PI.toFloat() * 3f) * u * 0.04f
    } else {
        0f
    }
    drawLine(
        color = palette.body,
        start = Offset(cx - bodyW * 0.46f, bodyTop + bodyH * 0.55f),
        end = Offset(cx - bodyW * 0.58f, bodyTop + bodyH * 0.78f),
        strokeWidth = u * 0.09f, cap = StrokeCap.Round,
    )
    val rightHandEnd = if (mood == PetMood.Tool || mood == PetMood.Done) {
        Offset(cx + bodyW * 0.60f + wave, bodyTop + bodyH * 0.22f)
    } else {
        Offset(cx + bodyW * 0.58f, bodyTop + bodyH * 0.78f)
    }
    drawLine(
        color = palette.body,
        start = Offset(cx + bodyW * 0.46f, bodyTop + bodyH * 0.55f),
        end = rightHandEnd,
        strokeWidth = u * 0.09f, cap = StrokeCap.Round,
    )

    drawFace(
        palette = palette, cx = cx, faceY = bodyTop + bodyH * 0.30f,
        u = u, mood = mood, blink = blink,
    )
}

private fun DrawScope.drawFace(
    palette: PetPalette,
    cx: Float,
    faceY: Float,
    u: Float,
    mood: PetMood,
    blink: Boolean,
) {
    val eyeDx = u * 0.13f
    val lookUp = if (mood == PetMood.Thinking) -u * 0.02f else 0f
    val lookSide = if (mood == PetMood.Thinking) u * 0.02f else 0f
    listOf(-1f, 1f).forEach { side ->
        val ex = cx + side * eyeDx + lookSide
        val ey = faceY + lookUp
        when {
            mood == PetMood.Failed -> {
                // >< 闭眼
                drawLine(palette.eye, Offset(ex - u * 0.035f, ey - u * 0.03f),
                    Offset(ex + u * 0.035f, ey + u * 0.03f), u * 0.022f, StrokeCap.Round)
                drawLine(palette.eye, Offset(ex - u * 0.035f, ey + u * 0.03f),
                    Offset(ex + u * 0.035f, ey - u * 0.03f), u * 0.022f, StrokeCap.Round)
            }
            blink || mood == PetMood.Done || mood == PetMood.Tap -> {
                // 眯眯眼（完成/被摸时是弯弯的笑眼）
                drawArc(
                    color = palette.eye,
                    startAngle = 15f, sweepAngle = 150f, useCenter = false,
                    topLeft = Offset(ex - u * 0.045f, ey - u * 0.045f),
                    size = Size(u * 0.09f, u * 0.09f),
                    style = Stroke(width = u * 0.024f, cap = StrokeCap.Round),
                )
            }
            else -> {
                drawOval(
                    color = palette.eye,
                    topLeft = Offset(ex - u * 0.032f, ey - u * 0.045f),
                    size = Size(u * 0.064f, u * 0.09f),
                )
                drawCircle(Color.White, u * 0.016f, Offset(ex + u * 0.012f, ey - u * 0.018f))
            }
        }
        // 腮红
        drawOval(
            color = palette.blush.copy(alpha = 0.75f),
            topLeft = Offset(cx + side * u * 0.21f - u * 0.045f, faceY + u * 0.045f),
            size = Size(u * 0.09f, u * 0.05f),
        )
    }
    // 嘴
    when (mood.basicMood) {
        PetMood.Done, PetMood.Tap -> drawArc(
            color = palette.eye, startAngle = 20f, sweepAngle = 140f, useCenter = false,
            topLeft = Offset(cx - u * 0.05f, faceY + u * 0.015f),
            size = Size(u * 0.10f, u * 0.09f),
            style = Stroke(width = u * 0.022f, cap = StrokeCap.Round),
        )
        PetMood.Failed -> drawArc(
            color = palette.eye, startAngle = 200f, sweepAngle = 140f, useCenter = false,
            topLeft = Offset(cx - u * 0.045f, faceY + u * 0.055f),
            size = Size(u * 0.09f, u * 0.08f),
            style = Stroke(width = u * 0.022f, cap = StrokeCap.Round),
        )
        PetMood.Thinking, PetMood.Tool -> drawCircle(
            palette.eye, u * 0.022f, Offset(cx, faceY + u * 0.075f),
        )
        else -> drawArc(
            color = palette.eye, startAngle = 30f, sweepAngle = 120f, useCenter = false,
            topLeft = Offset(cx - u * 0.04f, faceY + u * 0.02f),
            size = Size(u * 0.08f, u * 0.07f),
            style = Stroke(width = u * 0.02f, cap = StrokeCap.Round),
        )
    }
}

/** 白泽像素风：16x14 像素图自绘（独角、鬃毛、小翅膀），眨眼时换眼行。 */
private fun DrawScope.drawPixelBaize(
    cx: Float,
    groundY: Float,
    u: Float,
    mood: PetMood,
    blink: Boolean,
    squash: Float,
    phase: Float,
) {
    val rows = if (blink || mood == PetMood.Done || mood == PetMood.Tap) {
        BAIZE_PIXELS_BLINK
    } else {
        BAIZE_PIXELS
    }
    val cols = rows.maxOf { it.length }
    val cell = u * 0.78f / cols
    val width = cell * cols
    val height = cell * rows.size * squash
    val left = cx - width / 2f
    val top = groundY - height
    val wingFlap = if (mood == PetMood.Tool || mood == PetMood.Done) {
        (sin(phase * 2f * PI.toFloat() * 3f) * 0.5f + 0.5f)
    } else {
        0.3f
    }
    rows.forEachIndexed { rowIndex, row ->
        row.forEachIndexed { colIndex, ch ->
            val color = BAIZE_COLORS[ch] ?: return@forEachIndexed
            val isWing = ch == 'W'
            val yOffset = if (isWing) -wingFlap * cell * 0.8f else 0f
            drawRect(
                color = color,
                topLeft = Offset(left + colIndex * cell, top + rowIndex * cell * squash + yOffset),
                size = Size(cell + 0.5f, cell * squash + 0.5f),
            )
        }
    }
}

private val BAIZE_COLORS = mapOf(
    'H' to Color(0xFFFFC24B), // 角
    'M' to Color(0xFF7C5CD6), // 鬃毛
    'B' to Color(0xFFF7F3FF), // 身体
    'E' to Color(0xFF3B2E5A), // 眼睛
    'P' to Color(0xFFF2B8C6), // 腮红
    'W' to Color(0xFFB9A7E8), // 翅膀
    'F' to Color(0xFF7C5CD6), // 脚
    'N' to Color(0xFFD9C8F5), // 鼻尖
)

private val BAIZE_PIXELS = listOf(
    ".......HH.......",
    "......HHHH......",
    "..MM..HHHH..MM..",
    ".MMMM.BBBB.MMMM.",
    ".MMMBBBBBBBBMMM.",
    "WW.MBBBBBBBBM.WW",
    "WWWMBEEBBEEBMWWW",
    ".WWMBBBBBBBBMWW.",
    "...MBPPBBPPBM...",
    "...MBBBNNBBBM...",
    "....BBBBBBBB....",
    "....BBBBBBBB....",
    "....FF....FF....",
)

private val BAIZE_PIXELS_BLINK = listOf(
    ".......HH.......",
    "......HHHH......",
    "..MM..HHHH..MM..",
    ".MMMM.BBBB.MMMM.",
    ".MMMBBBBBBBBMMM.",
    "WW.MBBBBBBBBM.WW",
    "WWWMBEEBBEEBMWWW".replace("EE", "BB"),
    ".WWMBBBBBBBBMWW.",
    "...MBPPBBPPBM...",
    "...MBBBNNBBBM...",
    "....BBBBBBBB....",
    "....BBBBBBBB....",
    "....FF....FF....",
)


/**
 * 白龙 GPT：原创自绘 Q 版白发龙角小女孩（白发、白裙、小翅膀、龙尾）。
 * 参考素材上游代码 MIT 但素材禁商用，故不搬原图；待机呼吸眨眼、
 * 思考抬眼、工具挥手、完成跳跃、失败垂头由 mood + phase 驱动。
 */
private fun DrawScope.drawWhiteDragon(
    cx: Float,
    groundY: Float,
    u: Float,
    mood: PetMood,
    blink: Boolean,
    squash: Float,
    phase: Float,
) {
    val hair = Color(0xFFF3EEF7)
    val hairShade = Color(0xFFD9CFE8)
    val skin = Color(0xFFFFE9DC)
    val dress = Color(0xFFFFFFFF)
    val dressShade = Color(0xFFE4DCF2)
    val accent = Color(0xFF9B7ED9)
    val horn = Color(0xFFE8DCC8)
    val eye = Color(0xFF6B4FA1)
    val blush = Color(0xFFF2B8C6)
    val sway = sin(phase * 2f * PI.toFloat()) * u * 0.012f
    val droop = if (mood == PetMood.Failed) u * 0.035f else 0f
    val headCx = cx + sway
    val headCy = groundY - u * 0.62f * squash + droop
    val headR = u * 0.21f

    // 龙尾（身后摆动，尖端心形鳞）
    val tailWag = sin(phase * 2f * PI.toFloat() * 2f) * u * 0.035f
    drawLine(
        color = hairShade,
        start = Offset(cx + u * 0.10f, groundY - u * 0.16f),
        end = Offset(cx + u * 0.34f + tailWag, groundY - u * 0.10f),
        strokeWidth = u * 0.055f, cap = StrokeCap.Round,
    )
    drawCircle(accent, u * 0.045f, Offset(cx + u * 0.36f + tailWag, groundY - u * 0.10f))

    // 小翅膀（工具/完成时扇动）
    val flap = if (mood == PetMood.Tool || mood == PetMood.Done) {
        abs(sin(phase * 2f * PI.toFloat() * 3f)) * u * 0.05f
    } else {
        u * 0.015f
    }
    listOf(-1f, 1f).forEach { side ->
        val wing = Path().apply {
            moveTo(cx + side * u * 0.13f, groundY - u * 0.40f)
            quadraticBezierTo(
                cx + side * u * 0.38f, groundY - u * 0.56f - flap,
                cx + side * u * 0.40f, groundY - u * 0.34f - flap * 0.5f,
            )
            quadraticBezierTo(
                cx + side * u * 0.28f, groundY - u * 0.34f,
                cx + side * u * 0.30f, groundY - u * 0.24f,
            )
            quadraticBezierTo(
                cx + side * u * 0.20f, groundY - u * 0.28f,
                cx + side * u * 0.13f, groundY - u * 0.30f,
            )
            close()
        }
        drawPath(wing, hairShade.copy(alpha = 0.92f))
    }

    // 长发后层（垂到裙摆两侧，波浪发尾）
    listOf(-1f, 1f).forEach { side ->
        val lock = Path().apply {
            moveTo(headCx + side * headR * 0.82f, headCy - headR * 0.55f)
            quadraticBezierTo(
                headCx + side * u * 0.27f, headCy + u * 0.18f,
                headCx + side * u * 0.24f + sway * side, groundY - u * 0.14f,
            )
            quadraticBezierTo(
                headCx + side * u * 0.17f, groundY - u * 0.20f,
                headCx + side * u * 0.18f, groundY - u * 0.30f,
            )
            quadraticBezierTo(
                headCx + side * u * 0.13f, headCy + u * 0.10f,
                headCx + side * headR * 0.45f, headCy + headR * 0.35f,
            )
            close()
        }
        drawPath(lock, hair)
        drawPath(lock, hairShade.copy(alpha = 0.35f), style = Stroke(width = u * 0.012f))
    }

    // 白裙（蓬蓬裙 + 紫色腰带 + 裙边波浪）
    val dressTop = groundY - u * 0.40f * squash
    val skirt = Path().apply {
        moveTo(cx - u * 0.11f, dressTop)
        lineTo(cx + u * 0.11f, dressTop)
        quadraticBezierTo(cx + u * 0.26f, groundY - u * 0.20f, cx + u * 0.25f, groundY - u * 0.10f)
        quadraticBezierTo(cx + u * 0.16f, groundY - u * 0.055f, cx + u * 0.08f, groundY - u * 0.10f)
        quadraticBezierTo(cx, groundY - u * 0.055f, cx - u * 0.08f, groundY - u * 0.10f)
        quadraticBezierTo(cx - u * 0.16f, groundY - u * 0.055f, cx - u * 0.25f, groundY - u * 0.10f)
        quadraticBezierTo(cx - u * 0.26f, groundY - u * 0.20f, cx - u * 0.11f, dressTop)
        close()
    }
    drawPath(skirt, dress)
    drawPath(skirt, dressShade, style = Stroke(width = u * 0.014f))
    drawRoundRect(
        color = accent,
        topLeft = Offset(cx - u * 0.115f, dressTop + u * 0.015f),
        size = Size(u * 0.23f, u * 0.045f),
        cornerRadius = CornerRadius(u * 0.02f, u * 0.02f),
    )
    drawCircle(Color(0xFFFFC24B), u * 0.028f, Offset(cx, dressTop + u * 0.038f))
    // 小脚
    listOf(-1f, 1f).forEach { side ->
        drawOval(
            color = accent.copy(alpha = 0.9f),
            topLeft = Offset(cx + side * u * 0.09f - u * 0.045f, groundY - u * 0.045f),
            size = Size(u * 0.09f, u * 0.045f),
        )
    }

    // 手臂（工具/完成举右手挥动，失败垂下）
    val wave = if (mood == PetMood.Tool || mood == PetMood.Done) {
        sin(phase * 2f * PI.toFloat() * 3f) * u * 0.035f
    } else {
        0f
    }
    drawLine(
        color = skin,
        start = Offset(cx - u * 0.11f, dressTop + u * 0.04f),
        end = Offset(cx - u * 0.20f, dressTop + u * 0.17f + droop),
        strokeWidth = u * 0.05f, cap = StrokeCap.Round,
    )
    val rightEnd = if (mood == PetMood.Tool || mood == PetMood.Done) {
        Offset(cx + u * 0.23f + wave, dressTop - u * 0.08f)
    } else {
        Offset(cx + u * 0.20f, dressTop + u * 0.17f + droop)
    }
    drawLine(
        color = skin,
        start = Offset(cx + u * 0.11f, dressTop + u * 0.04f),
        end = rightEnd,
        strokeWidth = u * 0.05f, cap = StrokeCap.Round,
    )

    // 龙角（弯角 + 分叉，失败时随头垂下）
    listOf(-1f, 1f).forEach { side ->
        val base = Offset(headCx + side * headR * 0.62f, headCy - headR * 0.78f + droop * 0.5f)
        val tip = Offset(headCx + side * headR * 1.05f, headCy - headR * 1.55f + droop)
        drawLine(horn, base, tip, u * 0.045f, StrokeCap.Round)
        drawLine(
            horn,
            Offset(headCx + side * headR * 0.88f, headCy - headR * 1.22f + droop * 0.8f),
            Offset(headCx + side * headR * 1.28f, headCy - headR * 1.30f + droop),
            u * 0.032f, StrokeCap.Round,
        )
    }

    // 脸
    drawCircle(skin, headR, Offset(headCx, headCy))
    // 刘海（锯齿发梢 + 两侧鬓发）
    val bangs = Path().apply {
        moveTo(headCx - headR * 1.02f, headCy + headR * 0.10f)
        quadraticBezierTo(headCx - headR * 1.05f, headCy - headR * 1.05f, headCx, headCy - headR * 1.08f)
        quadraticBezierTo(headCx + headR * 1.05f, headCy - headR * 1.05f, headCx + headR * 1.02f, headCy + headR * 0.10f)
        lineTo(headCx + headR * 0.72f, headCy - headR * 0.28f)
        lineTo(headCx + headR * 0.48f, headCy + headR * 0.02f)
        lineTo(headCx + headR * 0.24f, headCy - headR * 0.30f)
        lineTo(headCx, headCy + headR * 0.04f)
        lineTo(headCx - headR * 0.24f, headCy - headR * 0.30f)
        lineTo(headCx - headR * 0.48f, headCy + headR * 0.02f)
        lineTo(headCx - headR * 0.72f, headCy - headR * 0.28f)
        close()
    }
    drawPath(bangs, hair)
    drawPath(bangs, hairShade.copy(alpha = 0.4f), style = Stroke(width = u * 0.010f))
    // 头顶小花
    drawCircle(blush, u * 0.030f, Offset(headCx + headR * 0.78f, headCy - headR * 0.72f))
    drawCircle(Color.White, u * 0.016f, Offset(headCx + headR * 0.78f, headCy - headR * 0.72f))

    // 眼睛 / 腮红 / 嘴（复用 mood 规则：眨眼、笑眼、><、思考抬眼）
    val palette = PetPalette(
        body = hair, belly = dress, accent = accent,
        earInner = hairShade, eye = eye, blush = blush,
    )
    drawFace(palette = palette, cx = headCx, faceY = headCy + headR * 0.28f, u = u, mood = mood, blink = blink)
}

/** 头顶状态标记：思考省略号、工具火花、完成星星、失败汗滴。 */
private fun DrawScope.drawMoodMarks(cx: Float, topY: Float, u: Float, mood: PetMood, phase: Float) {
    when (mood.basicMood) {
        PetMood.Thinking -> {
            for (i in 0..2) {
                val active = ((phase * 3f).toInt() % 3) == i
                drawCircle(
                    color = Color(0xFF7C5CD6).copy(alpha = if (active) 0.95f else 0.35f),
                    radius = u * if (active) 0.035f else 0.026f,
                    center = Offset(cx + (i - 1) * u * 0.11f, topY - u * 0.02f),
                )
            }
        }
        PetMood.Tool -> {
            val spark = 0.6f + 0.4f * abs(sin(phase * 2f * PI.toFloat() * 2f))
            drawStar(Offset(cx + u * 0.34f, topY + u * 0.06f), u * 0.07f * spark, Color(0xFFFFC24B))
            drawStar(Offset(cx - u * 0.36f, topY + u * 0.14f), u * 0.05f * spark, Color(0xFF55B9FA))
        }
        PetMood.Done -> {
            drawStar(Offset(cx - u * 0.32f, topY), u * 0.07f, Color(0xFFFFC24B))
            drawStar(Offset(cx + u * 0.32f, topY), u * 0.07f, Color(0xFFFFC24B))
            drawStar(Offset(cx, topY - u * 0.08f), u * 0.055f, Color(0xFFF2B8C6))
        }
        PetMood.Failed -> {
            val drop = Path().apply {
                moveTo(cx + u * 0.34f, topY)
                quadraticBezierTo(cx + u * 0.40f, topY + u * 0.09f, cx + u * 0.34f, topY + u * 0.13f)
                quadraticBezierTo(cx + u * 0.28f, topY + u * 0.09f, cx + u * 0.34f, topY)
                close()
            }
            drawPath(drop, Color(0xFF55B9FA))
        }
        PetMood.Tap -> {
            drawStar(Offset(cx + u * 0.30f, topY + u * 0.02f), u * 0.06f, Color(0xFFF28BB4))
            drawStar(Offset(cx - u * 0.30f, topY + u * 0.02f), u * 0.06f, Color(0xFFF28BB4))
        }
        else -> Unit
    }
}

private fun DrawScope.drawStar(center: Offset, radius: Float, color: Color) {
    val path = Path()
    for (i in 0 until 8) {
        val angle = i * PI.toFloat() / 4f - PI.toFloat() / 2f
        val r = if (i % 2 == 0) radius else radius * 0.42f
        val x = center.x + r * kotlin.math.cos(angle)
        val y = center.y + r * sin(angle)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color)
}
