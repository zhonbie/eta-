package io.github.mangi.eta.ui.app

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text

private const val TAG = "StartupAnimation"
private const val STARTUP_ANIMATION_DIR = "startup_animation"
private const val STARTUP_ANIMATION_FILE = "custom_startup_animation.mp4"
internal const val DEFAULT_STARTUP_ANIMATION_ASSET = "startup_animation.mp4"
// 自定义视频再长也只播前 15 秒，避免启动被长视频卡住；点任意处可跳过。
private const val STARTUP_ANIMATION_MAX_MS = 15_000L
private const val STARTUP_ANIMATION_MAX_BYTES = 80L * 1024 * 1024

private fun startupAnimationFile(context: Context): File =
    File(File(context.filesDir, STARTUP_ANIMATION_DIR), STARTUP_ANIMATION_FILE)

/**
 * 把用户选的视频复制到应用私有目录。先落临时文件校验可读（时长>0、大小上限）
 * 再替换，坏文件不会顶掉旧动画；成功返回绝对路径，失败返回 null。
 */
internal suspend fun importStartupAnimation(context: Context, uri: Uri): String? =
    withContext(Dispatchers.IO) {
        val target = startupAnimationFile(context)
        val temp = File(target.parentFile, "$STARTUP_ANIMATION_FILE.tmp")
        val imported = runCatching {
            target.parentFile?.mkdirs()
            val input = context.contentResolver.openInputStream(uri) ?: return@runCatching false
            input.use { stream ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > STARTUP_ANIMATION_MAX_BYTES) return@runCatching false
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (temp.length() <= 0L) return@runCatching false
            val retriever = MediaMetadataRetriever()
            val durationMs = try {
                retriever.setDataSource(temp.absolutePath)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
            } finally {
                runCatching { retriever.release() }
            }
            if (durationMs <= 0L) return@runCatching false
            if (temp.renameTo(target)) {
                true
            } else {
                temp.copyTo(target, overwrite = true)
                temp.delete()
                true
            }
        }.getOrElse { error ->
            Log.w(TAG, "importStartupAnimation failed for $uri", error)
            false
        }
        if (!imported) temp.delete()
        if (imported) target.absolutePath else null
    }

/** 删除已保存的自定义启动动画文件；设置中的路径由调用方一并置 null。 */
internal suspend fun clearStartupAnimation(context: Context) {
    withContext(Dispatchers.IO) {
        runCatching { startupAnimationFile(context).delete() }
    }
}

/**
 * 启动动画全屏覆盖层：静音播放（自定义视频优先，否则内置默认），
 * 播完/出错/点任意处/超时自动淡出并回调 onFinished。只在冷启动挂载一次。
 */
@Composable
internal fun StartupAnimationOverlay(
    customPath: String?,
    onFinished: () -> Unit,
) {
    var finishing by remember { mutableStateOf(false) }
    val overlayAlpha by animateFloatAsState(
        targetValue = if (finishing) 0f else 1f,
        animationSpec = tween(durationMillis = 220),
        label = "StartupAnimationFade",
        finishedListener = { if (finishing) onFinished() },
    )
    fun finish() {
        if (!finishing) finishing = true
    }
    LaunchedEffect(Unit) {
        delay(STARTUP_ANIMATION_MAX_MS)
        finish()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(overlayAlpha)
            .background(Color.Black)
            .clickable { finish() },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    val player = MediaPlayer()
                    tag = player
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            runCatching {
                                player.setSurface(holder.surface)
                                player.setVolume(0f, 0f)
                                val custom = customPath?.takeIf { File(it).isFile }
                                if (custom != null) {
                                    player.setDataSource(custom)
                                } else {
                                    val afd = ctx.assets.openFd(DEFAULT_STARTUP_ANIMATION_ASSET)
                                    player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                                    afd.close()
                                }
                                player.setOnPreparedListener { it.start() }
                                player.setOnCompletionListener { finish() }
                                player.setOnErrorListener { _, _, _ ->
                                    finish()
                                    true
                                }
                                player.prepareAsync()
                            }.onFailure { error ->
                                Log.w(TAG, "startup animation playback failed", error)
                                finish()
                            }
                        }

                        override fun surfaceChanged(
                            holder: SurfaceHolder,
                            format: Int,
                            width: Int,
                            height: Int,
                        ) = Unit

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            runCatching { player.setSurface(null) }
                        }
                    })
                }
            },
            onRelease = { view ->
                (view.tag as? MediaPlayer)?.let { player ->
                    runCatching { player.stop() }
                    player.release()
                }
            },
        )
        Text(
            text = "跳过",
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp)
                .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(50))
                .clickable { finish() }
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}
