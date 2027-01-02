package io.github.mangi.eta.ui.pet

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlin.random.Random

/** 宠物动作状态：对话界面按运行状态切换，导入包用同名键映射序列帧。 */
internal enum class PetMood(val packKey: String) {
    Idle("idle"),
    Thinking("thinking"),
    Tool("tool"),
    Done("done"),
    Failed("failed"),
    Tap("tap"),
    Juggling("juggling"),
    Sweeping("sweeping"),
    Notification("notification"),
    Carrying("carrying"),
    Sleeping("sleeping"),
    Waking("waking"),
    Docked("docked"),
    ;

    val stateKey: String get() = when (this) {
        Tool -> "working"
        Done -> "attention"
        Failed -> "error"
        else -> packKey
    }

    /** 旧版自绘素材可继续使用六种基础动作。 */
    val basicMood: PetMood get() = when (this) {
        Juggling, Sweeping, Carrying -> Tool
        Notification -> Thinking
        Waking -> Tap
        Sleeping, Docked -> Idle
        else -> this
    }
}

internal enum class PetSizeMode { Small, Standard, Large, Custom }

internal data class PetSettings(
    val selectedId: String = PET_ID_BAILONG,
    val sizeMode: PetSizeMode = PetSizeMode.Standard,
    val customSizeDp: Int = 84,
    val quietMode: Boolean = false,
    val hiddenUntil: Long = 0L,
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
internal const val PET_ID_BAIZE = "builtin:baize"
internal const val PET_MIN_SIZE_DP = 42
internal const val PET_MAX_SIZE_DP = 252

internal val BUILTIN_PET_IDS = listOf(PET_ID_BAILONG, PET_ID_BAIZE)

internal fun migratePetId(id: String): String = when (id) {
    "builtin:nanan", "builtin:motuan" -> PET_ID_BAILONG
    else -> id
}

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
            selectedId = migratePetId(prefs.getString("selected_id", PET_ID_BAILONG) ?: PET_ID_BAILONG),
            sizeMode = runCatching {
                PetSizeMode.valueOf(prefs.getString("size_mode", null) ?: "")
            }.getOrDefault(PetSizeMode.Standard),
            customSizeDp = prefs.getInt("custom_size_dp", 84)
                .coerceIn(PET_MIN_SIZE_DP, PET_MAX_SIZE_DP),
            quietMode = prefs.getBoolean("quiet_mode", false),
            hiddenUntil = prefs.getLong("hidden_until", 0L),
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
            .putLong("hidden_until", next.hiddenUntil)
            .putFloat("frac_x", next.fracX)
            .putFloat("frac_y", next.fracY)
            .apply()
    }
}

/** 一帧可引用完整图片，或引用图集中的裁剪矩形。 */
internal data class PetSpriteFrame(
    val sheet: String,
    val durationMs: Int,
    val x: Int = 0,
    val y: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
)

internal data class PetArtBox(val x: Float, val y: Float, val width: Float, val height: Float)

internal data class PetAnimation(
    val name: String,
    val frames: List<PetSpriteFrame>,
    val loop: Boolean = true,
    val box: PetArtBox? = null,
) {
    val durationMs: Long get() = frames.sumOf { it.durationMs.toLong() }
}

internal data class PetTier(val min: Int, val animation: String)

internal data class PetIdleAction(val animation: String, val durationMs: Int?, val weight: Double = 1.0)

internal data class PetBonus(val animations: List<String>, val chance: Double)

internal data class PetIdleInterval(val min: Int = 45_000, val mean: Int = 120_000, val max: Int = 300_000) {
    fun next(random: Random): Long {
        // Triangular distribution with the manifest's preferred interval as the mode.
        val span = (max - min).toDouble()
        if (span == 0.0) return min.toLong()
        val u = random.nextDouble()
        val mode = (mean - min) / span
        return if (u < mode) (min + kotlin.math.sqrt(u * span * (mean - min))).toLong()
        else (max - kotlin.math.sqrt((1 - u) * span * (max - mean))).toLong()
    }
}

internal data class PetPlaybackOptions(
    val idlePool: List<PetIdleAction> = emptyList(),
    val idleInterval: PetIdleInterval = PetIdleInterval(),
    val bonus: Map<String, PetBonus> = emptyMap(),
    val roamAnimation: String? = null,
    val wakeMs: Int? = null,
)

