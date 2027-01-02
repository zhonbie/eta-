package io.github.mangi.eta.agent.tool.chat

import android.content.Context
import io.github.mangi.eta.agent.device.BoundedFileCopy
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.media.PresentedFilePayload
import io.github.mangi.eta.agent.media.PresentedFilePolicy
import io.github.mangi.eta.agent.model.catalog.AgentFileToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.terminal.files.FileToolException
import io.github.mangi.eta.agent.terminal.shellQuote
import java.io.File
import java.util.UUID
import org.json.JSONObject

/** 将已解析的普通文件复制到受管目录，聊天卡片不再依赖原路径。 */
internal class AgentPresentFileTools(
    private val context: Context,
    private val root: BoundedRootCommandExecutor,
) {
    fun checkSourcePath(path: String) {
        PresentedFilePolicy.denialCode(path, context.packageName)?.let { code ->
            throw FileToolException(code, "出于安全原因不能发送此文件（凭证、系统路径或其它应用私有目录）")
        }
    }

    fun publish(source: File, sourceName: String, title: String, allowRoot: Boolean): AgentModelClient.ToolResult {
        checkSourcePath(source.path)
        val canonical = if (allowRoot && !source.canRead()) {
            // App 的 canonicalFile 无法穿透只有 Root 可进入的目录。
            val resolved = executeRoot("readlink -f -- ${shellQuote(source.path)}")
            val path = resolved.stdout.removeSuffix("\n")
            if (!resolved.ok || resolved.truncated || !path.startsWith("/") || path.any(Char::isISOControl)) {
                throw FileToolException("FILE_NOT_FOUND", "文件不存在或当前身份无法解析路径")
            }
            File(path)
        } else {
            source.canonicalFile
        }
        checkSourcePath(canonical.path)

        val displayName = PresentedFilePolicy.deliveryName(sourceName, title)
        val managedDir = File(File(context.applicationContext.filesDir, MANAGED_DIR), UUID.randomUUID().toString())
        if (!managedDir.mkdirs()) {
            throw FileToolException("FILE_STAGE_FAILED", "无法创建文件受管目录")
        }
        val destination = File(managedDir, displayName)
        var published = false
        try {
            val bytes = stage(canonical, destination, allowRoot)
            val mimeType = PresentedFilePolicy.mimeFor(sourceName)
            val payload = PresentedFilePayload(
                filePath = destination.absolutePath,
                displayName = displayName,
                mimeType = mimeType,
                kind = PresentedFilePolicy.kindFor(sourceName, mimeType),
                bytes = bytes,
            )
            return AgentModelClient.ToolResult(
                content = JSONObject()
                    .put("ok", true)
                    .put("tool", AgentFileToolCatalog.PRESENT_FILE)
                    .put("display_name", displayName)
                    .put("bytes", bytes)
                    .put("user_visible", true)
                    .put("display_note", "文件卡片已发送。没有其他待办时请直接简短答复，无需继续运行工具或输出路径。")
                    .toString(),
                command = payload.encode(),
            ).also { published = true }
        } finally {
            if (!published) {
                destination.delete()
                managedDir.delete()
            }
        }
    }

    private fun stage(source: File, destination: File, allowRoot: Boolean): Long {
        val dir = checkNotNull(destination.parentFile)
        val maxBytes = PresentedFilePolicy.MAX_BYTES
        if (source.isFile && source.canRead()) {
            try {
                return source.inputStream().use { input ->
                    destination.outputStream().use { output ->
                        BoundedFileCopy.copyWithStorageReserve(input, output, dir, source.length(), maxBytes)
                    }
                }
            } catch (_: BoundedFileCopy.TooLargeException) {
                throw tooLarge()
            } catch (_: BoundedFileCopy.InsufficientStorageException) {
                throw insufficientStorage()
            }
        }
        if (!allowRoot) {
            throw FileToolException("FILE_ACCESS_DENIED", "白泽无法读取文件，请核对路径和身份")
        }

        val quoted = shellQuote(source.path)
        val probe = executeRoot("[ -f $quoted ] && [ -r $quoted ] && stat -c %s -- $quoted")
        val expectedBytes = probe.stdout.trim().toLongOrNull()?.takeIf { it >= 0 }
        if (!probe.ok || expectedBytes == null) {
            throw FileToolException("FILE_NOT_FOUND", "文件不存在或当前身份无法读取")
        }
        if (expectedBytes > maxBytes) throw tooLarge()
        val limit = minOf(maxBytes, BoundedFileCopy.availableWriteAllowance(dir) ?: maxBytes)
        if (expectedBytes > limit) throw insufficientStorage()
        // App 创建目标文件，保留属主和私有权限；head 防止源文件在探测后增长而写满设备。
        if (!destination.createNewFile()) throw FileToolException("FILE_STAGE_FAILED", "无法创建文件副本")
        val copy = executeRoot("head -c ${limit + 1} -- $quoted > ${shellQuote(destination.path)}")
        val bytes = destination.length()
        if (bytes > maxBytes) throw tooLarge()
        if (bytes > limit) throw insufficientStorage()
        if (!copy.ok || bytes != expectedBytes) {
            throw FileToolException("FILE_STAGE_FAILED", "无法完整复制文件，请确认文件写入已完成后重试")
        }
        return bytes
    }

    private fun executeRoot(command: String): BoundedRootCommandExecutor.Result =
        root.execute(command, timeoutMillis = 15_000L, maxOutputBytes = 8192).also {
            if (it.timedOut) throw FileToolException("FILE_TIMEOUT", "读取文件超时")
        }

    private fun tooLarge() = FileToolException("FILE_TOO_LARGE", "文件超过 50 MiB 上限，无法在对话中发送")

    private fun insufficientStorage() = FileToolException("FILE_INSUFFICIENT_STORAGE", "设备剩余空间不足，无法暂存文件")

    companion object {
        const val MANAGED_DIR = "presented_files"
    }
}
