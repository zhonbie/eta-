package io.github.mangi.eta.ui.pet

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

/** 宠物动作状态：对话界面按运行状态切换，导入包用同名键映射序列帧。 */
internal enum class PetMood(val packKey: String) {
    Idle("idle"),
    Thinking("thinking"),
    Tool("tool"),
    Done("done"),
    Failed("failed"),
    Tap("tap"),
}

internal enum class PetSizeMode { Small, Standard, Large, Custom }

internal data class PetSettings(
    val selectedId: String = PET_ID_BAILONG,
    val sizeMode: PetSizeMode = PetSizeMode.Standard,
    val customSizeDp: Int = 84,
    val quietMode: Boolean = false,
    /** 悬浮位置（0..1 比例），按可用区域换算，换屏/改大小后仍在界内。 */
    val fracX: Float = 0.86f,
    val fracY: Float = 0.82f,
) {
    val sizeDp: Int
        get() = when (sizeMode) {
            PetSizeMode.Small -> 56
            PetSizeMode.Standard -> 84
            PetSizeMode.Large -> 116
            PetSizeMode.Custom -> customSizeDp.coerceIn(PET_MIN_SIZE_DP, PET_MAX_SIZE_DP)
        }
}

internal const val PET_ID_NONE = "none"
internal const val PET_ID_BAILONG = "builtin:bailong"
internal const val PET_ID_NANAN = "builtin:nanan"
internal const val PET_ID_BAIZE = "builtin:baize"
internal const val PET_ID_MOTUAN = "builtin:motuan"
internal const val PET_MIN_SIZE_DP = 44
internal const val PET_MAX_SIZE_DP = 144

/** 内置宠物：白龙 GPT 为 CC BY-NC-SA 精灵图（署名见宠物页），其余自绘。 */
internal val BUILTIN_PET_IDS = listOf(PET_ID_BAILONG, PET_ID_NANAN, PET_ID_BAIZE, PET_ID_MOTUAN)

/** 宠物设置持久化：SharedPreferences + 进程内状态，设置页改完对话页立即生效。 */
internal object PetPrefs {
    private const val PREFS_NAME = "pet_settings"
    private var appContext: Context? = null

    var settings: PetSettings by mutableStateOf(PetSettings())
        private set

    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        settings = PetSettings(
            selectedId = prefs.getString("selected_id", PET_ID_BAILONG) ?: PET_ID_BAILONG,
            sizeMode = runCatching {
                PetSizeMode.valueOf(prefs.getString("size_mode", null) ?: "")
            }.getOrDefault(PetSizeMode.Standard),
            customSizeDp = prefs.getInt("custom_size_dp", 84)
                .coerceIn(PET_MIN_SIZE_DP, PET_MAX_SIZE_DP),
            quietMode = prefs.getBoolean("quiet_mode", false),
            fracX = prefs.getFloat("frac_x", 0.86f).coerceIn(0f, 1f),
            fracY = prefs.getFloat("frac_y", 0.82f).coerceIn(0f, 1f),
        )
    }

    fun update(context: Context, transform: (PetSettings) -> PetSettings) {
        init(context)
        val next = transform(settings)
        settings = next
        val prefs = (appContext ?: context.applicationContext)
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("selected_id", next.selectedId)
            .putString("size_mode", next.sizeMode.name)
            .putInt("custom_size_dp", next.customSizeDp)
            .putBoolean("quiet_mode", next.quietMode)
            .putFloat("frac_x", next.fracX)
            .putFloat("frac_y", next.fracY)
            .apply()
    }
}

/** 一只已导入的宠物：pack.json 解析结果 + 本地目录。 */
internal data class ImportedPet(
    val id: String,
    val name: String,
    val fps: Int,
    /** 状态键（idle/thinking/tool/done/failed/tap）-> 相对路径帧列表。 */
    val frames: Map<String, List<String>>,
    val dir: File,
) {
    fun framesFor(mood: PetMood): List<File> {
        val relative = frames[mood.packKey] ?: frames[PetMood.Idle.packKey] ?: return emptyList()
        return relative.map { File(dir, it) }.filter { it.isFile }
    }
}

