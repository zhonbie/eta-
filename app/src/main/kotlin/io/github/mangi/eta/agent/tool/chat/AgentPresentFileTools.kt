package io.github.mangi.eta.agent.tool.chat

import android.content.Context
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.media.PresentedFilePayload
import io.github.mangi.eta.agent.media.PresentedFilePolicy
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.terminal.TerminalPrivateStorage
import java.io.File
import java.io.IOException
import java.util.UUID
import org.json.JSONObject

/**
 * present_file：把本地文件直接发到用户聊天界面（文件卡片，可预览/打开/分享/保存）。
 *
 * 安全边界：只发普通文件且不超过 [PresentedFilePolicy.MAX_BYTES]；凭证类文件、
 * 其它应用私有目录、/proc 等系统路径拒绝（见 [PresentedFilePolicy.denialCode]）；
 * 相对路径只解析到白泽工作区内。文件先复制进受管目录 presented_files/ 再发卡，
 * 卡片不依赖原文件存续；应用读不到时才走 Root 复制并 chmod 644。
 */
internal class AgentPresentFileTools(
    private val context: Context,
    private val root: BoundedRootCommandExecutor,
    private val rootAvailable: () -> Boolean = { RootAccess.isGranted },
) {
    fun presentFile(args: JSONObject): AgentModelClient.ToolResult {
        val rawPath = args.optString("path").trim().removePrefix("file://")
        if (rawPath.isBlank() || rawPath.any { it.isISOControl() }) {
            return error("FILE_PATH_INVALID", "path 不能为空且不能含控制字符")
        }
        val source = resolveSource(rawPath)
            ?: return error("FILE_PATH_DENIED", "相对路径只能指向白泽工作区内的文件")
        val canonical = runCatching { source.canonicalFile }.getOrElse {
            return error("FILE_PATH_INVALID", "路径无法解析：$rawPath")
        }
        PresentedFilePolicy.denialCode(canonical.path, context.packageName)?.let { code ->
            return error(code, "出于安全原因不能发送此文件（凭证类或其它应用私有目录）")
        }
        val displayName = PresentedFilePolicy.sanitizeDisplayName(
            raw = args.optString("title").ifBlank { canonical.name },
            fallback = canonical.name.ifBlank { "file" },
        )
        val managedDir = File(
            File(context.applicationContext.filesDir, MANAGED_DIR),
            UUID.randomUUID().toString(),
        )
        if (!managedDir.mkdirs() && !managedDir.isDirectory) {
            return error("FILE_STAGE_FAILED", "无法创建文件受管目录")
        }
        val destination = File(managedDir, displayName)
        val staged = stage(canonical, destination)
        if (staged != null) {
            destination.delete()
            managedDir.delete()
            return staged
        }
        val bytes = destination.length()
        if (bytes > PresentedFilePolicy.MAX_BYTES) {
            destination.delete()
            managedDir.delete()
            return error("FILE_TOO_LARGE", "文件超过 50 MiB 上限，无法在对话中发送")
        }
        val mimeType = PresentedFilePolicy.mimeFor(displayName)
        val payload = PresentedFilePayload(
            filePath = destination.absolutePath,
            displayName = displayName,
            mimeType = mimeType,
            kind = PresentedFilePolicy.kindFor(displayName, mimeType),
            bytes = bytes,
        )
        return AgentModelClient.ToolResult(
            content = JSONObject()
                .put("ok", true)
                .put("tool", "present_file")
                .put("path", canonical.path)
                .put("display_name", displayName)
                .put("bytes", bytes)
                .put("user_visible", true)
                .put(
                    "display_note",
                    "文件已直接以文件卡片发送到用户聊天界面，用户可预览、打开、分享或保存到下载；" +
                        "不要再输出本地路径或 Markdown 文件链接。",
                )
                .toString(),
            command = payload.encode(),
        )
    }

    private fun resolveSource(rawPath: String): File? =
        if (rawPath.startsWith("/")) {
            File(rawPath)
        } else {
            PresentedFilePolicy.resolveInWorkspace(
                TerminalPrivateStorage.workspace(context.applicationContext.filesDir),
                rawPath,
            )
        }

    /** 成功返回 null；失败返回错误结果。 */
    private fun stage(source: File, destination: File): AgentModelClient.ToolResult? {
        if (source.isFile && source.canRead()) {
            if (source.length() > PresentedFilePolicy.MAX_BYTES) {
                return error("FILE_TOO_LARGE", "文件超过 50 MiB 上限，无法在对话中发送")
            }
            return try {
                source.inputStream().use { input ->
                    destination.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > PresentedFilePolicy.MAX_BYTES) {
                                return error("FILE_TOO_LARGE", "文件超过 50 MiB 上限，无法在对话中发送")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                null
            } catch (_: IOException) {
                error("FILE_UNAVAILABLE", "文件读取失败")
            } catch (_: SecurityException) {
                error("FILE_ACCESS_DENIED", "白泽无法读取此文件")
            }
        }
        if (!rootAvailable()) {
            return error(
                "FILE_ACCESS_DENIED",
                "文件不存在或白泽无法读取；请确认路径，或先把文件放进工作区/下载目录",
            )
        }
        val probe = root.execute(
            command = "[ -f ${shellQuote(source.path)} ] || exit 3; " +
                "stat -c %s -- ${shellQuote(source.path)} || exit 4",
            timeoutMillis = TIMEOUT_MS,
            maxOutputBytes = 4096,
        )
        if (!probe.ok) {
            return error("FILE_SOURCE_UNAVAILABLE", "文件不存在或当前不可读")
        }
        val sourceBytes = probe.stdout.trim().toLongOrNull()
            ?: return error("FILE_STAGE_FAILED", "Root 无法读取文件大小")
        if (sourceBytes > PresentedFilePolicy.MAX_BYTES) {
            return error("FILE_TOO_LARGE", "文件超过 50 MiB 上限，无法在对话中发送")
        }
        val copy = root.execute(
            command = "cp -- ${shellQuote(source.path)} ${shellQuote(destination.absolutePath)}" +
                " && chmod 644 ${shellQuote(destination.absolutePath)} || exit 4",
            timeoutMillis = TIMEOUT_MS,
            maxOutputBytes = 4096,
        )
        return if (copy.ok && destination.isFile) {
            null
        } else {
            error("FILE_STAGE_FAILED", "Root 无法将文件复制到白泽受管目录")
        }
    }

    private fun error(code: String, message: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(
            content = JSONObject()
                .put("ok", false)
                .put("code", code)
                .put("message", message)
                .toString(),
        )

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"

    companion object {
        const val MANAGED_DIR = "presented_files"
        private const val TIMEOUT_MS = 30_000L
    }
}
