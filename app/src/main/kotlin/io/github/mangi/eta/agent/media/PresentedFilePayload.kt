package io.github.mangi.eta.agent.media

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 通过既有的 `ToolActivityMessageUi.command` 通道传输的「发给用户的文件」载荷
 * （与 [ToolImageActivityPayload] 同一模式）：零数据库迁移，实时流、历史恢复
 * 与归档回放都能渲染文件卡片。[filePath] 指向白泽受管目录里的副本，
 * 原文件被删/改名后卡片仍可预览、打开、分享、保存。
 */
@Immutable
@Serializable
internal data class PresentedFilePayload(
    val schema: String = SCHEMA_V1,
    val filePath: String = "",
    val displayName: String = "",
    val mimeType: String = "application/octet-stream",
    val kind: String = KIND_OTHER,
    val bytes: Long = 0L,
) {
    fun encode(): String = json.encodeToString(this)

    companion object {
        const val SCHEMA_V1 = "eta_presented_file_v1"
        const val KIND_IMAGE = "image"
        const val KIND_HTML = "html"
        const val KIND_TEXT = "text"
        const val KIND_PDF = "pdf"
        const val KIND_DOCUMENT = "document"
        const val KIND_ARCHIVE = "archive"
        const val KIND_AUDIO = "audio"
        const val KIND_VIDEO = "video"
        const val KIND_OTHER = "other"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun isEncoded(raw: String?): Boolean {
            if (raw.isNullOrBlank()) return false
            val trimmed = raw.trim()
            return trimmed.startsWith("{") && trimmed.contains("\"$SCHEMA_V1\"")
        }

        fun decode(raw: String?): PresentedFilePayload? {
            if (!isEncoded(raw)) return null
            val parsed = runCatching {
                json.decodeFromString<PresentedFilePayload>(raw!!.trim())
            }.getOrNull() ?: return null
            if (parsed.schema != SCHEMA_V1 || parsed.filePath.isBlank()) return null
            return parsed
        }
    }
}

/**
 * present_file 的本地文件安全校验（纯逻辑，可单测）：
 * 只发普通文件；凭证类文件与其它应用私有目录一律拒绝；
 * 相对路径只允许落在工作区内（防 `../` 穿越）。
 */
internal object PresentedFilePolicy {
    const val MAX_BYTES: Long = 50L * 1024 * 1024

    private val deniedSegments = setOf(".ssh", ".gnupg", ".aws")
    private val deniedNamePrefixes = listOf(".env", "id_rsa", "id_ed25519", "id_ecdsa", "credentials")
    private val deniedExtensions = setOf("key", "pem", "jks", "keystore", "p12", "pfx")

    /** 返回拒绝原因码，null 表示放行。[ownPackage] 为白泽自身包名。 */
    fun denialCode(canonicalPath: String, ownPackage: String): String? {
        val path = canonicalPath.replace('\\', '/')
        val segments = path.split('/').filter { it.isNotEmpty() }
        val name = segments.lastOrNull()?.lowercase().orEmpty()
        if (segments.any { it.lowercase() in deniedSegments }) return "FILE_SENSITIVE_PATH"
        if (deniedNamePrefixes.any { name.startsWith(it) }) return "FILE_SENSITIVE_PATH"
        if (name.substringAfterLast('.', "") in deniedExtensions) return "FILE_SENSITIVE_PATH"
        if (listOf("/proc", "/sys", "/dev").any { path == it || path.startsWith("$it/") }) {
            return "FILE_SENSITIVE_PATH"
        }
        if (path.startsWith("/data/")) {
            val ownRoots = listOf(
                "/data/data/$ownPackage/",
                "/data/user/0/$ownPackage/",
                "/data/local/tmp/",
            )
            if (ownRoots.none { path.startsWith(it) }) return "FILE_SENSITIVE_PATH"
        }
        return null
    }

    /** 保留成品原扩展名，避免展示名改变打开方式；路径片段和 UTF-8 长度都受限。 */
    fun deliveryName(sourceName: String, title: String): String {
        val extension = sourceName.substringAfterLast('.', "")
            .takeIf { '.' in sourceName && it.matches(Regex("[A-Za-z0-9]{1,16}")) }
            ?.let { ".$it" }.orEmpty()
        val cleaned = title.substringAfterLast('/').substringAfterLast('\\')
            .filterNot(Char::isISOControl).trim().takeIf { it.isNotBlank() && it != "." && it != ".." }
            ?: sourceName.filterNot(Char::isISOControl).trim().takeIf { it.isNotBlank() && it != "." && it != ".." }
            ?: "file"
        val stem = if (extension.isNotEmpty() && cleaned.endsWith(extension, ignoreCase = true)) {
            cleaned.dropLast(extension.length)
        } else {
            cleaned
        }
        return buildString {
            var bytes = 0
            for (point in stem.ifBlank { "file" }.codePoints().toArray()) {
                val character = String(Character.toChars(point))
                bytes += character.toByteArray(Charsets.UTF_8).size
                if (bytes > 200 - extension.length) break
                append(character)
            }
            append(extension)
        }
    }

    fun kindFor(displayName: String, mimeType: String): String {
        val ext = displayName.substringAfterLast('.', "").lowercase()
        return when {
            mimeType.startsWith("image/") -> PresentedFilePayload.KIND_IMAGE
            ext == "html" || ext == "htm" -> PresentedFilePayload.KIND_HTML
            ext == "pdf" -> PresentedFilePayload.KIND_PDF
            mimeType.startsWith("audio/") -> PresentedFilePayload.KIND_AUDIO
            mimeType.startsWith("video/") -> PresentedFilePayload.KIND_VIDEO
            ext in setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz") ->
                PresentedFilePayload.KIND_ARCHIVE
            ext in setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "epub") ->
                PresentedFilePayload.KIND_DOCUMENT
            mimeType.startsWith("text/") || ext in setOf(
                "md", "markdown", "txt", "json", "csv", "log", "xml", "yaml", "yml",
                "kt", "java", "py", "js", "ts", "css", "sh", "toml", "ini",
            ) -> PresentedFilePayload.KIND_TEXT
            else -> PresentedFilePayload.KIND_OTHER
        }
    }

    fun mimeFor(displayName: String): String =
        when (displayName.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "text/html"
            "md", "markdown" -> "text/markdown"
            "txt", "log" -> "text/plain"
            "json" -> "application/json"
            "csv" -> "text/csv"
            "xml" -> "text/xml"
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a" -> "audio/mp4"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "zip" -> "application/zip"
            "apk" -> "application/vnd.android.package-archive"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            else -> "application/octet-stream"
        }
}
