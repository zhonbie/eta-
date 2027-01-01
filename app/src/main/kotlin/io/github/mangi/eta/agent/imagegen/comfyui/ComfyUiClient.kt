package io.github.mangi.eta.agent.imagegen.comfyui

import io.github.mangi.eta.agent.imagegen.ImageGenException
import io.github.mangi.eta.agent.imagegen.ImageGenInputImage
import io.github.mangi.eta.agent.imagegen.ImageGenOutputImage
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.ComfyUiAuthMode
import io.github.mangi.eta.data.model.ComfyUiImageConfig
import io.github.mangi.eta.data.model.ComfyUiWorkflow
import java.io.IOException
import java.net.URLEncoder
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.json.JSONException
import org.json.JSONObject

/**
 * ComfyUI 客户端：连用户自建服务器。
 * 流程：(可选) /upload/image 上传参考图 → POST /prompt 提交 → 轮询 /history/{id}
 * → GET /view 下载结果图。失败直接抛中文错误，绝不回退云端渠道。
 */
internal object ComfyUiClient {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private const val POLL_INTERVAL_MS = 2_000L
    private const val MAX_WAIT_MS = 10 * 60 * 1_000L
    private const val MAX_IMAGE_BYTES = 32 * 1024 * 1024

    private val httpClient: OkHttpClient by lazy {
        AgentHttpClient.client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    }

