/* Adapted from DSH Go codex_pet_converter.dart, revision 89e66cfa3ea76d04e7e6995f0e6804e3b9d70a02.
 * GNU Affero General Public License v3.0. Third-party sprites are supplied by the user.
 */
package io.github.mangi.eta.ui.pet

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Convert the public Codex CLI v1 and Work Pets fixed-v2 metadata into schema 1. */
internal object CodexPetPackConverter {
    fun convert(text: String, sizes: Map<String, Pair<Int, Int>>): JSONObject {
        val root = try { JSONObject(text) } catch (_: Exception) { fail("pet.json 不是有效 JSON") }
        val version = integer(root, "spriteVersionNumber", 1, 1..2)
        val sheet = if (root.has("spritesheetPath")) {
            val value = root.opt("spritesheetPath") as? String ?: fail("spritesheetPath 必须是文本")
            value.takeIf { it.isNotBlank() } ?: "spritesheet.webp"
        } else "spritesheet.webp"
        PetArchiveReader.validatePath(sheet)
        if (sheet.contains('/') || !PetArchiveReader.isImage(sheet)) fail("Codex 宠物图集文件名无效")
        val atlasHeight = if (version == 1) 1872 else 2288
        if (sizes[sheet] != 1536 to atlasHeight) fail("Codex 图集尺寸应为 1536×$atlasHeight")
        val grid = root.optJSONObject("frame")
        if (root.has("frame") && grid == null) fail("Codex frame 格式错误")
        val width = grid?.let { integer(it, "width", null, 1..4096) } ?: 192
        val height = grid?.let { integer(it, "height", null, 1..4096) } ?: 208
        val cols = grid?.let { integer(it, "columns", null, 1..256) } ?: 8
        val rows = grid?.let { integer(it, "rows", null, 1..256) } ?: if (version == 1) 9 else 11
        if (width * cols != 1536 || height * rows != atlasHeight || cols * rows > 256 ||
            version == 2 && (width != 192 || height != 208 || cols != 8 || rows != 11)
        ) fail("Codex 图集网格无效")
        val tracks = linkedMapOf<String, Pair<List<Pair<Int, Int>>, Boolean>>()
        fun row(name: String, row: Int, count: Int, ms: Int, last: Int) {
            tracks[name] = List(count) { i -> row * 8 + i to if (i == count - 1) last else ms } to true
        }
        tracks["idle"] = listOf(0 to 1680, 1 to 660, 2 to 660, 3 to 840, 4 to 840, 5 to 1920) to true
        row("running-right", 1, 8, 120, 220)
        row("running-left", 2, 8, 120, 220)
        row("waving", 3, 4, 140, 280)
        row("jumping", 4, 5, 140, 280)
        row("failed", 5, 8, 140, 240)
        row("waiting", 6, 6, 150, 260)
        row("running", 7, 6, 120, 220)
        row("review", 8, 6, 150, 280)
        mapOf("move_right" to "running-right", "move_left" to "running-left", "wave" to "waving", "bounce" to "jumping", "sad" to "failed")
            .forEach { (alias, original) -> tracks[alias] = tracks.getValue(original) }
        if (root.has("animations") && root.optJSONObject("animations") == null) fail("Codex animations 格式错误")
        root.optJSONObject("animations")?.let { overrides ->
            if (version == 2 && overrides.length() > 0) fail("固定 v2 图集不支持自定义动画")
            val knownNames = tracks.keys + overrides.keys().asSequence().toSet()
            overrides.keys().forEach { name ->
                val value = overrides.optJSONObject(name) ?: fail("Codex 动画 $name 格式错误")
                val frames = value.optJSONArray("frames") ?: fail("Codex 动画缺少 frames")
                if (frames.length() !in 1..1024) fail("Codex 动画帧数超限")
                val fps = if (value.has("fps")) (value.opt("fps") as? Number)?.toDouble() ?: fail("fps 格式错误") else 8.0
                if (!fps.isFinite() || fps <= 0 || fps > 60 || 1000.0 / fps > 60000) fail("fps 超出范围")
                val loop = if (value.has("loop")) value.opt("loop") as? Boolean ?: fail("loop 格式错误") else true
                val fallback = value.optString("fallback", "")
                if (fallback.isNotEmpty() && (fallback !in knownNames || !loop && fallback != "idle")) fail("不支持的 Codex fallback")
                tracks[name] = List(frames.length()) { i ->
                    val raw = frames.opt(i) as? Number ?: fail("Codex 帧编号无效")
                    val number = raw.toDouble()
                    if (number % 1 != 0.0 || number < 0 || number >= cols * rows) fail("Codex 帧编号超出图集")
                    number.toInt() to (1000.0 / fps).roundToInt().coerceAtLeast(1)
                } to loop
            }
        }
        val animations = JSONObject()
        tracks.forEach { (name, track) ->
            if (track.first.any { it.first >= cols * rows }) fail("Codex 动画超出图集")
            animations.put(name, JSONObject().put("sheet", sheet).put("frameW", width).put("frameH", height).put("cols", cols)
                .put("box", JSONObject().put("x", 0).put("y", 0).put("w", width).put("h", height))
                .put("loop", track.second).put("frames", JSONArray(track.first.map { (index, ms) -> JSONObject().put("i", index).put("ms", ms) })))
        }
        var sleep = "baize-sleep"
        while (animations.has(sleep)) sleep += "-"
        animations.put(sleep, JSONObject().put("sheet", sheet).put("frameW", width).put("frameH", height).put("cols", cols)
            .put("loop", true).put("frames", JSONArray().put(JSONObject().put("i", tracks.getValue("idle").first.first().first).put("ms", 1000))))
        val states = JSONObject()
        mapOf("idle" to "idle", "thinking" to "waiting", "working" to "running", "juggling" to "running", "notification" to "waiting",
            "attention" to "review", "error" to "failed", "sweeping" to "running", "carrying" to "running", "sleeping" to sleep,
            "waking" to "jumping", "docked" to "idle").forEach { (state, name) -> states.put(state, JSONArray().put(name)) }
        return JSONObject().put("schema", 1).put("id", root.optString("id", "codex-pet"))
            .put("name", root.optString("displayName", root.optString("name", root.optString("id", "Codex Pet"))).ifBlank { "Codex Pet" })
            .put("pixelArt", false).put("scale", 1)
            .put("canvas", JSONObject().put("w", width).put("h", height))
            .put("anchor", JSONObject().put("x", width / 2.0).put("baseline", height))
            .put("animations", animations).put("states", states)
            .put("reactions", JSONObject().put("tapLeft", "waving").put("tapRight", "waving").put("tickle", "jumping").put("drag", "running-right"))
            .put("codexImport", JSONObject().put("spriteVersionNumber", version).put("sourceSheet", sheet)
                .put("warnings", JSONArray(listOf("状态循环由白泽控制", "休眠使用首张待机帧"))))
            .also { result -> listOf("author", "license", "source", "description").forEach { key ->
                if (root.opt(key) is String) result.put(key, root.getString(key))
            } }
    }

    private fun integer(obj: JSONObject, key: String, default: Int?, range: IntRange) = PetPackParser.integer(obj, key, default, range)
    private fun fail(message: String): Nothing = throw PetImportException(message)
}
