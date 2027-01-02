/* Adapted from DSH Go's schema-1 pet format and Codex pet importer.
 * Upstream ccch1mneyyy/dsh-Go, revision 89e66cfa3ea76d04e7e6995f0e6804e3b9d70a02.
 * Licensed under GNU Affero General Public License v3.0.
 */
package io.github.mangi.eta.ui.pet

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal data class ParsedPetPack(
    val name: String,
    val fps: Int,
    val animations: Map<String, PetAnimation>,
    val states: Map<String, List<String>>,
    val legacyFrames: Map<String, List<String>> = emptyMap(),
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
)

/** Pure JSON parser so archive validation and playback share the same interpretation. */
internal object PetPackParser {
    fun parse(text: String, imageSizes: Map<String, Pair<Int, Int>>? = null): ParsedPetPack {
        val root = try { JSONObject(text) } catch (_: Exception) {
            throw PetImportException("pack.json 不是有效的 JSON")
        }
        val name = root.optString("name").trim()
        if (name.isEmpty() || name.length > 100) fail("宠物名称要在 1~100 个字之间")
        return if (root.has("animations")) parseAtlas(root, name, imageSizes) else parseLegacy(root, name, imageSizes)
    }

    private fun parseLegacy(root: JSONObject, name: String, sizes: Map<String, Pair<Int, Int>>?): ParsedPetPack {
        val fps = integer(root, "fps", 8, 1..30)
        val value = root.opt("frames") ?: fail("pack.json 缺少 frames 或 animations")
        val states = linkedMapOf<String, List<String>>()
        val animations = linkedMapOf<String, PetAnimation>()
        val legacy = linkedMapOf<String, List<String>>()
        fun frames(key: String, array: JSONArray) {
            if (array.length() !in 1..240) fail("每个状态的帧数要在 1~240 之间")
            val names = List(array.length()) { i ->
                val file = array.opt(i) as? String ?: fail("帧必须是图片文件名")
                checkImage(file, sizes)
                file
            }
            val state = aliases[key.lowercase(Locale.ROOT)] ?: key
            legacy[key] = names
            states[state] = listOf(state)
            animations[state] = PetAnimation(state, names.map { PetSpriteFrame(it, 1000 / fps) })
        }
        when (value) {
            is JSONArray -> frames("idle", value)
            is JSONObject -> value.keys().forEach { key ->
                frames(key, value.optJSONArray(key) ?: fail("frames.$key 必须是数组"))
            }
            else -> fail("frames 必须是数组或对象")
        }
        if (states["idle"].isNullOrEmpty()) fail("宠物包至少需要 idle 待机动画")
        return ParsedPetPack(name, fps, animations, states, legacyFrames = legacy,
            author = optionalText(root, "author"), license = optionalText(root, "license"), source = optionalText(root, "source"))
    }

