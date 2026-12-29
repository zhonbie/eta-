package io.github.mangi.eta.config

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPermissionModeTest {
    @Test
    fun resolveFallsBackToFullForMissingOrUnknownValues() {
        assertEquals(ChatPermissionMode.FULL, ChatPermissionMode.resolve(null))
        assertEquals(ChatPermissionMode.FULL, ChatPermissionMode.resolve("unknown"))
        assertEquals(ChatPermissionMode.READ_ONLY, ChatPermissionMode.resolve("read_only"))
        assertEquals(ChatPermissionMode.WORKSPACE, ChatPermissionMode.resolve("workspace"))
        assertEquals(ChatPermissionMode.FULL, ChatPermissionMode.resolve("full"))
    }

    @Test
    fun readOnlyDisablesEveryToolWithoutTouchingUserSwitches() {
        val prefs = preferences(mode = "read_only", disabledJson = """["web_search"]""")
        assertFalse(Prefs.isToolEnabled("read_file", prefs))
        assertFalse(Prefs.isToolEnabled("web_search", prefs))
        assertTrue(Prefs.ALL_TOOLS_DISABLED in Prefs.effectiveDisabledTools(prefs))
        // 用户逐项开关保持原样，切回完全访问即恢复。
        assertEquals(setOf("web_search"), Prefs.disabledTools(prefs))
    }

    @Test
    fun workspaceBlocksDeviceAndSystemActionsButKeepsWorkspaceTools() {
        val prefs = preferences(mode = "workspace", disabledJson = "[]")
        assertFalse(Prefs.isToolEnabled("tap", prefs))
        assertFalse(Prefs.isToolEnabled("set_setting", prefs))
        assertFalse(Prefs.isToolEnabled("launch_app", prefs))
        assertTrue(Prefs.isToolEnabled("read_file", prefs))
        assertTrue(Prefs.isToolEnabled("write_file", prefs))
        assertTrue(Prefs.isToolEnabled("web_search", prefs))
        assertTrue("tap" in Prefs.effectiveDisabledTools(prefs))
    }

    @Test
    fun fullModeKeepsUpstreamToolSwitchBehavior() {
        val prefs = preferences(mode = null, disabledJson = """["web_search"]""")
        assertEquals(ChatPermissionMode.FULL, Prefs.chatPermissionMode(prefs))
        assertFalse(Prefs.isToolEnabled("web_search", prefs))
        assertTrue(Prefs.isToolEnabled("tap", prefs))
        assertEquals(setOf("web_search"), Prefs.effectiveDisabledTools(prefs))
    }

    private fun preferences(mode: String?, disabledJson: String): SharedPreferences =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { proxy, method, arguments ->
            when (method.name) {
                "getString" -> when (arguments?.get(0) as String) {
                    Prefs.Keys.AGENT_CHAT_PERMISSION_MODE -> mode ?: arguments[1]
                    Prefs.Keys.AGENT_DISABLED_TOOLS_JSON -> disabledJson
                    else -> arguments[1]
                }
                "equals" -> proxy === arguments?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "ChatPermissionModePreferences"
                else -> error("Unexpected SharedPreferences method: ${method.name}")
            }
        } as SharedPreferences
}
