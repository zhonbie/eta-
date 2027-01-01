package io.github.mangi.eta.ui.pet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.coroutineContext

/** Public workshop protocol. The configured origin never receives account credentials. */
internal data class PetWorkshopEntry(
    val id: String,
    val version: String,
    val title: String,
    val author: String,
    val category: String,
    val license: String,
    val description: String,
    val path: String,
    val sha256: String,
    val size: Long,
    val preview: PetWorkshopPreview? = null,
)

internal data class PetWorkshopPreview(
    val path: String,
    val sha256: String,
    val size: Int,
    val width: Int,
    val height: Int,
)

internal class PetWorkshopClient(origin: String, private val language: String) {
    val origin: String = normalizeOrigin(origin)

    suspend fun catalog(): List<PetWorkshopEntry> = withContext(Dispatchers.IO) {
        decodeCatalog(String(read("/market/workshop.json", 8 * 1024 * 1024), Charsets.UTF_8))
    }

    internal fun decodeCatalog(body: String): List<PetWorkshopEntry> {
        val json = JSONObject(body)
        require(json.optInt("schema") == 1) { "Unsupported workshop schema" }
        val withdrawn = json.optJSONArray("withdrawn") ?: JSONArray()
        val revoked = (0 until withdrawn.length()).mapNotNull { index ->
            withdrawn.optJSONObject(index)?.takeIf { it.optString("kind") == "pet" }
                ?.let { it.optString("id") to it.optString("version") }
        }.toSet()
        val entries = listOf("entries", "largeEntries").flatMap { key ->
            val rows = json.optJSONArray(key) ?: JSONArray()
            (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
        }
        val seen = mutableSetOf<String>()
        return entries.filter { it.optString("kind") == "pet" }.mapNotNull { row ->
            val id = row.getString("id")
            val version = row.getString("version")
            require(id.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}"))) { "Invalid pet ID" }
            require(version.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,127}"))) { "Invalid pet version" }
            require(seen.add(id)) { "Duplicate pet in workshop catalog" }
            val blocked = row.optJSONArray("blockedVersions") ?: JSONArray()
            if ((id to version) in revoked || (0 until blocked.length()).any { blocked.optString(it) == version }) {
                return@mapNotNull null
            }
            val sha = row.getString("sha256").lowercase()
            require(sha.matches(Regex("[0-9a-f]{64}"))) { "Invalid archive digest" }
            val path = row.getString("url")
            require(path == "/market/workshop/pet/$id/$version/$sha.zip") { "Invalid archive path" }
            val size = row.getLong("size")
            require(size in 1..MAX_ARCHIVE_BYTES.toLong()) { "Pet archive exceeds download limit" }
            val preview = row.optJSONObject("preview")?.let { value ->
                val pSha = value.getString("sha256").lowercase()
                val pPath = value.getString("path")
                val pSize = value.getInt("size")
                val width = value.getInt("width")
                val height = value.getInt("height")
                require(pSha.matches(Regex("[0-9a-f]{64}")) &&
                    pPath == "/market/workshop/pet/$id/$version/$sha/preview/$pSha.png" &&
                    pSize in 1..2097152 && width in 1..512 && height in 1..512) { "Invalid preview descriptor" }
                PetWorkshopPreview(pPath, pSha, pSize, width, height)
            }
            PetWorkshopEntry(
                id = id,
                version = version,
                title = localized(row.opt("title")).ifBlank { id },
                author = row.optString("author"),
                category = row.optString("category"),
                license = row.optString("license"),
                description = localized(row.opt("description")),
                path = path,
                sha256 = sha,
                size = size,
                preview = preview,
            )
        }
    }

    suspend fun preview(entry: PetWorkshopEntry): Bitmap? = withContext(Dispatchers.IO) {
        val descriptor = entry.preview ?: return@withContext null
        val bytes = read(descriptor.path, descriptor.size)
        verify(bytes, descriptor.size.toLong(), descriptor.sha256)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outMimeType == "image/png" && bounds.outWidth == descriptor.width &&
            bounds.outHeight == descriptor.height) { "Preview dimensions do not match" }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = maxOf(1, maxOf(descriptor.width, descriptor.height) / 192)
        })
    }

    suspend fun install(
        context: Context,
        entry: PetWorkshopEntry,
        progress: suspend (Float) -> Unit,
    ): ImportedPet = withContext(Dispatchers.IO) {
        // Every install checks the latest public catalog, including revocations.
        val current = catalog().firstOrNull { it.id == entry.id }
            ?: error("This pet was withdrawn. Refresh the catalog.")
        require(current.version == entry.version && current.sha256 == entry.sha256 && current.size == entry.size) {
            "This workshop version has changed or was withdrawn. Refresh the catalog."
        }
        val bytes = read(entry.path, entry.size.toInt(), progress)
        verify(bytes, entry.size, entry.sha256)
        ByteArrayInputStream(bytes).use { PetPackStore(context).importZip(it) }
    }

    private suspend fun read(
        path: String,
        maxBytes: Int,
        progress: suspend (Float) -> Unit = {},
    ): ByteArray {
        val connection = URI(origin + path).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", if (path.endsWith(".json")) "application/json" else "application/octet-stream")
        connection.setRequestProperty("Cache-Control", "no-cache")
        try {
            require(connection.responseCode == 200) { "Workshop HTTP ${connection.responseCode}" }
            val declaredSize = connection.contentLengthLong
            require(declaredSize < 0 || declaredSize <= maxBytes) { "Workshop response is too large" }
            val output = java.io.ByteArrayOutputStream(minOf(maxBytes, 65536))
            connection.inputStream.use { input ->
                val buffer = ByteArray(16384)
                var lastPercent = -1
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size().toLong() + count <= maxBytes) { "Workshop response is too large" }
                    output.write(buffer, 0, count)
                    val percent = (output.size().toLong() * 100 / maxBytes).toInt()
                    if (percent != lastPercent) {
                        lastPercent = percent
                        progress(output.size().toFloat() / maxBytes)
                    }
                }
            }
            return output.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    private fun verify(bytes: ByteArray, size: Long, sha: String) {
        require(bytes.size.toLong() == size) { "Download size does not match the catalog" }
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        require(actual == sha) { "Download checksum does not match the catalog" }
    }

    private fun localized(value: Any?): String = when (value) {
        is String -> value
        is JSONObject -> value.optString(language).ifBlank { value.optString(language.substringBefore('-')) }
            .ifBlank { value.optString("en") }.ifBlank { value.optString("zh") }
        else -> ""
    }.take(4000)

    companion object {
        const val MAX_ARCHIVE_BYTES = 50 * 1024 * 1024

        fun normalizeOrigin(value: String): String {
            val uri = URI(value.trim())
            require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null &&
                uri.rawQuery == null && uri.fragment == null && (uri.path.isNullOrEmpty() || uri.path == "/")) {
                "Enter an HTTPS origin, for example https://pets.example.com"
            }
            return uri.toString().trimEnd('/')
        }
    }
}