internal class PetImportException(message: String) : Exception(message)

/**
 * 导入宠物包存储：filesDir/pets/<uuid>/。
 *
 * 包格式（详见 docs/design/pets.md）：zip 内含 pack.json 与序列帧 PNG。
 * 校验：条目数/单文件/总大小上限、路径穿越（../、绝对路径、反斜杠）、
 * 只收 pack.json 与 PNG、PNG 魔数、pack.json 引用的帧必须存在、fps 范围。
 */
internal class PetPackStore(context: Context) {
    private val rootDir = File(context.applicationContext.filesDir, "pets")

    @Synchronized
    fun list(): List<ImportedPet> {
        if (!rootDir.isDirectory) return emptyList()
        return rootDir.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.mapNotNull { dir -> runCatching { readPack(dir) }.getOrNull() }
            ?.sortedBy { it.name }
            ?: emptyList()
    }

    fun get(id: String): ImportedPet? {
        val dirName = id.removePrefix(IMPORTED_PREFIX)
        if (dirName.isBlank() || dirName.contains('/') || dirName.contains('\\')) return null
        val dir = File(rootDir, dirName)
        if (!dir.isDirectory) return null
        return runCatching { readPack(dir) }.getOrNull()
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val pet = get(id) ?: return false
        return pet.dir.deleteRecursively()
    }

