package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.R
import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.device.AgentDeviceProfile
import io.github.mangi.eta.agent.memory.AgentMemoryContext
import io.github.mangi.eta.agent.skill.SkillContext
import io.github.mangi.eta.agent.roleplay.RoleplayRunContext
import io.github.mangi.eta.config.ChatPermissionMode
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import io.github.mangi.eta.agent.tool.AgentToolRequirements
import io.github.mangi.eta.data.model.AnthropicProviderSetting
import io.github.mangi.eta.data.model.CustomBody
import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.data.model.GeminiEndpointMode
import io.github.mangi.eta.data.model.GeminiProviderSetting
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderTypes
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.provider.GeminiModelCapabilities
import io.github.mangi.eta.data.provider.ProviderSourceRegistry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import org.json.JSONArray
import org.json.JSONObject
import io.github.mangi.eta.agent.model.AgentContextSnapshot
import io.github.mangi.eta.agent.model.AgentConversationCodec
import io.github.mangi.eta.agent.model.AgentLoop
import io.github.mangi.eta.agent.model.AgentToolScene
import io.github.mangi.eta.agent.model.AgentMessage
import io.github.mangi.eta.agent.model.AgentPromptBuilder
import io.github.mangi.eta.agent.model.AgentSessionContextCache
import io.github.mangi.eta.agent.model.AgentToolBatchRecovery
import io.github.mangi.eta.agent.model.AgentToolDefinition
import io.github.mangi.eta.agent.model.AssistantScreenContextProjection
import io.github.mangi.eta.agent.model.catalog.AgentToolCatalog
import io.github.mangi.eta.agent.model.format.AgentTraceFormatter
import io.github.mangi.eta.agent.model.format.CitationSource
import io.github.mangi.eta.agent.subagent.SubagentActivitySnapshot

