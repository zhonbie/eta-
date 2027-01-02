package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.catalog.AgentFileToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentTerminalToolCatalog
import org.json.JSONArray
import org.json.JSONObject

/**
 * 工具目录场景裁剪：普通闲聊/知识问答只带一小套核心工具，省下整份目录
 * （几十个 schema）每轮的输入 token；任务类消息保持全量目录，行为与从前一致。
 *
 * 闲聊时模型若发现需要工具，调用核心集里的 `load_tools` 按分组加载，
 * 下一轮目录即扩到对应分组（只增不减，不破坏已发出的工具调用配对）。
 * 分组划分只按工具名归类，未知工具归 `other`，`all` 一次全开。
 */
internal object AgentToolScene {
    const val LOAD_TOOLS = "load_tools"

    /**
     * 闲聊核心集：当前上下文（时间/位置/模型名）、技能索引详情、记忆/历史读取与按需加载入口。
     * get_current_context 常驻，模型被问及所用模型时可直接读返回的 model 字段。
     */
    val CORE_TOOL_NAMES = setOf(
        LOAD_TOOLS,
        "get_current_context",
        "skills_list",
        "skills_read",
        "skills_read_resource",
        "memory_get",
        "mind_read",
        "conversation_history",
    )

    val GROUP_NAMES = listOf(
        "device", "terminal", "web", "browser", "ssh",
        "github", "memory", "skills", "subagent", "other", "all",
    )

    private val GUI_AND_DEVICE = setOf(
        "observe_screen", "launch_app", "present_to_user", "release_gui",
        "tap", "tap_area", "tap_element", "long_press", "long_press_element",
        "swipe", "scroll", "scroll_element", "type_text", "press_key",
        "wait", "wait_for_text", "wait_for_package", "app_functions",
        "open_uri", "open_system_panel",
    )

    private val TERMINAL_AND_FILES =
        AgentTerminalToolCatalog.names + AgentFileToolCatalog.names + setOf("read_image", "show_image")

    private val SUBAGENT = setOf(
        "subagent", "list_agents", "send_message", "wait_agent",
        "interrupt_agent", "list_subagent_models",
    )

    /** 工具名 -> 分组；核心集工具返回 null（任何场景都保留）。 */
    fun groupOf(toolName: String): String? = when {
        toolName in CORE_TOOL_NAMES -> null
        toolName.startsWith("ssh_") -> "ssh"
        toolName.startsWith("github_") -> "github"
        toolName.startsWith("skills_") -> "skills"
        toolName.startsWith("memory_") || toolName.startsWith("mind_") ||
            toolName.startsWith("character_memory") -> "memory"
        toolName == "web_search" || toolName == "fetch_url" -> "web"
        toolName == "browser_use" -> "browser"
        toolName in TERMINAL_AND_FILES -> "terminal"
        toolName in SUBAGENT -> "subagent"
        toolName in GUI_AND_DEVICE -> "device"
        // 设备/个人数据直达工具（日历、闹钟、便签、通知、搜索等）统一归 device。
        toolName.startsWith("get_") || toolName.startsWith("set_") ||
            toolName.startsWith("search_") || toolName.startsWith("read_") ||
            toolName.startsWith("list_") || toolName.startsWith("create_") ||
            toolName.startsWith("update_") || toolName.startsWith("delete_") ||
            toolName in setOf(
                "calendar", "alarm", "note", "personal_search", "personal_activity",
                "device_info", "device_status", "network_info", "inspect_app",
                "recent_notifications", "recent_app_activity", "app_usage_summary",
                "media_control", "set_timer", "set_volume", "set_setting",
                "set_device_state", "app_state_control",
            ) -> "device"
        else -> "other"
    }

    /**
     * 是否闲聊场景：保守判断，任一任务信号出现即按任务处理（全量工具）。
     * 只对明确的寒暄、闲聊、知识/观点/创作类消息裁剪；拿不准就全量，
     * 宁可多带工具也不让模型缺工具干瞪眼（何况还有 load_tools 兜底）。
     *
     * 指挥官/教学模式不阻断裁剪：它们是常开开关，若一票否决，闲聊永远
     * 带全量目录（实测「你好」输入 2.4 万、缓存 0）。闲聊时子智能体等
     * 分组可经 load_tools 按需加载，教学提示段照常注入，不受影响。
     * [commanderOrTeaching] 保留参数仅为调用方兼容，不再参与判断。
     */
    fun isChatScene(
        prompt: String,
        hasImages: Boolean,
        historyHasToolCalls: Boolean,
        commanderOrTeaching: Boolean,
        hasRemoteContext: Boolean,
    ): Boolean {
        if (hasImages || historyHasToolCalls || hasRemoteContext) {
            return false
        }
        val text = prompt.trim()
        if (text.isEmpty() || text.length > 600) return false
        val lower = text.lowercase()
        if (TASK_MARKERS.any { it in lower }) return false
        // 带路径/链接/代码块的消息多半是任务。
        if ("http://" in lower || "https://" in lower || "```" in text ||
            Regex("""[A-Za-z]:\\|/[\w.-]+/[\w.-]+""").containsMatchIn(text)
        ) {
            return false
        }
        return true
    }