    fun normalizeServerUrl(raw: String): String {
        var url = raw.trim().trimEnd('/')
        if (url.isEmpty()) {
            throw ImageGenException("COMFYUI_NO_SERVER", "还没填写 ComfyUI 服务器地址，请前往「设置 → AI 生图 → ComfyUI」填写")
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
        return url
    }

    data class Connection(
        val serverUrl: String,
        val authMode: ComfyUiAuthMode = ComfyUiAuthMode.NONE,
        val username: String = "",
        val secret: String = "",
    ) {
        override fun toString(): String = "ComfyUiConnection(authMode=$authMode, secret=redacted)"
    }

    fun connectionOf(config: ComfyUiImageConfig, secret: String): Connection = Connection(
        serverUrl = config.baseUrl,
        authMode = config.authMode,
        username = config.username,
        secret = secret,
    )

    /** 测试连接：GET /system_stats，成功返回简短说明。 */
    fun testConnection(config: Connection): String {
        val base = normalizeServerUrl(config.serverUrl)
        val body = executeText(config, Request.Builder().url("$base/system_stats").get())
        val root = runCatching { JSONObject(body) }.getOrNull()
        val version = root?.optJSONObject("system")?.optString("comfyui_version").orEmpty()
        return if (version.isNotBlank()) "连接成功，ComfyUI 版本 $version" else "连接成功"
    }

    fun generate(
        config: Connection,
        workflow: ComfyUiWorkflow,
        params: ComfyUiWorkflowEngine.ApplyParams,
        referenceImage: ImageGenInputImage?,
        runController: AgentRunController? = null,
    ): List<ImageGenOutputImage> {
        val base = normalizeServerUrl(config.serverUrl)
        var uploadedName: String? = null
        if (referenceImage != null) {
            runController?.throwIfCancelled()
            uploadedName = uploadImage(config, base, referenceImage)
        }
        val promptJson = try {
            ComfyUiWorkflowEngine.apply(
                workflow,
                params.copy(uploadedImageName = uploadedName),
            )
        } catch (error: ComfyUiWorkflowEngine.WorkflowException) {
            throw ImageGenException("COMFYUI_WORKFLOW_INVALID", error.message ?: "工作流无效")
        }
        runController?.throwIfCancelled()
        val submitBody = JSONObject()
            .put("prompt", promptJson)
            .put("client_id", UUID.randomUUID().toString())
            .toString()
        val submitText = executeText(
            config,
            Request.Builder().url("$base/prompt")
                .post(submitBody.toRequestBody(JSON_MEDIA_TYPE)),
        )
        val promptId = runCatching { JSONObject(submitText).optString("prompt_id") }
            .getOrDefault("")
        if (promptId.isBlank()) {
            throw ImageGenException("COMFYUI_SUBMIT_FAILED", "ComfyUI 没有返回任务 ID，提交可能被拒绝，请检查工作流节点是否齐全")
        }
        val outputs = pollHistory(config, base, promptId, runController)
        if (outputs.isEmpty()) {
            throw ImageGenException("COMFYUI_NO_OUTPUT", "ComfyUI 任务完成但没有输出图片，请确认工作流里有 SaveImage 节点")
        }
        return outputs.map { image ->
            runController?.throwIfCancelled()
            downloadImage(config, base, image)
        }
    }

    private data class OutputImageRef(val filename: String, val subfolder: String, val type: String)

    private fun pollHistory(
        config: Connection,
        base: String,
        promptId: String,
        runController: AgentRunController?,
    ): List<OutputImageRef> {
        val startedAt = System.nanoTime()
        while (true) {
            runController?.throwIfCancelled()
            val text = executeText(
                config,
                Request.Builder().url("$base/history/$promptId").get(),
            )
            val entry = try {
                JSONObject(text).optJSONObject(promptId)
            } catch (_: JSONException) {
                throw ImageGenException("COMFYUI_BAD_HISTORY", "ComfyUI 返回了无效的任务历史，请检查服务地址与代理配置")
            }
            if (entry != null) {
                val status = entry.optJSONObject("status")
                val statusStr = status?.optString("status_str").orEmpty()
                if (statusStr == "error") {
                    throw ImageGenException(
                        "COMFYUI_EXECUTION_ERROR",
                        "ComfyUI 执行工作流时出错，请到 ComfyUI 界面查看该任务的报错（常见原因：模型缺失、节点参数不对）",
                    )
                }
                val outputs = entry.optJSONObject("outputs")
                if (outputs != null && outputs.length() > 0) {
                    val images = mutableListOf<OutputImageRef>()
                    val nodeIds = outputs.keys()
                    while (nodeIds.hasNext()) {
                        val nodeOut = outputs.optJSONObject(nodeIds.next()) ?: continue
                        val arr = nodeOut.optJSONArray("images") ?: continue
                        for (i in 0 until arr.length()) {
                            val img = arr.optJSONObject(i) ?: continue
                            val filename = img.optString("filename")
                            if (filename.isNotBlank()) {
                                images += OutputImageRef(
                                    filename = filename,
                                    subfolder = img.optString("subfolder"),
                                    type = img.optString("type", "output"),
                                )
                            }
                        }
                    }
                    if (images.isNotEmpty()) return images
                }
                if (status?.optBoolean("completed") == true) return emptyList()
            }
            if (System.nanoTime() - startedAt >= TimeUnit.MILLISECONDS.toNanos(MAX_WAIT_MS)) {
                throw ImageGenException("COMFYUI_TIMEOUT", "等待 ComfyUI 生成超时（10 分钟），任务可能还在服务器队列里，请稍后到 ComfyUI 查看")
            }
            // 分片等待并在每片后复查取消：取消响应从最长 2 秒缩到约 200 毫秒。
            // 调用方是阻塞式工具执行，故用 runBlocking + delay 而非改整条调用链为挂起。
            var waitedMs = 0L
            while (waitedMs < POLL_INTERVAL_MS) {
                runController?.throwIfCancelled()
                val sliceMs = minOf(200L, POLL_INTERVAL_MS - waitedMs)
                runBlocking { delay(sliceMs) }
                waitedMs += sliceMs
            }
        }
    }

    private fun uploadImage(
        config: Connection,
        base: String,
        image: ImageGenInputImage,
    ): String {
        val ext = when (image.mimeType.lowercase()) {
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            else -> "png"
        }
        val filename = "baize_ref_${System.currentTimeMillis()}.$ext"
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "image",
                filename,
                image.bytes.toRequestBody(image.mimeType.toMediaType()),
            )
            .addFormDataPart("overwrite", "true")
            .build()
        val text = executeText(
            config,
            Request.Builder().url("$base/upload/image").post(body),
        )
        val name = runCatching { JSONObject(text).optString("name") }.getOrDefault("")
        if (name.isBlank()) {
            throw ImageGenException("COMFYUI_UPLOAD_FAILED", "参考图上传到 ComfyUI 失败，服务器没有返回文件名")
        }
        val subfolder = runCatching { JSONObject(text).optString("subfolder") }.getOrDefault("")
        return if (subfolder.isNotBlank()) "$subfolder/$name" else name
    }