internal object AgentModelClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }
    private val traceFormatter = AgentTraceFormatter()

    fun loadConfig(): ModelConfig {
        val runtimeJson = Prefs.getString(Prefs.Keys.AGENT_RUNTIME_CONFIG_JSON)
        if (runtimeJson.isNotBlank()) {
            runCatching {
                json.decodeFromString<ModelConfig>(runtimeJson)
            }.getOrNull()?.let { runtime ->
                val requestedEffort = Prefs.defaultReasoningEffort()
                val effort = runtime.reasoningCapabilities?.normalize(requestedEffort)
                    ?: if (requestedEffort == ReasoningEffort.OFF) {
                        ReasoningEffort.OFF
                    } else {
                        runtime.effectiveReasoningEffort
                    }
                return runtime.copy(
                    terminalTools = Prefs.isEnabled(Prefs.Keys.AGENT_TERMINAL_TOOLS),
                    browserTools = Prefs.isEnabled(Prefs.Keys.AGENT_BROWSER_TOOLS),
                    deviceDirectTools = Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_DIRECT_TOOLS),
                    deviceSensitiveReadTools =
                        Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_READ_TOOLS),
                    deviceSensitiveActionTools =
                        Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_ACTION_TOOLS),
                    thinkingEnabled = effort.enablesReasoning,
                    reasoningEffort = effort,
                    autoCompactionEnabled = Prefs.isEnabled(Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED),
                    subagentTools = Prefs.isEnabled(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
                    commanderMode = Prefs.isEnabled(Prefs.Keys.AGENT_COMMANDER_ENABLED),
                    teachingMode = Prefs.isEnabled(Prefs.Keys.AGENT_TEACHING_ENABLED),
                )
            }
        }
        val defaultEffort = Prefs.defaultReasoningEffort()
        return ModelConfig(
            providerId = "builtin-openai",
            providerName = "OpenAI",
            providerType = ProviderTypes.OPENAI_COMPATIBLE,
            providerSourceType = ProviderSourceRegistry.resolve(
                providerId = "builtin-openai",
                baseUrl = "https://api.openai.com/v1",
                providerType = ProviderTypes.OPENAI_COMPATIBLE,
            ),
            baseUrl = "https://api.openai.com/v1",
            apiKey = "",
            model = "gpt-5.5",
            modelDisplayName = "GPT-5.5",
            systemPrompt = BuiltinProviders.DEFAULT_SYSTEM_PROMPT,
            autoCompactionEnabled = Prefs.isEnabled(Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED),
            subagentTools = Prefs.isEnabled(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
            commanderMode = Prefs.isEnabled(Prefs.Keys.AGENT_COMMANDER_ENABLED),
            teachingMode = Prefs.isEnabled(Prefs.Keys.AGENT_TEACHING_ENABLED),
            terminalTools = Prefs.isEnabled(Prefs.Keys.AGENT_TERMINAL_TOOLS),
            browserTools = Prefs.isEnabled(Prefs.Keys.AGENT_BROWSER_TOOLS),
            deviceDirectTools = Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_DIRECT_TOOLS),
            deviceSensitiveReadTools =
                Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_READ_TOOLS),
            deviceSensitiveActionTools =
                Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_ACTION_TOOLS),
            thinkingEnabled = defaultEffort.enablesReasoning,
            reasoningEffort = defaultEffort,
        )
    }

    fun complete(
        config: ModelConfig,
        prompt: String,
        toolExecutor: ToolExecutor,
        images: List<ModelImage> = emptyList(),
        history: List<ConversationMessage> = emptyList(),
        provider: AgentProviderClient = ProviderClientFactory.getClient(config),
        runController: AgentRunController = AgentRunController(),
        skillContext: SkillContext = SkillContext.EMPTY,
        memoryContext: AgentMemoryContext = AgentMemoryContext.DISABLED,
        additionalTools: JSONArray = JSONArray(),
        executionContext: TerminalExecutionContext? = null,
        capabilitiesProvider: () -> AgentToolCapabilities = { AgentToolCapabilities(rootAvailable = false) },
        sessionId: String = java.util.UUID.randomUUID().toString(),
        compactOnly: Boolean = false,
        operationId: String = sessionId,
        initialUserMessageId: String = "user-$operationId",
        initialSupplementIndex: Int = 0,
        roleplayContext: RoleplayRunContext? = null,
        rewriteReply: Boolean = false,
        assistantScreenContext: String = "",
        extraSystemContext: String = "",
        deviceProfile: AgentDeviceProfile? = null,
        toolFilter: ((JSONArray) -> JSONArray)? = null,
        maxRounds: Int? = null,
        repeatToolBreakerEnabled: Boolean = false,
        subagentsDigestProvider: (() -> String)? = null,
        backgroundResultsProvider: ((waitForAll: Boolean) -> String?)? = null,
        sessionCache: AgentSessionContextCache? = null,
        onForkHistoryProviderReady: ((() -> List<ConversationMessage>) -> Unit)? = null,
        onContextSnapshot: (AgentContextSnapshot) -> Unit = {},
        onTranscript: (List<ConversationMessage>) -> Unit = {},
        onEvent: (AgentEvent) -> Unit = {}
    ): ModelResponse.Text {
        config.validate()
        // 工具目录场景裁剪：闲聊/知识问答只带核心工具（load_tools 按需扩容），
        // 任务类消息保持全量。判断保守，任一任务信号即全量，不破坏工具调用。
        val computedChatScene = !rewriteReply && !compactOnly && roleplayContext == null &&
            AgentToolScene.isChatScene(
                prompt = prompt,
                hasImages = images.isNotEmpty(),
                // 只有未收尾的工具交换（历史末尾仍是工具结果/带工具调用的
                // 助手消息）才阻断裁剪；已完整答完的旧工具轮次不让后续闲聊
                // 永远带全量目录，目录缩小不破坏已完成的工具配对。
                historyHasToolCalls = history.lastOrNull()?.let { last ->
                    last.role == "tool" || last.toolCallsJson.isNotBlank()
                } == true,
                commanderOrTeaching = config.commanderMode || config.teachingMode,
                hasRemoteContext = "远程执行位置" in extraSystemContext,
            )
        // 场景判定会话粘性：目录只增不减，避免闲聊/任务交替时前缀反复翻转击穿缓存。
        val chatScene = if (rewriteReply || compactOnly || roleplayContext != null) {
            false
        } else {
            AgentToolScene.stickyChatScene(sessionId, computedChatScene)
        }
        val loadedToolGroups = mutableSetOf<String>()
        val initialCapabilities = capabilitiesProvider()
        // 工具目录缓存：capabilities 与相关偏好未变时直接返回上一份目录，
        // 不每轮重建 JSONArray；任一变化都会使缓存失效，新增工具发现逻辑不变。
        var cachedToolsKey: List<Any?>? = null
        var cachedTools: List<AgentToolDefinition>? = null
        fun toolsFor(capabilities: AgentToolCapabilities): List<AgentToolDefinition> {
            if (rewriteReply) return emptyList()
            val githubConnectorTools =
                Prefs.isEnabled(Prefs.Keys.AGENT_GITHUB_CONNECTOR_ENABLED)
            val disabledTools = Prefs.effectiveDisabledTools()
            val permissionMode = Prefs.chatPermissionMode()
            val cacheKey = listOf(
                capabilities, githubConnectorTools, disabledTools, permissionMode,
                chatScene, loadedToolGroups.toSet(),
            )
            cachedTools?.let { cached ->
                if (cachedToolsKey == cacheKey) return cached
            }
            val tools = AgentToolCatalog.build(
                terminalTools = config.terminalTools,
                browserTools = config.browserTools,
                deviceDirectTools = config.deviceDirectTools,
                deviceSensitiveReadTools = config.deviceSensitiveReadTools,
                deviceSensitiveActionTools = config.deviceSensitiveActionTools,
                skillGitHubDiscovery = true,
                skillGitHubInstall = true,
                memoryTools = memoryContext.enabled,
                memoryWritable = roleplayContext == null,
                capabilities = capabilities,
                localWebSearch = !config.usesHostedWebSearch,
                // GitHub 连接器：仅用户在「连接器与插件」启用后才宣告只读工具。
                githubConnectorTools = githubConnectorTools,
                // 权限档位叠加在逐项工具开关之上：只查看时目录为空，
                // 工作区内修改时剔除设备/系统动作类工具（见 Prefs.WORKSPACE_BLOCKED_TOOL_NAMES）。
                disabledTools = disabledTools,
            )
            // 只查看时连同 MCP/子代理/定时任务等附加工具一并扣下，避免绕过目录过滤。
            if (permissionMode != ChatPermissionMode.READ_ONLY) {
                for (index in 0 until additionalTools.length()) {
                    tools.put(additionalTools.opt(index))
                }
            }
            val filtered = toolFilter?.invoke(tools) ?: tools
            // 闲聊场景裁到核心集 + 已加载分组；只查看档目录为空时不注入 load_tools。
            val sceneFiltered = if (chatScene && permissionMode != ChatPermissionMode.READ_ONLY) {
                AgentToolScene.filterCatalog(filtered, loadedToolGroups)
            } else {
                filtered
            }
            // 工具按名排序 + 去重：目录顺序固定，Provider 前缀缓存不被
            // 附加工具（MCP/子代理/定时）的枚举顺序抖动击穿。
            return AgentToolDefinition.fromJsonArray(sceneFiltered)
                .distinctBy { it.name }
                .sortedBy { it.name }
                .also { built ->
                    cachedToolsKey = cacheKey
                    cachedTools = built
                }
        }
        val tools = toolsFor(initialCapabilities)
        val initialVisibleToolNames = if (rewriteReply) emptySet() else tools.mapTo(mutableSetOf()) { it.name }
        // 原词按会话钉住：首次触发后本会话恒定注入同一文本，前缀不再抖动。
        val triggeredPrompt = if (rewriteReply || compactOnly) {
            ""
        } else {
            io.github.mangi.eta.agent.model.CustomPromptSessionPin.resolve(
                sessionId,
                Prefs.mergedCustomExecutionPrompt(prompt),
            )
        }
        val initialSystemMessages = AgentPromptBuilder.buildSystemMessages(
            config = config,
            skillContext = skillContext,
            memoryContext = memoryContext,
            rootAvailable = initialCapabilities.rootAvailable,
            roleplayContext = roleplayContext,
            executionContext = executionContext,
            extraSystemContext = extraSystemContext,
            deviceProfile = deviceProfile,
            visibleToolNames = initialVisibleToolNames,
            customExecutionPrompt = triggeredPrompt,
            chatScene = chatScene,
        )
        val decodedHistory = buildList {
            history.forEach { item ->
                runCatching { AgentConversationCodec.toAgentMessage(item) }
                    .getOrNull()
                    ?.let(::add)
            }
        }
        val restoredHistory = if (sessionCache != null && !rewriteReply) {
            val targetOrigin = ProtocolCompat.replayOrigin(provider.capabilities.endpoint, config)
            sessionCache.restoreHistory(sessionId, decodedHistory, targetOrigin)
        } else {
            AgentSessionContextCache.RestoredHistory(decodedHistory, emptyMap())
        }
        val messages = buildList {
            addAll(initialSystemMessages)
            addAll(restoredHistory.messages)
            add(AgentMessage.user(prompt, images))
        }.toMutableList()
        if (rewriteReply) {
            messages[messages.lastIndex] = AgentMessage.userText(
                "请只改写下面这条角色回复，保持已有事实与实际工具结果，以当前角色设定改善表达。" +
                    "这不是重新执行任务；不得调用任何工具、重读设备、更新记忆或编造缺失证据。只输出替代正文。\n" +
                    "<reply_to_rewrite>\n$prompt\n</reply_to_rewrite>",
            )
        } else if (!compactOnly) {
            val initialUser = (messages.last() as AgentMessage.User).copy(
                messageId = initialUserMessageId,
                isRunStart = true,
            )
            sessionCache?.recordUserMessage(sessionId, initialUser)
            messages[messages.lastIndex] = AssistantScreenContextProjection.attach(
                initialUser,
                assistantScreenContext,
            )
        }
        if (compactOnly) messages.removeAt(messages.lastIndex)
        val transcript = mutableListOf<AgentMessage>()
        val systemCount = initialSystemMessages.size
        onEvent(
            AgentEvent.RunStarted(
                initialImages = images.size,
                initialImageBytes = images.sumOf { it.bytes },
                toolCount = tools.size,
                terminalTools = config.terminalTools
            )
        )
        // 工具目录与系统提示都是请求前缀，按轮重算会让一次瞬时状态抖动废掉整段缓存。
        // Root 授权真正变化时整体重建；其余能力只增不减：短暂不可用的工具仍保留，执行时自行报告错误码。
        var promptRootAvailable = initialCapabilities.rootAvailable
        var publishedTools = tools
        fun toolsForRound(): List<AgentToolDefinition> {
            val capabilities = capabilitiesProvider()
            if (capabilities.rootAvailable != promptRootAvailable) {
                publishedTools = toolsFor(capabilities)
                val visibleNames = if (rewriteReply) emptySet() else publishedTools.mapTo(mutableSetOf()) { it.name }
                val systemMessages = AgentPromptBuilder.buildSystemMessages(
                    config,
                    skillContext,
                    memoryContext,
                    capabilities.rootAvailable,
                    roleplayContext,
                    executionContext,
                    extraSystemContext,
                    deviceProfile = deviceProfile,
                    visibleToolNames = visibleNames,
                    customExecutionPrompt = triggeredPrompt,
                    chatScene = chatScene,
                )
                for (index in systemMessages.indices) {
                    if (index < systemCount) messages[index] = systemMessages[index]
                }
                promptRootAvailable = capabilities.rootAvailable
                return publishedTools
            }
            val published = publishedTools.mapTo(mutableSetOf()) { it.name }
            val added = toolsFor(capabilities).filter { it.name !in published }
            if (added.isNotEmpty()) {
                publishedTools = publishedTools + added
            }
            return publishedTools
        }
        val loop = AgentLoop(
            transcript = transcript,
            systemCount = systemCount,
            operationId = operationId,
            onContextSnapshot = if (rewriteReply) ({ _ -> }) else onContextSnapshot,
            onTranscript = onTranscript,
            sessionId = sessionId,
            config = config,
            messages = messages,
            tools = tools,
            provider = provider,
            // 目录在运行内只增不减，可见不再等于可用：执行前用同一规则复核，
            // 中途失去的能力返回与目录过滤一致的错误码，而不是让底层接口给出含糊的失败。
            toolExecutor = AgentModelClient.ToolExecutor { call ->
                // 权限档位执行兜底：目录在运行内只增不减，且定时任务/子代理等附加工具
                // 的执行分支不逐项查工具开关，故在此统一拦截（含运行中途切换档位）。
                val permissionMode = Prefs.chatPermissionMode()
                val permissionBlocked = when (permissionMode) {
                    ChatPermissionMode.READ_ONLY ->
                        "CHAT_PERMISSION_READ_ONLY" to "当前为「只查看」权限，不执行任何工具；如需操作请在输入栏切换权限档位"
                    ChatPermissionMode.WORKSPACE ->
                        if (Prefs.isWorkspaceBlockedTool(call.name)) {
                            "CHAT_PERMISSION_WORKSPACE" to
                                "当前为「工作区内修改」权限，工具 ${call.name} 属于设备/系统操作，本次未执行"
                        } else {
                            null
                        }
                    ChatPermissionMode.FULL -> null
                }
                if (permissionBlocked != null) {
                    return@ToolExecutor ToolResult(
                        JSONObject().put("ok", false).put("code", permissionBlocked.first)
                            .put("message", permissionBlocked.second).toString(),
                    )
                }
                if (call.name == AgentToolScene.LOAD_TOOLS) {
                    // 闲聊精简目录的扩容入口：记录分组，下一轮 toolsForRound
                    // 把对应工具追加进目录（只增不减，已发出调用的配对不受影响）。
                    val args = runCatching {
                        JSONObject(call.argumentsJson.ifBlank { "{}" })
                    }.getOrNull() ?: JSONObject()
                    val requested = args.optJSONArray("groups")
                    val accepted = mutableListOf<String>()
                    if (requested != null) {
                        for (index in 0 until requested.length()) {
                            val group = requested.optString(index).trim()
                            if (group in AgentToolScene.GROUP_NAMES) {
                                loadedToolGroups += group
                                accepted += group
                            }
                        }
                    }
                    return@ToolExecutor ToolResult(
                        JSONObject()
                            .put("ok", accepted.isNotEmpty())
                            .put("loaded_groups", org.json.JSONArray(accepted))
                            .put(
                                "message",
                                if (accepted.isEmpty()) {
                                    "没有可识别的工具分组，可选：" +
                                        AgentToolScene.GROUP_NAMES.joinToString(",")
                                } else {
                                    "已加载工具分组 ${accepted.joinToString(",")}，" +
                                        "下一轮即可调用对应工具"
                                },
                            )
                            .toString(),
                    )
                }
                val unavailable = AgentToolRequirements.find(call.name)?.let {
                    val args = runCatching { JSONObject(call.argumentsJson.ifBlank { "{}" }) }.getOrNull() ?: JSONObject()
                    capabilitiesProvider().unavailableCode(call.name, args)
                }
                if (unavailable == null) {
                    toolExecutor.execute(call)
                } else {
                    ToolResult(
                        JSONObject().put("ok", false).put("code", unavailable)
                            .put("message", "该工具当前不可用（$unavailable），本次未执行").toString(),
                    )
                }
            },
            runController = runController,
            traceFormatter = traceFormatter,
            onEvent = onEvent,
            purpose = if (rewriteReply) ProviderRequestPurpose.REPLY_REWRITE else ProviderRequestPurpose.CHAT,
            roleplayContext = roleplayContext,
            initialSupplementIndex = initialSupplementIndex,
            toolsForRound = ::toolsForRound,
            maxRounds = maxRounds,
            repeatToolBreakerEnabled = repeatToolBreakerEnabled,
            subagentsDigestProvider = subagentsDigestProvider,
            backgroundResultsProvider = backgroundResultsProvider,
            initialToolResultImages = restoredHistory.toolResultImages,
            sessionCache = if (rewriteReply) null else sessionCache,
        )
        onForkHistoryProviderReady?.invoke(loop::completedHistoryForFork)
        val result = try {
            if (compactOnly) loop.compactOnly() else loop.run()
        } catch (throwable: Throwable) {
            throw AgentModelExecutionException(
                cause = throwable,
                contextSnapshot = if (rewriteReply) null else loop.contextSnapshot(),
                reasoningContent = loop.reasoningSnapshot(),
                transcript = AgentToolBatchRecovery.completeInterrupted(
                    AgentConversationCodec.transcript(transcript, 0),
                ),
            )
        }
        return ModelResponse.Text(
            content = result.content,
            contextSnapshot = if (rewriteReply) null else loop.contextSnapshot(),
            reasoningContent = result.reasoningContent,
            transcript = AgentConversationCodec.transcript(transcript, 0),
            stopReason = result.stopReason,
            sources = result.sources,
        )
    }

    private fun ModelConfig.validate() {
        require(baseUrl.isNotBlank()) {
            AppStrings.get(R.string.model_err_base_url_required, "请先配置 API 地址")
        }
        when {
            authMode == ProviderAuthModes.API_KEY -> require(apiKey.isNotBlank()) {
                AppStrings.get(R.string.model_err_api_key_required, "请先配置 API Key")
            }
            ProviderAuthModes.isOAuth(authMode) -> {
                require(providerId.isNotBlank()) {
                    AppStrings.get(
                        R.string.model_err_oauth_provider_required,
                        "账号登录缺少服务商标识，请重新选择服务商",
                    )
                }
                require(apiKey.isEmpty()) {
                    AppStrings.get(
                        R.string.model_err_oauth_api_key_forbidden,
                        "账号登录配置不能包含 API Key",
                    )
                }
            }
            else -> error(
                AppStrings.get(R.string.model_err_auth_mode_unsupported, "不支持的服务商认证方式")
            )
        }
        require(model.isNotBlank()) {
            AppStrings.get(R.string.model_err_model_required, "请先配置模型名")
        }
        require(
            reasoningCapabilities?.mandatory != true ||
                effectiveReasoningEffort != ReasoningEffort.OFF
        ) {
            AppStrings.get(
                R.string.model_err_mandatory_thinking,
                "当前模型强制启用思考，不能选择 Off 或禁用思考权限",
            )
        }
        if (extraBodyJson.isNotBlank()) {
            runCatching { JSONObject(extraBodyJson) }
                .getOrElse { throwable ->
                    error(
                        AppStrings.get(
                            R.string.model_err_extra_body_invalid,
                            "额外请求体 JSON 无效：%1\$s",
                            throwable.message ?: throwable.javaClass.simpleName,
                        )
                    )
                }
        }
    }

    fun buildUserHistoryMessage(
        text: String,
        images: List<ModelImage>,
    ): ConversationMessage =
        AgentConversationCodec.durableMessage(AgentMessage.user(text, images))

    internal fun summarizeOpenUriArguments(argumentsJson: String): String =
        traceFormatter.summarizeOpenUriArguments(argumentsJson)

    internal fun summarizeBrowserToolArguments(argumentsJson: String): String =
        traceFormatter.summarizeBrowserArguments(argumentsJson)

    internal fun summarizeToolResult(toolName: String, result: ToolResult): String =
        traceFormatter.summarizeResult(toolName, result)

    @Serializable
    data class ModelConfig(
        val providerId: String = "",
        val providerName: String = "",
        val providerType: String = ProviderTypes.OPENAI_COMPATIBLE,
        val providerSourceType: String = "",
        val baseUrl: String,
        val apiKey: String,
        val model: String,
        val modelDisplayName: String = "",
        val contextWindow: Int? = null,
        val maxOutputTokens: Int? = null,
        val supportsImageInput: Boolean = true,
        val supportsTemperature: Boolean? = null,
        val reasoningReplayField: String? = null,
        val systemPrompt: String,
        val anthropicVersion: String = AnthropicProviderSetting.DEFAULT_ANTHROPIC_VERSION,
        val openAiEndpointMode: String = OpenAiEndpointMode.CHAT_COMPLETIONS,
        val geminiEndpointMode: String = GeminiEndpointMode.AI_STUDIO,
        val vertexProject: String = "",
        val vertexLocation: String = GeminiProviderSetting.DEFAULT_VERTEX_LOCATION,
        val hostedWebSearchEnabled: Boolean = false,
        val terminalTools: Boolean = false,
        val browserTools: Boolean = true,
        val deviceDirectTools: Boolean = true,
        val deviceSensitiveReadTools: Boolean = false,
        val deviceSensitiveActionTools: Boolean = false,
        val thinkingEnabled: Boolean = false,
        val reasoningEffort: ReasoningEffort? = null,
        val reasoningCapabilities: ModelReasoningCapabilities? = null,
        val extraBodyJson: String = "",
        val customHeaders: List<CustomHeader> = emptyList(),
        val customBody: List<CustomBody> = emptyList(),
        val autoCompactionEnabled: Boolean = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED),
        val subagentTools: Boolean = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
        // 指挥官模式（主智能体拆任务多子代理并行）与教学模式（一半做一半教）：
        // 两开关独立、互不排斥，可同时开启；子智能体自身运行时强制关闭，避免递归指挥/向用户等确认。
        val commanderMode: Boolean = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_COMMANDER_ENABLED),
        val teachingMode: Boolean = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_TEACHING_ENABLED),
        val authMode: String = ProviderAuthModes.API_KEY,
    ) {
        val usesHostedWebSearch: Boolean
            get() = hostedWebSearchEnabled && when (providerType) {
                ProviderTypes.OPENAI_COMPATIBLE -> openAiEndpointMode == OpenAiEndpointMode.RESPONSES
                ProviderTypes.GEMINI -> GeminiEndpointMode.normalize(geminiEndpointMode) == GeminiEndpointMode.AI_STUDIO &&
                    GeminiModelCapabilities.supportsHostedSearch(model)
                else -> false
            }

        val hostedWebSearchToolName: String
            get() = if (providerType == ProviderTypes.GEMINI) "google_search" else "web_search"

        val effectiveReasoningEffort: ReasoningEffort
            get() = reasoningEffort ?: ReasoningEffort.fromLegacy(thinkingEnabled)

        /** 未知窗口不阻断对话：只关闭依赖窗口的自动压缩，手动压缩与服务商溢出错误照常可用。 */
        val knownContextWindow: Int?
            get() = contextWindow?.takeIf { it > 0 }

        val knownMaxOutputTokens: Int?
            get() = maxOutputTokens?.takeIf { it > 0 }
    }

    @Serializable
    data class ConversationMessage(
        val role: String,
        val content: String = "",
        val contentJson: String = "",
        val toolCallId: String = "",
        val reasoningContent: String = "",
        val toolCallsJson: String = "",
        val contextSummary: Boolean = false,
        val compactedUserTurns: Int = 0,
        val summaryThroughUserTurn: Int = 0,
        val messageId: String = "",
        val compactionArchiveId: String = "",
    )

    fun interface ToolExecutor {
        fun execute(toolCall: ToolCall): ToolResult
    }

    data class ToolCall(
        val id: String,
        val name: String,
        val argumentsJson: String,
        val round: Int = 1,
    )

    data class ToolResult(
        val content: String,
        val images: List<ModelImage> = emptyList(),
        val command: String? = null,
    )

    /** 图片引用：入口侧可为本地 URI/路径，进入模型协议前必须解析为远程 URL 或 data URL。 */
    data class ModelImage(
        val reference: String,
        val mimeType: String,
        val bytes: Int,
        val width: Int? = null,
        val height: Int? = null,
        val source: String = "unknown",
        /** 截图已具有可上传编码，跨进程物化时保留字节，不走附件转码。 */
        val preserveOriginal: Boolean = false,
    )

    sealed interface ModelResponse {
        data class Text(
            val content: String,
            val reasoningContent: String = "",
            val transcript: List<ConversationMessage> = emptyList(),
            val contextSnapshot: AgentContextSnapshot? = null,
            val stopReason: String = SubagentActivitySnapshot.STOP_COMPLETED,
            val sources: List<CitationSource> = emptyList(),
            val hasSensitiveReads: Boolean = false,
        ) : ModelResponse
    }

}

internal class AgentModelExecutionException(
    cause: Throwable,
    val reasoningContent: String,
    val transcript: List<AgentModelClient.ConversationMessage>,
    val contextSnapshot: AgentContextSnapshot? = null,
) : RuntimeException(cause.message ?: cause.javaClass.simpleName, cause)