/** 已导入的旧版序列帧、DSH 图集和 Codex Pet 均使用同一个播放器。 */
internal data class ImportedPet(
    val id: String,
    val name: String,
    val fps: Int,
    val frames: Map<String, List<String>>,
    val dir: File,
    val animations: Map<String, PetAnimation> = emptyMap(),
    val states: Map<String, List<String>> = emptyMap(),
    val tiers: Map<String, List<PetTier>> = emptyMap(),
    val canvasWidth: Float = 0f,
    val canvasHeight: Float = 0f,
    val anchorX: Float = 0f,
    val baseline: Float = 0f,
    val pixelArt: Boolean = true,
    val author: String? = null,
    val license: String? = null,
    val source: String? = null,
    val sleepAfterMs: Long = 60_000L,
    val playMs: Map<String, Int> = emptyMap(),
    val minDisplayMs: Map<String, Int> = emptyMap(),
    val autoReturnMs: Map<String, Int> = emptyMap(),
    val reactions: Map<String, List<String>> = emptyMap(),
    val playback: PetPlaybackOptions = PetPlaybackOptions(),
    val assetRoot: String? = null,
) {
    val animationNames: List<String> get() = animations.keys.toList()

    fun animationFor(mood: PetMood, animationName: String? = null, tier: Int = 0): PetAnimation? {
        animationName?.let { animations[it]?.let { animation -> return animation } }
        val state = mood.stateKey
        val tierName = tiers[state]?.firstOrNull { tier >= it.min }?.animation
        val name = tierName ?: if (mood == PetMood.Tap) {
            reactions["tapLeft"]?.firstOrNull() ?: reactions["tapRight"]?.firstOrNull()
                ?: states[state]?.firstOrNull()
        } else {
            states[state]?.firstOrNull()
        }
        return animations[name] ?: animations[states[mood.basicMood.stateKey]?.firstOrNull()]
            ?: animations[states["idle"]?.firstOrNull()] ?: animations.values.firstOrNull()
    }

    fun reaction(key: String, random: Random = Random.Default): PetAnimation? =
        animations[reactions[key]?.randomOrNull(random)]

    fun nextIdle(random: Random = Random.Default): PetIdleAction? {
        val actions = playback.idlePool.ifEmpty {
            states["idle"].orEmpty().drop(1).map { name ->
                PetIdleAction(name, (playMs[name]?.toLong() ?: (animations.getValue(name).durationMs * 2))
                    .coerceAtMost(60_000).toInt())
            }
        }
        val weight = actions.sumOf { it.weight }
        if (weight <= 0.0) return null
        var draw = random.nextDouble() * weight
        return actions.firstOrNull { action ->
            draw -= action.weight
            draw < 0.0
        }
    }

    fun bonusFor(mood: PetMood, random: Random = Random.Default): String? {
        if (mood == PetMood.Idle) return null
        val bonus = playback.bonus[mood.stateKey] ?: PetBonus(states[mood.stateKey].orEmpty().drop(1), 1.0 / 3.0)
        return if (bonus.animations.isNotEmpty() && random.nextDouble() < bonus.chance) {
            bonus.animations.random(random)
        } else null
    }

    fun actionDuration(animation: PetAnimation): Long =
        (playMs[animation.name]?.toLong() ?: animation.durationMs).coerceIn(1L, 60_000L)

    fun wakeDuration(): Long = playback.wakeMs?.toLong()
        ?: states["waking"]?.firstOrNull()?.let(animations::get)?.let(::actionDuration)
        ?: 1200L

    fun framesFor(mood: PetMood): List<File> {
        val names = animationFor(mood)?.frames?.map { it.sheet }
            ?: frames[mood.packKey] ?: frames[PetMood.Idle.packKey] ?: emptyList()
        return names.map { File(dir, it) }.filter { it.isFile }
    }
}

internal class PetImportException(message: String) : Exception(message)

/** 私有目录内原子保存并校验宠物包，保留旧包与已选中的 UUID。 */
internal class PetPackStore(context: Context) {
    private val app = context.applicationContext
    private val rootDir = File(app.filesDir, "pets")

    @Synchronized
    fun list(): List<ImportedPet> = rootDir.listFiles()?.filter {
        it.isDirectory && !it.name.startsWith(".")
    }?.mapNotNull { runCatching { readPack(it) }.getOrNull() }?.sortedBy { it.name } ?: emptyList()

    fun get(id: String): ImportedPet? {
        if (id == PET_ID_BAIZE) {
            val root = "pets/baize"
            return runCatching {
                val text = app.assets.open("$root/pack.json").bufferedReader().use { it.readText() }
                PetPackParser.parse(text).toImported(rootDir, id, root)
            }.getOrNull()
        }
        if (!id.startsWith(IMPORTED_PREFIX)) return null
        val name = id.removePrefix(IMPORTED_PREFIX)
        if (!name.matches(Regex("[A-Za-z0-9_-]{1,100}"))) return null
        val dir = File(rootDir, name)
        if (!dir.isDirectory) return null
        return runCatching { readPack(dir) }.getOrNull()
    }

