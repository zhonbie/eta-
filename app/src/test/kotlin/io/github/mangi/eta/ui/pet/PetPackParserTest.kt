package io.github.mangi.eta.ui.pet

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PetPackParserTest {
    @Test fun `legacy packages retain aliases and default timing`() {
        val parsed = PetPackParser.parse("""{"name":"旧宠物","fps":8,"frames":{"idle":["a.png"],"tool":["b.png"],"success":["a.png"]}}""",
            mapOf("a.png" to (2 to 2), "b.png" to (2 to 2)))
        assertEquals(listOf("working"), parsed.states["working"])
        assertEquals(listOf("attention"), parsed.states["attention"])
        assertEquals(125, parsed.animations.getValue("working").frames.single().durationMs)
    }

    @Test fun `atlas preserves frame durations anchor reactions and concurrency tiers`() {
        val parsed = PetPackParser.parse(atlas(), mapOf("sheet.webp" to (40 to 20)))
        assertEquals(listOf(60, 240), parsed.animations.getValue("typing").frames.map { it.durationMs })
        assertEquals(20, parsed.animations.getValue("typing").frames[1].x)
        assertEquals(12f, parsed.anchorX)
        assertEquals(18f, parsed.baseline)
        val pet = ImportedPet("imported:a", parsed.name, parsed.fps, emptyMap(), File("."), parsed.animations, parsed.states, parsed.tiers,
            reactions = parsed.reactions)
        assertEquals("typing", pet.animationFor(PetMood.Tool, tier = 3)?.name)
        assertEquals("idle", pet.animationFor(PetMood.Tap)?.name)
        assertEquals("typing", pet.animationFor(PetMood.Idle, animationName = "typing")?.name)
    }

    @Test fun `schema one playback uses weighted idles bonuses roam and wake duration`() {
        val manifest = JSONObject(atlas()).apply {
            put("idlePool", JSONObject("""{"everyMs":{"min":900,"mean":900,"max":900},
                "anims":[{"anim":"idle","weight":0},{"anim":"typing","weight":2,"ms":400}]}"""))
            put("bonus", JSONObject("""{"attention":{"anims":["typing"],"chance":1}}"""))
            put("roam", JSONObject("""{"anim":"typing","faces":"front"}"""))
            put("timings", JSONObject("""{"wakeMs":1480}"""))
        }
        val parsed = PetPackParser.parse(manifest.toString())
        val pet = ImportedPet("imported:test", parsed.name, parsed.fps, emptyMap(), File("."),
            parsed.animations, parsed.states, playback = parsed.playback)
        val random = kotlin.random.Random(5)
        assertEquals(PetIdleAction("typing", 400, 2.0), pet.nextIdle(random))
        assertEquals(900L, pet.playback.idleInterval.next(random))
        assertEquals("typing", pet.bonusFor(PetMood.Done, random))
        assertNull(pet.bonusFor(PetMood.Idle, random))
        assertEquals("typing", pet.playback.roamAnimation)
        assertEquals(1480L, pet.wakeDuration())
    }

    @Test fun `removed builtin selections migrate while user pets and new Baize stay selected`() {
        assertEquals(PET_ID_BAILONG, migratePetId("builtin:nanan"))
        assertEquals(PET_ID_BAILONG, migratePetId("builtin:motuan"))
        assertEquals(PET_ID_BAIZE, migratePetId(PET_ID_BAIZE))
        assertEquals("imported:pet", migratePetId("imported:pet"))
        assertEquals(PET_ID_NONE, migratePetId(PET_ID_NONE))
    }

    @Test fun `atlas rejects missing images invalid references and crop overflow`() {
        rejects { PetPackParser.parse(atlas(), emptyMap()) }
        rejects { PetPackParser.parse(atlas(), mapOf("sheet.webp" to (20 to 20))) }
        val missing = JSONObject(atlas()).apply { getJSONObject("states").put("idle", org.json.JSONArray().put("absent")) }
        rejects { PetPackParser.parse(missing.toString()) }
        val invalidTime = JSONObject(atlas()).apply { getJSONObject("animations").getJSONObject("typing").getJSONArray("frames").getJSONObject(0).put("ms", -1) }
        rejects { PetPackParser.parse(invalidTime.toString()) }
    }

    @Test fun `codex v1 supports custom animation and v2 enforces fixed grid`() {
        val json = """{"displayName":"小伙伴","animations":{"running":{"fps":10,"loop":false,"fallback":"idle","frames":[56,57]}}}"""
        val converted = CodexPetPackConverter.convert(json, mapOf("spritesheet.webp" to (1536 to 1872)))
        val parsed = PetPackParser.parse(converted.toString(), mapOf("spritesheet.webp" to (1536 to 1872)))
        assertEquals("小伙伴", parsed.name)
        assertEquals(100, parsed.animations.getValue("running").frames.first().durationMs)
        assertFalse(parsed.animations.getValue("running").loop)
        assertNotNull(parsed.animations[parsed.states.getValue("sleeping").single()])
        rejects { CodexPetPackConverter.convert("""{"spriteVersionNumber":2,"animations":{"idle":{"frames":[0]}}}""", mapOf("spritesheet.webp" to (1536 to 2288))) }
        rejects { CodexPetPackConverter.convert("{}", mapOf("spritesheet.webp" to (10 to 10))) }
    }

    @Test fun `archive rejects traversal case and unicode aliases before extraction`() {
        for (path in listOf("../pack.json", "/pack.json", "a/../pack.json", "a\\pack.json", "C:pack.json", "a//pack.json")) {
            rejects { PetArchiveReader.read(zip(path to "{}".toByteArray()).inputStream()) }
        }
        rejects { PetArchiveReader.read(zip("PACK.json" to byteArrayOf(), "pack.json" to byteArrayOf()).inputStream()) }
        rejects { PetArchiveReader.read(zip("é.txt" to byteArrayOf(), "e\u0301.txt" to byteArrayOf()).inputStream()) }
        rejects { PetArchiveReader.read(zip("run.sh" to "echo bad".toByteArray()).inputStream()) }
    }

    @Test fun `archive bounds manifest size and preserves attribution`() {
        rejects { PetArchiveReader.read(zip("pack.json" to ByteArray(PetArchiveReader.MAX_MANIFEST_BYTES + 1)).inputStream()) }
        val files = PetArchiveReader.read(zip("pack.json" to "{}".toByteArray(), "LICENSE" to "author license".toByteArray()).inputStream())
        assertEquals("author license", files.getValue("LICENSE").toString(Charsets.UTF_8))
    }

    private fun atlas() = """{
      "schema":1,"name":"测试","canvas":{"w":24,"h":20},"anchor":{"x":12,"baseline":18},
      "animations":{
        "idle":{"sheet":"sheet.webp","frameW":20,"frameH":20,"cols":2,"frames":[{"i":0,"ms":1000}]},
        "typing":{"sheet":"sheet.webp","frameW":20,"frameH":20,"cols":2,"box":{"x":2,"y":1,"w":20,"h":19},"frames":[{"i":0,"ms":60},{"i":1,"ms":240}]}
      },"states":{"idle":["idle"],"working":["idle"]},"tiers":{"working":[{"min":2,"anim":"typing"}]},"reactions":{"tapLeft":"idle"}
    }"""

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip -> entries.forEach { (name, data) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
        } }
        return output.toByteArray()
    }

    private fun rejects(block: () -> Unit) {
        try { block(); fail("Expected PetImportException") } catch (_: PetImportException) { }
    }
}
