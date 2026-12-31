package io.github.mangi.eta.agent.terminal

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodingAcpModelsTest {
    @Test
    fun readsGroupedOptionsAndUsesTheConfiguredModelId() {
        val state = JSONObject("""
            {"configOptions":[{"type":"select","category":"model","id":"model-name","currentValue":"first",
            "options":[{"value":"first","name":"First"},{"group":"More","options":[
            {"value":"second","name":"Second"},{"value":"first","name":"Duplicate"}]}]}]}
        """.trimIndent())
        val models = checkNotNull(acpModelSelection(state))
        assertEquals(listOf(CodingAcpModel("first", "First"), CodingAcpModel("second", "Second")), models.options)
        assertEquals("first", models.current)
        assertEquals("session/set_config_option", models.method())
        assertEquals("model-name", models.parameters("s", "second").getString("configId"))
        assertEquals("second", models.parameters("s", "second").getString("value"))
    }

    @Test
    fun readsLegacyModelsAndUsesTheLegacyMethod() {
        val state = JSONObject("""
            {"models":{"currentModelId":"first","availableModels":[{"modelId":"first","name":"First"}]}}
        """.trimIndent())
        val models = checkNotNull(acpModelSelection(state))
        assertEquals(listOf(CodingAcpModel("first", "First")), models.options)
        assertEquals("session/set_model", models.method())
        assertEquals("first", models.parameters("s", "first").getString("modelId"))
        assertNull(acpModelSelection(JSONObject()))
    }
}