    private fun parseAtlas(root: JSONObject, name: String, sizes: Map<String, Pair<Int, Int>>?): ParsedPetPack {
        if (integer(root, "schema", 1, 1..1) != 1) fail("不支持的宠物包版本")
        val canvas = root.optJSONObject("canvas") ?: fail("宠物包缺少 canvas")
        val width = number(canvas, "w", null, 1f..4096f)
        val height = number(canvas, "h", null, 1f..4096f)
        val anchor = root.optJSONObject("anchor")
        val anchorX = if (anchor != null) number(anchor, "x", width / 2, -4096f..8192f) else width / 2
        val baseline = if (anchor != null) number(anchor, "baseline", height, -4096f..8192f) else height
        val node = root.optJSONObject("animations") ?: fail("animations 必须是对象")
        if (node.length() !in 1..128) fail("动画数量要在 1~128 之间")
        val animations = linkedMapOf<String, PetAnimation>()
        node.keys().forEach { key ->
            if (key.isBlank() || key.length > 100) fail("动画名称过长或为空")
            val value = node.optJSONObject(key) ?: fail("animations.$key 格式错误")
            val sheet = value.optString("sheet")
            checkImage(sheet, sizes)
            val fw = integer(value, "frameW", null, 1..4096)
            val fh = integer(value, "frameH", null, 1..4096)
            val cols = integer(value, "cols", null, 1..512)
            val array = value.optJSONArray("frames") ?: fail("动画 $key 缺少 frames")
            if (array.length() !in 1..1024) fail("动画 $key 的帧数超出限制")
            val frames = List(array.length()) { i ->
                val entry = array.opt(i)
                val index = when (entry) {
                    is JSONObject -> integer(entry, "i", null, 0..65535)
                    is Number -> entry.toInt().also { if (it !in 0..65535 || it.toDouble() != entry.toDouble()) fail("动画帧编号无效") }
                    else -> fail("动画帧格式无效")
                }
                val ms = if (entry is JSONObject) integer(entry, "ms", 100, 1..60000) else 100
                val x = (index % cols).toLong() * fw
                val y = (index / cols).toLong() * fh
                if (x + fw > 16384 || y + fh > 16384) fail("图集裁剪区域过大")
                sizes?.get(sheet)?.let { (sw, sh) ->
                    if (x + fw > sw || y + fh > sh) fail("动画 $key 引用了图集范围外的帧")
                }
                PetSpriteFrame(sheet, ms, x.toInt(), y.toInt(), fw, fh)
            }
            val box = value.optJSONObject("box")?.let {
                PetArtBox(number(it, "x", 0f, -4096f..8192f), number(it, "y", 0f, -4096f..8192f),
                    number(it, "w", null, 0.001f..8192f), number(it, "h", null, 0.001f..8192f))
            }
            animations[key] = PetAnimation(key, frames, boolean(value, "loop", true), box)
        }
        fun references(raw: Any?, where: String): List<String> {
            val names = when (raw) {
                is String -> listOf(raw)
                is JSONArray -> List(raw.length()) { raw.opt(it) as? String ?: fail("$where 动画名无效") }
                else -> fail("$where 必须是动画名或数组")
            }
            if (names.size > 128 || names.any { it !in animations }) fail("$where 引用了不存在的动画")
            return names
        }
        val statesNode = root.optJSONObject("states") ?: fail("宠物包缺少 states")
        val states = linkedMapOf<String, List<String>>()
        statesNode.keys().forEach { key -> states[key] = references(statesNode.opt(key), "states.$key") }
        if (states["idle"].isNullOrEmpty()) fail("宠物包至少需要 idle 待机动画")
        val tiers = linkedMapOf<String, List<PetTier>>()
        root.optJSONObject("tiers")?.let { obj -> obj.keys().forEach { key ->
            val values = obj.optJSONArray(key) ?: fail("tiers.$key 格式错误")
            if (values.length() > 32) fail("动画分档过多")
            tiers[key] = List(values.length()) { i ->
                val item = values.optJSONObject(i) ?: fail("动画分档格式错误")
                val animation = item.optString("anim")
                if (animation !in animations) fail("动画分档引用不存在的动作")
                PetTier(integer(item, "min", 1, 1..10000), animation)
            }.sortedByDescending { it.min }
        } }
        val reactions = linkedMapOf<String, List<String>>()
        root.optJSONObject("reactions")?.let { obj -> obj.keys().forEach { key ->
            reactions[key] = references(obj.opt(key), "reactions.$key")
        } }
        val timing = root.optJSONObject("timings")
        val pool = root.opt("idlePool")
        val poolObject = pool as? JSONObject
        val poolItems = (pool as? JSONArray) ?: poolObject?.optJSONArray("anims")
        val idleActions = List(minOf(poolItems?.length() ?: 0, 128)) { index ->
            val item = poolItems?.optJSONObject(index) ?: fail("idlePool 动画格式错误")
            val name = references(item.opt("anim"), "idlePool").singleOrNull()
                ?: fail("idlePool 的 anim 必须是一个动画名")
            PetIdleAction(
                animation = name,
                durationMs = if (item.has("ms")) integer(item, "ms", null, 0..3_600_000).takeIf { it > 0 } else null,
                weight = number(item, "weight", 1f, 0f..1000f).toDouble(),
            )
        }
        val interval = poolObject?.optJSONObject("everyMs")?.let { obj ->
            val min = integer(obj, "min", 45_000, 1..3_600_000)
            val max = integer(obj, "max", maxOf(min, 300_000), min..3_600_000)
            val mean = integer(obj, "mean", 120_000.coerceIn(min, max), min..max)
            PetIdleInterval(min, mean, max)
        } ?: PetIdleInterval()
        val bonus = root.optJSONObject("bonus")?.let { obj ->
            obj.keys().asSequence().associateWith { key ->
                val item = obj.optJSONObject(key) ?: fail("bonus.$key 格式错误")
                PetBonus(references(item.opt("anims"), "bonus.$key"), number(item, "chance", 0f, 0f..1f).toDouble())
            }
        }.orEmpty()
        val roam = root.optJSONObject("roam")?.opt("anim")?.takeUnless { it == JSONObject.NULL }
            ?.let { references(it, "roam.anim").singleOrNull() ?: fail("roam.anim 必须是一个动画名") }
            ?: states["roam"]?.firstOrNull()
        val playback = PetPlaybackOptions(
            idlePool = idleActions, idleInterval = interval, bonus = bonus, roamAnimation = roam,
            wakeMs = timing?.takeIf { it.has("wakeMs") }?.let { integer(it, "wakeMs", null, 1..60_000) },
        )
        fun durations(key: String): Map<String, Int> {
            val obj = timing?.optJSONObject(key) ?: return emptyMap()
            return obj.keys().asSequence().associateWith { integer(obj, it, null, 1..3_600_000) }
        }
        val sleep = root.optJSONObject("sleep")?.let { integer(it, "afterMs", 60000, 1000..86_400_000) } ?: 60000
        return ParsedPetPack(name, 8, animations, states, tiers = tiers,
            canvasWidth = width, canvasHeight = height, anchorX = anchorX, baseline = baseline,
            pixelArt = boolean(root, "pixelArt", true), author = optionalText(root, "author"),
            license = optionalText(root, "license"), source = optionalText(root, "source"),
            sleepAfterMs = sleep.toLong(), playMs = durations("playMs"), minDisplayMs = durations("minDisplay"),
            autoReturnMs = durations("autoReturn"), reactions = reactions, playback = playback)
    }

