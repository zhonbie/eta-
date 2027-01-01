package io.github.mangi.eta.ui.pet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PetWorkshopTest {
    private val client = PetWorkshopClient("https://pets.example.com", "zh-Hans")
    private val sha = "a".repeat(64)

    private fun entry(id: String = "sample", version: String = "1.0.0"): JSONObject = JSONObject()
        .put("kind", "pet").put("id", id).put("version", version)
        .put("title", JSONObject().put("en", "Sample").put("zh", "示例"))
        .put("author", "Maker").put("license", "CC0-1.0")
        .put("url", "/market/workshop/pet/$id/$version/$sha.zip")
        .put("sha256", sha).put("size", 1234).put("blockedVersions", JSONArray())

    private fun catalog(entries: List<JSONObject>, large: List<JSONObject> = emptyList(), withdrawn: List<JSONObject> = emptyList()): String =
        JSONObject().put("schema", 1).put("entries", JSONArray(entries)).put("largeEntries", JSONArray(large))
            .put("withdrawn", JSONArray(withdrawn)).toString()

    @Test fun mergesLargeEntriesAndUsesLanguageFallback() {
        val result = client.decodeCatalog(catalog(listOf(entry()), listOf(entry("large").put("size", 30 * 1024 * 1024))))
        assertEquals(listOf("sample", "large"), result.map { it.id })
        assertEquals("示例", result.first().title)
    }

    @Test fun omitsWithdrawnAndBlockedVersions() {
        val blocked = entry("blocked").put("blockedVersions", JSONArray().put("1.0.0"))
        val withdrawal = JSONObject().put("kind", "pet").put("id", "sample").put("version", "1.0.0")
        assertTrue(client.decodeCatalog(catalog(listOf(entry(), blocked), withdrawn = listOf(withdrawal))).isEmpty())
    }

    @Test fun rejectsCatalogPathsThatCouldSendRequestsElsewhere() {
        listOf("https://elsewhere.example/archive.zip", "//elsewhere.example/archive.zip", "/market/../archive.zip")
            .forEach { path ->
                assertTrue(runCatching { client.decodeCatalog(catalog(listOf(entry().put("url", path)))) }.isFailure)
            }
    }

    @Test fun rejectsDuplicateEntriesAndOversizedArchives() {
        assertTrue(runCatching { client.decodeCatalog(catalog(listOf(entry()), listOf(entry()))) }.isFailure)
        assertTrue(runCatching { client.decodeCatalog(catalog(listOf(entry().put("size", 51L * 1024 * 1024)))) }.isFailure)
    }

    @Test fun bindsPreviewToArchiveAndPixelLimits() {
        val pSha = "b".repeat(64)
        val preview = JSONObject().put("path", "/market/workshop/pet/sample/1.0.0/$sha/preview/$pSha.png")
            .put("sha256", pSha).put("size", 100).put("width", 64).put("height", 64)
        assertEquals(64, client.decodeCatalog(catalog(listOf(entry().put("preview", preview)))).first().preview?.width)
        preview.put("width", 100000)
        assertTrue(runCatching { client.decodeCatalog(catalog(listOf(entry().put("preview", preview)))) }.isFailure)
    }

    @Test fun acceptsOnlyHttpsOriginsWithoutCredentialsOrPaths() {
        assertEquals("https://pets.example.com", PetWorkshopClient.normalizeOrigin(" https://pets.example.com/ "))
        listOf("http://pets.example.com", "https://secret@pets.example.com", "https://pets.example.com/path", "https://pets.example.com?key=x")
            .forEach { assertTrue(runCatching { PetWorkshopClient.normalizeOrigin(it) }.isFailure) }
    }
}