    /** 解析并校验 zip，成功后落盘并返回宠物；失败抛 [PetImportException]（中文原因）。 */
    @Synchronized
    fun importZip(input: InputStream): ImportedPet {
        val entries = LinkedHashMap<String, ByteArray>()
        var totalBytes = 0L
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                validateEntryName(name)
                if (entry.isDirectory) continue
                if (entries.size >= MAX_ENTRIES) {
                    throw PetImportException("包里文件太多（上限 $MAX_ENTRIES 个）")
                }
                if (entries.containsKey(name)) {
                    throw PetImportException("包里有重名文件：$name")
                }
                val isPackJson = name == PACK_JSON
                val isPng = name.lowercase().endsWith(".png")
                if (!isPackJson && !isPng) {
                    throw PetImportException("只支持 pack.json 和 PNG 序列帧，包里有：$name")
                }
                val limit = if (isPackJson) MAX_PACK_JSON_BYTES else MAX_FRAME_BYTES
                val bytes = readLimited(zip, limit)
                    ?: throw PetImportException("文件太大：$name")
                totalBytes += bytes.size
                if (totalBytes > MAX_TOTAL_BYTES) {
                    throw PetImportException("宠物包总大小超过 ${MAX_TOTAL_BYTES / 1024 / 1024}MB")
                }
                if (isPng && !hasPngMagic(bytes)) {
                    throw PetImportException("不是有效的 PNG：$name")
                }
                entries[name] = bytes
            }
        }
        val packBytes = entries[PACK_JSON]
            ?: throw PetImportException("包里缺少 pack.json（要在 zip 根目录）")
        val parsed = parsePackJson(String(packBytes, Charsets.UTF_8))
        // 引用的每一帧都必须真实存在于包内。
        parsed.frames.values.flatten().forEach { frame ->
            if (frame !in entries) throw PetImportException("pack.json 引用的帧不存在：$frame")
        }
        if (parsed.frames[PetMood.Idle.packKey].isNullOrEmpty()) {
            throw PetImportException("pack.json 至少要给 idle（待机）一组帧")
        }

        rootDir.mkdirs()
        val dirName = UUID.randomUUID().toString().replace("-", "")
        val tmpDir = File(rootDir, ".tmp-$dirName")
        val finalDir = File(rootDir, dirName)
        try {
            entries.forEach { (name, bytes) ->
                val target = File(tmpDir, name)
                // 双保险：规范路径必须仍在临时目录内。
                val canonicalTmp = tmpDir.canonicalPath
                if (!target.canonicalPath.startsWith(canonicalTmp + File.separator)) {
                    throw PetImportException("非法路径：$name")
                }
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
            }
            if (!tmpDir.renameTo(finalDir)) {
                throw PetImportException("保存宠物包失败，请重试")
            }
        } catch (e: Exception) {
            tmpDir.deleteRecursively()
            finalDir.deleteRecursively()
            throw e
        }
        return readPack(finalDir)
    }

    private fun readPack(dir: File): ImportedPet {
        val packFile = File(dir, PACK_JSON)
        val parsed = parsePackJson(packFile.readText(Charsets.UTF_8))
        return ImportedPet(
            id = IMPORTED_PREFIX + dir.name,
            name = parsed.name,
            fps = parsed.fps,
            frames = parsed.frames,
            dir = dir,
        )
    }

    private data class ParsedPack(
        val name: String,
        val fps: Int,
        val frames: Map<String, List<String>>,
    )

    private fun parsePackJson(text: String): ParsedPack {
        val root = try {
            JSONObject(text)
        } catch (_: Exception) {
            throw PetImportException("pack.json 不是有效的 JSON")
        }
        val name = root.optString("name").trim()
        if (name.isEmpty() || name.length > 40) {
            throw PetImportException("pack.json 的 name 要在 1~40 个字之间")
        }
        val fps = root.optInt("fps", 8)
        if (fps !in 1..30) throw PetImportException("pack.json 的 fps 要在 1~30 之间")
        val framesNode = root.opt("frames")
            ?: throw PetImportException("pack.json 缺少 frames")
        val frames = LinkedHashMap<String, List<String>>()
        when (framesNode) {
            is JSONArray -> frames[PetMood.Idle.packKey] = parseFrameList(framesNode)
            is JSONObject -> {
                val keys = framesNode.keys()
                while (keys.hasNext()) {
                    val rawKey = keys.next()
                    val key = STATE_ALIASES[rawKey.lowercase()]
                        ?: throw PetImportException(
                            "frames 里有不认识的状态：$rawKey" +
                                "（可用 idle/thinking/tool/done/failed/tap）",
                        )
                    val list = framesNode.optJSONArray(rawKey)
                        ?: throw PetImportException("frames.$rawKey 要是帧文件名数组")
                    frames[key] = parseFrameList(list)
                }
            }
            else -> throw PetImportException("pack.json 的 frames 格式不对")
        }
        if (frames.isEmpty()) throw PetImportException("pack.json 的 frames 是空的")
        return ParsedPack(name = name, fps = fps, frames = frames)
    }

    private fun parseFrameList(array: JSONArray): List<String> {
        if (array.length() == 0 || array.length() > MAX_FRAMES_PER_STATE) {
            throw PetImportException("每个状态的帧数要在 1~$MAX_FRAMES_PER_STATE 之间")
        }
        return List(array.length()) { index ->
            val frame = array.optString(index).trim()
            validateEntryName(frame)
            if (!frame.lowercase().endsWith(".png")) {
                throw PetImportException("帧文件必须是 PNG：$frame")
            }
            frame
        }
    }

    private fun validateEntryName(name: String) {
        if (name.isBlank() || name.length > 200) throw PetImportException("非法文件名：$name")
        if (name.startsWith("/") || name.contains('\\') || name.contains(':')) {
            throw PetImportException("非法路径：$name")
        }
        if (name.split('/').any { it == ".." || it == "." || it.isEmpty() }) {
            // 目录条目以 / 结尾时末段为空，单独放行。
            if (!(name.endsWith("/") && name.dropLast(1).split('/').none {
                    it == ".." || it == "." || it.isEmpty()
                })
            ) {
                throw PetImportException("非法路径：$name")
            }
        }
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun hasPngMagic(bytes: ByteArray): Boolean =
        bytes.size > 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()

    companion object {
        const val IMPORTED_PREFIX = "imported:"
        private const val PACK_JSON = "pack.json"
        private const val MAX_ENTRIES = 200
        private const val MAX_FRAMES_PER_STATE = 60
        private const val MAX_PACK_JSON_BYTES = 64 * 1024
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 10L * 1024 * 1024
        private val STATE_ALIASES = mapOf(
            "idle" to "idle",
            "thinking" to "thinking",
            "tool" to "tool",
            "working" to "tool",
            "done" to "done",
            "success" to "done",
            "failed" to "failed",
            "error" to "failed",
            "tap" to "tap",
            "click" to "tap",
        )
    }
}