    @Synchronized
    fun delete(id: String): Boolean =
        id.startsWith(IMPORTED_PREFIX) && (get(id)?.dir?.deleteRecursively() ?: false)

    @Synchronized
    fun importZip(input: InputStream): ImportedPet {
        val entries = PetArchiveReader.read(input)
        val manifests = entries.keys.filter { it == "pack.json" || it.endsWith("/pack.json") }
        val codex = entries.keys.filter { it == "pet.json" || it.endsWith("/pet.json") }
        val manifest = when {
            manifests.size == 1 -> manifests.single()
            manifests.isEmpty() && codex.size == 1 -> codex.single()
            else -> throw PetImportException("宠物包须包含唯一的 pack.json 或 pet.json")
        }
        val prefix = manifest.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        if (prefix.count { it == '/' } > 1) throw PetImportException("宠物包请放在 ZIP 根目录或一层文件夹内")
        val files = entries.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }.toMutableMap()
        val manifestText = files[manifest.removePrefix(prefix)]!!.toString(Charsets.UTF_8)
        val sizes = files.filterKeys { PetArchiveReader.isImage(it) }.mapValues { (name, bytes) ->
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 1..16384 || bounds.outHeight !in 1..16384 ||
                bounds.outWidth.toLong() * bounds.outHeight > MAX_IMAGE_PIXELS
            ) throw PetImportException("图片尺寸不受支持或解码后过大：$name")
            bounds.outWidth to bounds.outHeight
        }
        val text = if (manifest.endsWith("pet.json")) {
            CodexPetPackConverter.convert(manifestText, sizes).toString(2)
        } else manifestText
        files["pack.json"] = text.toByteArray(Charsets.UTF_8)
        val parsed = PetPackParser.parse(text, sizes)
        val keep = parsed.animations.values.flatMap { it.frames.map(PetSpriteFrame::sheet) }.toSet() +
            setOf("pack.json", "pet.json") + files.keys.filter {
                val lower = it.lowercase(java.util.Locale.ROOT)
                lower.endsWith(".txt") || lower.endsWith(".md") || lower.substringAfterLast('/').startsWith("license")
            }
        rootDir.mkdirs()
        val dirName = UUID.randomUUID().toString().replace("-", "")
        val staging = File(rootDir, ".tmp-$dirName")
        val finalDir = File(rootDir, dirName)
        try {
            staging.mkdirs()
            files.filterKeys { it in keep }.forEach { (name, bytes) ->
                val target = File(staging, name)
                if (!target.canonicalPath.startsWith(staging.canonicalPath + File.separator)) {
                    throw PetImportException("非法路径：$name")
                }
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
            }
            if (!staging.renameTo(finalDir)) throw PetImportException("保存宠物包失败，请重试")
            return parsed.toImported(finalDir)
        } catch (failure: Exception) {
            staging.deleteRecursively()
            finalDir.deleteRecursively()
            throw failure
        }
    }

    /** 导出本机已导入包，包含原始许可和来源信息。调用方管理输出流。 */
    fun exportZip(id: String, output: java.io.OutputStream) {
        val pet = get(id)?.takeIf { it.assetRoot == null } ?: throw PetImportException("找不到要导出的宠物")
        java.util.zip.ZipOutputStream(output).use { zip ->
            pet.dir.walkTopDown().filter { it.isFile }.sortedBy { it.relativeTo(pet.dir).path }.forEach { file ->
                val path = file.relativeTo(pet.dir).invariantSeparatorsPath
                PetArchiveReader.validatePath(path)
                zip.putNextEntry(java.util.zip.ZipEntry(path))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun readPack(dir: File): ImportedPet {
        val text = File(dir, "pack.json").takeIf { it.length() <= PetArchiveReader.MAX_MANIFEST_BYTES }
            ?.readText(Charsets.UTF_8) ?: throw PetImportException("宠物配置过大")
        return PetPackParser.parse(text).toImported(dir)
    }

    private fun ParsedPetPack.toImported(
        dir: File,
        id: String = IMPORTED_PREFIX + dir.name,
        assetRoot: String? = null,
    ): ImportedPet = ImportedPet(
        id = id, name = name, fps = fps, frames = legacyFrames, dir = dir,
        animations = animations, states = states, tiers = tiers,
        canvasWidth = canvasWidth, canvasHeight = canvasHeight, anchorX = anchorX, baseline = baseline,
        pixelArt = pixelArt, author = author, license = license, source = source,
        sleepAfterMs = sleepAfterMs, playMs = playMs, minDisplayMs = minDisplayMs,
        autoReturnMs = autoReturnMs, reactions = reactions, playback = playback, assetRoot = assetRoot,
    )

    companion object {
        const val IMPORTED_PREFIX = "imported:"
        private const val MAX_IMAGE_PIXELS = 16_777_216L
    }
}
