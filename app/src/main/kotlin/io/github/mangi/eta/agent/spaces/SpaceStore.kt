package io.github.mangi.eta.agent.spaces

import android.content.Context
import java.io.File
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 空间（Space）：Agent 生成的本地 HTML 小应用，数据只存 app 私有目录。 */
@Serializable
internal data class SpaceMeta(
    val id: String,
    var title: String,
    val createdAt: Long,
    var updatedAt: Long,
    var currentVersion: Int = 1,
    var latestVersion: Int = 1,
)

internal class SpaceStore(private val rootDir: File) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    constructor(context: Context) : this(File(context.applicationContext.filesDir, "spaces"))

    @Synchronized
    fun list(): List<SpaceMeta> {
        if (!rootDir.isDirectory) return emptyList()
        return rootDir.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { readMeta(it.name) }
            ?.sortedByDescending { it.updatedAt }
            ?: emptyList()
    }

    @Synchronized
    fun get(id: String): SpaceMeta? = readMeta(id)

    @Synchronized
    fun create(title: String, html: String): SpaceMeta {
        val now = System.currentTimeMillis()
        val meta = SpaceMeta(
            id = "space_" + UUID.randomUUID().toString().replace("-", "").take(16),
            title = title.trim().ifEmpty { "未命名空间" }.take(80),
            createdAt = now,
            updatedAt = now,
        )
        val dir = spaceDir(meta.id)
        File(dir, "versions").mkdirs()
        writeVersionFile(meta.id, 1, html)
        writeMeta(meta)
        return meta
    }

    /** 更新为新版本并切换到该版本，旧版本保留可回滚。 */
    @Synchronized
    fun update(id: String, html: String, title: String? = null): SpaceMeta? {
        val meta = readMeta(id) ?: return null
        val next = meta.latestVersion + 1
        writeVersionFile(id, next, html)
        meta.latestVersion = next
        meta.currentVersion = next
        if (!title.isNullOrBlank()) meta.title = title.trim().take(80)
        meta.updatedAt = System.currentTimeMillis()
        writeMeta(meta)
        return meta
    }

    @Synchronized
    fun rename(id: String, title: String): SpaceMeta? {
        val meta = readMeta(id) ?: return null
        if (title.isBlank()) return meta
        meta.title = title.trim().take(80)
        meta.updatedAt = System.currentTimeMillis()
        writeMeta(meta)
        return meta
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val dir = spaceDir(id)
        if (!dir.isDirectory) return false
        return dir.deleteRecursively()
    }

    @Synchronized
    fun versions(id: String): List<Int> {
        val meta = readMeta(id) ?: return emptyList()
        return (1..meta.latestVersion).filter { versionFile(id, it).isFile }
    }

    @Synchronized
    fun rollback(id: String, version: Int): SpaceMeta? {
        val meta = readMeta(id) ?: return null
        if (!versionFile(id, version).isFile) return null
        meta.currentVersion = version
        meta.updatedAt = System.currentTimeMillis()
        writeMeta(meta)
        return meta
    }

    @Synchronized
    fun currentHtml(id: String): String? {
        val meta = readMeta(id) ?: return null
        val file = versionFile(id, meta.currentVersion)
        return if (file.isFile) file.readText(Charsets.UTF_8) else null
    }

    /** 每个空间独立的键值状态，JS bridge 只能访问自己空间的这一份。 */
    @Synchronized
    fun readState(id: String): String {
        val file = File(spaceDir(id), "state.json")
        return if (file.isFile) file.readText(Charsets.UTF_8) else "{}"
    }

    @Synchronized
    fun writeState(id: String, stateJson: String): Boolean {
        if (readMeta(id) == null) return false
        if (stateJson.length > MAX_STATE_CHARS) return false
        val dir = spaceDir(id)
        dir.mkdirs()
        val tmp = File(dir, "state.json.tmp")
        tmp.writeText(stateJson, Charsets.UTF_8)
        return tmp.renameTo(File(dir, "state.json"))
    }

    private fun spaceDir(id: String): File {
        require(ID_PATTERN.matches(id)) { "invalid space id" }
        return File(rootDir, id)
    }

    private fun versionFile(id: String, version: Int): File =
        File(File(spaceDir(id), "versions"), "v$version.html")

    private fun writeVersionFile(id: String, version: Int, html: String) {
        val file = versionFile(id, version)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "v$version.html.tmp")
        tmp.writeText(html, Charsets.UTF_8)
        tmp.renameTo(file)
    }

    private fun readMeta(id: String): SpaceMeta? {
        if (!ID_PATTERN.matches(id)) return null
        val file = File(spaceDir(id), "meta.json")
        if (!file.isFile) return null
        return runCatching { json.decodeFromString<SpaceMeta>(file.readText(Charsets.UTF_8)) }
            .getOrNull()
    }

    private fun writeMeta(meta: SpaceMeta) {
        val dir = spaceDir(meta.id)
        dir.mkdirs()
        val tmp = File(dir, "meta.json.tmp")
        tmp.writeText(json.encodeToString(meta), Charsets.UTF_8)
        tmp.renameTo(File(dir, "meta.json"))
    }

    companion object {
        private val ID_PATTERN = Regex("space_[A-Za-z0-9]{8,32}")
        private const val MAX_STATE_CHARS = 512 * 1024
    }
}