    private fun checkImage(name: String, sizes: Map<String, Pair<Int, Int>>?) {
        PetArchiveReader.validatePath(name)
        if (!PetArchiveReader.isImage(name)) fail("仅支持本地 PNG 或 WebP 图片：$name")
        if (sizes != null && name !in sizes) fail("宠物包引用的图片不存在：$name")
    }

    private fun optionalText(obj: JSONObject, key: String): String? = when (val value = obj.opt(key)) {
        null, JSONObject.NULL -> null
        is String -> value.take(4000)
        else -> fail("$key 必须是文本")
    }

    private fun boolean(obj: JSONObject, key: String, default: Boolean): Boolean =
        if (!obj.has(key)) default else obj.opt(key) as? Boolean ?: fail("$key 必须是布尔值")

    internal fun integer(obj: JSONObject, key: String, default: Int?, range: IntRange): Int {
        val raw = if (!obj.has(key) && default != null) default else obj.opt(key)
        val number = raw as? Number ?: fail("$key 必须是整数")
        val value = number.toDouble()
        if (!value.isFinite() || value % 1 != 0.0 || value < range.first || value > range.last) fail("$key 超出范围")
        return value.toInt()
    }

    private fun number(obj: JSONObject, key: String, default: Float?, range: ClosedFloatingPointRange<Float>): Float {
        val value = (if (!obj.has(key) && default != null) default else obj.opt(key)) as? Number ?: fail("$key 必须是数值")
        val result = value.toFloat()
        if (!result.isFinite() || result !in range) fail("$key 超出范围")
        return result
    }

    private val aliases = mapOf("tool" to "working", "done" to "attention", "success" to "attention",
        "failed" to "error", "click" to "tap")
    internal fun fail(message: String): Nothing = throw PetImportException(message)
}
