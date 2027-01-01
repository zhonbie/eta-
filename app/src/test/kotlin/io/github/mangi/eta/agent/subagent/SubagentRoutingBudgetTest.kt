package io.github.mangi.eta.agent.subagent

import io.github.mangi.eta.data.model.SubagentSettings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SubagentRoutingBudgetTest {
    private val first = SubagentRoute("a", "First", "shared", "local-a", listOf("low", "high"))
    private val second = SubagentRoute("b", "Second", "shared", "local-b", listOf("default"))
    private val routes = listOf(first, second)

    @Test
    fun routeSelectionUsesBothProviderAndModelAndValidatesEffort() {
        assertEquals(second, SubagentRoute.select(routes, route("b", "shared")))
        assertEquals(first, SubagentRoute.select(routes, route("a", "shared").put("reasoning_effort", "high")))
        assertThrows(IllegalArgumentException::class.java) {
            SubagentRoute.select(routes, route("b", "shared").put("reasoning_effort", "high"))
        }
        assertThrows(IllegalStateException::class.java) {
            SubagentRoute.select(routes, route("absent", "shared"))
        }
        assertThrows(IllegalStateException::class.java) {
            SubagentRoute.select(routes + first.copy(id = "duplicate"), route("a", "shared"))
        }
    }

    @Test
    fun incompleteOrIncompatibleOverridesAreRejected() {
        assertNull(SubagentRoute.select(routes, JSONObject().put("provider", "").put("model", "")))
        for (args in listOf(
            JSONObject().put("provider", "a"),
            JSONObject().put("model", "shared"),
            JSONObject().put("reasoning_effort", "high"),
            route("a", "shared").put("fork", true),
            route("a", "shared").put("resume", "worker"),
        )) {
            assertThrows(IllegalArgumentException::class.java) { SubagentRoute.select(routes, args) }
        }
    }

    @Test
    fun discoveryExposesOnlyAllowedRoutesAndTheirEfforts() {
        val providers = JSONObject(SubagentRoute.list(routes, JSONObject())).getJSONArray("providers")
        assertEquals(2, providers.length())
        val models = JSONObject(SubagentRoute.list(routes, JSONObject().put("provider", "b"))).getJSONArray("models")
        assertEquals(1, models.length())
        assertEquals("shared", models.getJSONObject(0).getString("model"))
        assertEquals("default", models.getJSONObject(0).getJSONArray("reasoning_efforts").getString(0))
        assertThrows(IllegalArgumentException::class.java) {
            SubagentRoute.list(routes, JSONObject().put("model", "shared"))
        }
    }

    @Test
    fun automaticBudgetsRemainWithinUserCeilingAndFixedModeIsStable() {
        val settings = SubagentSettings(maxSteps = 24)
        assertEquals(8, settings.stepBudget(1, false, "task"))
        assertEquals(24, settings.stepBudget(Int.MAX_VALUE, false, "task"))
        assertEquals(16, settings.stepBudget(16, false, "task"))
        assertEquals(12, settings.stepBudget(null, true, "查找配置"))
        assertEquals(24, settings.stepBudget(-1, false, "task"))
        assertEquals(24, settings.copy(autoSteps = false).stepBudget(8, true, "task"))
        assertEquals(8, settings.copy(maxSteps = 0).stepBudget(null, true, "task"))
        assertEquals(64, settings.copy(maxSteps = Int.MAX_VALUE).stepBudget(99, false, "task"))
        assertEquals(1, settings.copy(maxDepth = 0).effectiveMaxDepth)
        assertEquals(3, settings.copy(maxDepth = Int.MAX_VALUE).effectiveMaxDepth)
    }

    private fun route(provider: String, model: String) = JSONObject().put("provider", provider).put("model", model)
}
