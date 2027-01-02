package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolSceneTest {
    private fun chat(prompt: String) = AgentToolScene.isChatScene(
        prompt = prompt,
        hasImages = false,
        historyHasToolCalls = false,
        commanderOrTeaching = false,
        hasRemoteContext = false,
    )

    @Test
    fun plainChatAndKnowledgeQuestionsAreChatScene() {
        assertTrue(chat("你好"))
        assertTrue(chat("讲个笑话"))
        assertTrue(chat("什么是量子力学？"))
        assertTrue(chat("写一首关于秋天的诗"))
        assertTrue(chat("你觉得人生有什么意义"))
    }

    @Test
    fun taskSignalsStayFullCatalog() {
        assertFalse(chat("帮我打开微信"))
        assertFalse(chat("查一下明天的日程"))
        assertFalse(chat("修复这个 bug"))
        assertFalse(chat("看看 https://example.com 这个网页"))
        assertFalse(chat("在远程服务器上跑 codex"))
        // 未收尾工具历史、图片、远程上下文按任务处理。
        assertFalse(
            AgentToolScene.isChatScene("继续", false, true, false, false),
        )
        assertFalse(
            AgentToolScene.isChatScene("你好", true, false, false, false),
        )
        // 指挥官/教学是常开开关，不阻断闲聊裁剪（否则闲聊永远全量目录）。
        assertTrue(
            AgentToolScene.isChatScene("你好", false, false, true, false),
        )
        assertFalse(
            AgentToolScene.isChatScene("你好", false, false, false, true),
        )
    }

    @Test
    fun filterKeepsCoreAndLoadedGroupsOnly() {
        fun tool(name: String) = JSONObject()
            .put("type", "function")
            .put("function", JSONObject().put("name", name))
        val catalog = JSONArray()
            .put(tool("skills_list"))
            .put(tool("memory_get"))
            .put(tool("observe_screen"))
            .put(tool("terminal"))
            .put(tool("present_file"))
            .put(tool("web_search"))
            .put(tool("ssh_codex"))
            .put(tool("some_mcp_tool"))

        fun names(tools: JSONArray) = (0 until tools.length()).map {
            tools.getJSONObject(it).getJSONObject("function").getString("name")
        }.toSet()

        val core = names(AgentToolScene.filterCatalog(catalog, emptySet()))
        assertEquals(setOf("skills_list", "memory_get", "load_tools"), core)
        // get_current_context 在核心集：闲聊也能读时间/位置/模型名。
        assertTrue("get_current_context" in AgentToolScene.CORE_TOOL_NAMES)
        assertEquals(null, AgentToolScene.groupOf("get_current_context"))

        val withWeb = names(AgentToolScene.filterCatalog(catalog, setOf("web", "ssh")))
        assertTrue("web_search" in withWeb)
        assertTrue("ssh_codex" in withWeb)
        assertFalse("terminal" in withWeb)
        assertFalse("observe_screen" in withWeb)

        val files = names(AgentToolScene.filterCatalog(catalog, setOf("terminal")))
        assertTrue("present_file" in files)
        assertFalse("present_file" in names(AgentToolScene.filterCatalog(catalog, setOf("other"))))

        val all = names(AgentToolScene.filterCatalog(catalog, setOf("all")))
        assertTrue("some_mcp_tool" in all)
        assertTrue("terminal" in all)

        // 空目录（只查看档）不注入 load_tools。
        assertEquals(0, AgentToolScene.filterCatalog(JSONArray(), emptySet()).length())
    }

    @Test
    fun stickyChatSceneOnlyUpgradesWithinSession() {
        // 闲聊保持闲聊；任务信号升级全量后，同会话后续闲聊仍全量（前缀稳定）。
        assertTrue(AgentToolScene.stickyChatScene("sticky-a", true))
        assertTrue(AgentToolScene.stickyChatScene("sticky-a", true))
        assertFalse(AgentToolScene.stickyChatScene("sticky-a", false))
        assertFalse(AgentToolScene.stickyChatScene("sticky-a", true))
        // 新会话重新判定；空 sessionId 不粘。
        assertTrue(AgentToolScene.stickyChatScene("sticky-b", true))
        assertTrue(AgentToolScene.stickyChatScene("", true))
        assertFalse(AgentToolScene.stickyChatScene("", false))
    }

    @Test
    fun groupClassificationCoversKnownTools() {
        assertEquals("ssh", AgentToolScene.groupOf("ssh_exec"))
        assertEquals("ssh", AgentToolScene.groupOf("ssh_codex"))
        assertEquals("github", AgentToolScene.groupOf("github_read_file"))
        assertEquals("terminal", AgentToolScene.groupOf("read_file"))
        assertEquals("device", AgentToolScene.groupOf("observe_screen"))
        assertEquals("device", AgentToolScene.groupOf("search_contacts"))
        assertEquals("other", AgentToolScene.groupOf("some_mcp_tool"))
        assertEquals(null, AgentToolScene.groupOf("skills_read"))
    }
}