    private val TASK_MARKERS = listOf(
        // 中文任务动词与对象
        "帮我", "打开", "关闭", "启动", "运行", "执行", "安装", "卸载", "下载",
        "上传", "删除", "修改", "修复", "调试", "编译", "构建", "部署", "提交",
        "推送", "拉取", "克隆", "搜索", "查找", "查询", "查一下", "搜一下",
        "看一下", "看看我", "检查", "检测", "截图", "拍照", "录音", "发送",
        "发给", "回复他", "打电话", "订", "买", "付款", "登录", "注册",
        "文件", "文件夹", "附件", "目录", "代码", "脚本", "终端", "命令", "仓库",
        "服务器", "远程", "主机", "手机", "屏幕", "应用", "软件", "设置里",
        "闹钟", "日历", "日程", "短信", "微信", "qq", "邮件", "通知", "相册",
        "照片", "图片", "视频", "网页", "网站", "链接", "浏览器", "技能",
        "记住", "记忆里", "之前说", "刚才", "今天的", "明天的", "现在几点",
        "天气", "位置", "定位", "电量", "流量", "热点", "蓝牙", "音量",
        "亮度", "剪贴板", "复制到", "粘贴", "提醒我", "定时", "计划任务",
        "子智能体", "派发", "并行", "ssh", "codex", "github", "git ",
        "apk", "gradle", "kotlin", "python", "bug", "报错", "崩溃", "闪退",
        // 英文任务词
        "open ", "run ", "execute", "install", "download", "delete", "fix ",
        "search", "check my", "send ", "file", "code", "terminal", "command",
    )

    /** load_tools 的 schema（核心集成员，闲聊场景唯一扩容入口）。 */
    fun loadToolsSchema(): JSONObject = JSONObject()
        .put("type", "function")
        .put(
            "function",
            JSONObject()
                .put("name", LOAD_TOOLS)
                .put(
                    "description",
                    "按需加载工具分组（当前为闲聊精简目录）：device 手机/个人数据，terminal 终端文件，" +
                        "web 联网搜索，browser 浏览器，ssh 远程主机，github，memory 记忆写入，" +
                        "skills 技能安装/发现，subagent 子智能体，other 其余，all 全开。" +
                        "调用后下一轮可用，不要在同一轮假装已加载。",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject().put(
                                "groups",
                                JSONObject()
                                    .put("type", "array")
                                    .put(
                                        "items",
                                        JSONObject()
                                            .put("type", "string")
                                            .put("enum", JSONArray(GROUP_NAMES)),
                                    )
                                    .put("description", "工具分组，可多选。"),
                            ),
                        )
                        .put("required", JSONArray(listOf("groups")))
                        .put("additionalProperties", false),
                ),
        )

    /**
     * 把全量目录裁到核心集 + [loadedGroups] 已加载分组；load_tools 始终保留
     * （除非全量目录本就为空，如只查看权限档——此时不注入，目录保持为空）。
     * 输出顺序保持原目录相对顺序，调用方再按名排序固定前缀。
     */
    fun filterCatalog(tools: JSONArray, loadedGroups: Set<String>): JSONArray {
        if (tools.length() == 0) return tools
        if ("all" in loadedGroups) return tools
        val filtered = JSONArray()
        var hasLoadTools = false
        for (index in 0 until tools.length()) {
            val tool = tools.optJSONObject(index) ?: continue
            val name = tool.optJSONObject("function")?.optString("name").orEmpty()
            if (name == LOAD_TOOLS) {
                hasLoadTools = true
                filtered.put(tool)
                continue
            }
            val group = groupOf(name)
            if (group == null || group in loadedGroups) filtered.put(tool)
        }
        if (!hasLoadTools) filtered.put(loadToolsSchema())
        return filtered
    }

    /**
     * 场景判定会话粘性：同一会话内目录只增不减。
     * 闲聊（核心集）可因任务信号升级为全量；一旦全量，本会话后续轮次保持全量，
     * 不再因一句闲聊缩回核心集——目录来回翻转会让系统提示与工具前缀每轮变化、
     * 前缀缓存反复失效。代价是任务后闲聊仍带全量目录，但前缀稳定可命中缓存。
     */
    private val fullCatalogSessions = LinkedHashSet<String>()

    fun stickyChatScene(sessionId: String, computedChatScene: Boolean): Boolean {
        if (sessionId.isBlank()) return computedChatScene
        synchronized(fullCatalogSessions) {
            if (sessionId in fullCatalogSessions) return false
            if (!computedChatScene) {
                fullCatalogSessions += sessionId
                while (fullCatalogSessions.size > MAX_PINNED_SESSIONS) {
                    fullCatalogSessions.remove(fullCatalogSessions.first())
                }
            }
            return computedChatScene
        }
    }

    private const val MAX_PINNED_SESSIONS = 64
}