    private fun downloadImage(
        config: Connection,
        base: String,
        ref: OutputImageRef,
    ): ImageGenOutputImage {
        val query = "filename=${enc(ref.filename)}&subfolder=${enc(ref.subfolder)}&type=${enc(ref.type)}"
        val request = authorized(config, Request.Builder().url("$base/view?$query").get())
        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ImageGenException(
                        "COMFYUI_DOWNLOAD_FAILED",
                        "下载 ComfyUI 结果图失败（HTTP ${response.code}）",
                        response.code,
                    )
                }
                val body = response.body
                    ?: throw ImageGenException("COMFYUI_DOWNLOAD_FAILED", "下载 ComfyUI 结果图失败：响应为空")
                val source = body.source()
                val buffer = Buffer()
                val limit = MAX_IMAGE_BYTES.toLong() + 1
                while (buffer.size < limit && source.read(buffer, limit - buffer.size) != -1L) {
                    // 按实际解压后的字节数限流，不依赖 Content-Length。
                }
                if (buffer.size >= limit) {
                    throw ImageGenException("COMFYUI_IMAGE_TOO_LARGE", "ComfyUI 结果图过大（超过 32MB），已放弃保存")
                }
                val bytes = buffer.readByteArray()
                val mime = response.header("Content-Type")?.substringBefore(';')?.trim()
                    ?.takeIf { it.startsWith("image/") } ?: "image/png"
                return ImageGenOutputImage(bytes = bytes, mimeType = mime)
            }
        } catch (error: IOException) {
            throw ImageGenException("COMFYUI_NETWORK", "连接 ComfyUI 服务器失败：${error.message ?: "网络错误"}，请确认服务器地址和网络")
        }
    }

    private fun executeText(config: Connection, builder: Request.Builder): String {
        val request = authorized(config, builder)
        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val hint = when (response.code) {
                        401, 403 -> "认证失败，请检查 ComfyUI 的认证方式和凭据"
                        404 -> "接口不存在，请确认地址是 ComfyUI 服务本身（默认端口 8188）"
                        400 -> "请求被拒绝，工作流可能有节点错误，请到 ComfyUI 界面检查"
                        else -> "服务器返回错误"
                    }
                    throw ImageGenException(
                        "COMFYUI_HTTP_${response.code}",
                        "ComfyUI 请求失败（HTTP ${response.code}）：$hint",
                        response.code,
                    )
                }
                return response.body?.string().orEmpty()
            }
        } catch (error: IOException) {
            throw ImageGenException(
                "COMFYUI_NETWORK",
                "连接 ComfyUI 服务器失败：${error.message ?: "网络错误"}，请确认服务器已启动、地址正确、手机和服务器在同一网络",
            )
        }
    }

    private fun authorized(config: Connection, builder: Request.Builder): Request {
        when (config.authMode) {
            ComfyUiAuthMode.NONE -> Unit
            ComfyUiAuthMode.BEARER -> {
                if (config.secret.isNotBlank()) {
                    builder.header("Authorization", "Bearer ${config.secret.trim()}")
                }
            }
            ComfyUiAuthMode.BASIC -> {
                val raw = "${config.username.trim()}:${config.secret}"
                val encoded = Base64.getEncoder().encodeToString(raw.toByteArray(Charsets.UTF_8))
                builder.header("Authorization", "Basic $encoded")
            }
        }
        return builder.build()
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
