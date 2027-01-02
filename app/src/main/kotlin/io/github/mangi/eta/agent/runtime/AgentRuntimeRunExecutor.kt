package io.github.mangi.eta.agent.runtime

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityKeeper
import io.github.mangi.eta.agent.browser.AgentBrowserSession
import io.github.mangi.eta.agent.browser.BrowserSessionRegistry
import io.github.mangi.eta.agent.device.AgentDeviceProfile
import io.github.mangi.eta.agent.mind.MindDeepResearchRunner
import io.github.mangi.eta.agent.mind.MindPulseSandboxRegistry
import io.github.mangi.eta.agent.mind.ProactiveActionGate
import io.github.mangi.eta.agent.model.AgentComposerDirectives
import io.github.mangi.eta.agent.model.AgentComposerPromptExpander
import io.github.mangi.eta.agent.model.AgentContextReference
import io.github.mangi.eta.agent.model.AgentConversationCodec
import io.github.mangi.eta.agent.model.AgentSessionContextCache
import io.github.mangi.eta.agent.model.AgentMessage
import io.github.mangi.eta.agent.model.AgentMindVaultTarget
import io.github.mangi.eta.agent.model.catalog.AgentConversationToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentMindToolCatalog
import io.github.mangi.eta.agent.tool.chat.ConversationHistoryTool
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.AgentModelExecutionException
import io.github.mangi.eta.agent.model.provider.AgentModelFailure
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.imagegen.ImageGenToolCatalog
import io.github.mangi.eta.agent.imagegen.ImageGenToolExecutor
import io.github.mangi.eta.agent.memory.AgentMemoryContext
import io.github.mangi.eta.agent.memory.AgentMemoryContextBuilder
import io.github.mangi.eta.agent.memory.ConversationMemoryPins
import io.github.mangi.eta.agent.roleplay.CharacterMemoryTools
import io.github.mangi.eta.agent.project.ProjectRunContext
import io.github.mangi.eta.agent.roleplay.RoleplayRunContext
import io.github.mangi.eta.agent.terminal.CodingAgentBackend
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.terminal.runCodingAgent
import io.github.mangi.eta.agent.scheduler.ScheduledTaskRunContext
import io.github.mangi.eta.agent.ssh.SshAgentTools
import io.github.mangi.eta.agent.ssh.SshConnectionMode
import io.github.mangi.eta.agent.ssh.SshHost
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.agent.ssh.buildSshRemoteSystemContext
import io.github.mangi.eta.config.ChatPermissionMode
import io.github.mangi.eta.agent.scheduler.ScheduledTaskToolCatalog
import io.github.mangi.eta.agent.scheduler.ScheduledTaskToolExecutor
import io.github.mangi.eta.agent.subagent.AgentSubagentToolCatalog
import io.github.mangi.eta.agent.subagent.SubagentActivitySnapshot
import io.github.mangi.eta.agent.subagent.SubagentMailbox
import io.github.mangi.eta.agent.subagent.SubagentRoute
import io.github.mangi.eta.data.model.SubagentSettings
import io.github.mangi.eta.agent.subagent.SubagentExecutor
import io.github.mangi.eta.agent.subagent.SubagentSessionStore
import io.github.mangi.eta.agent.mcp.McpRunSnapshot
import io.github.mangi.eta.agent.mcp.McpToolExecutor
import io.github.mangi.eta.agent.mcp.RoutingToolExecutor
import io.github.mangi.eta.agent.plugin.PluginCatalog
import io.github.mangi.eta.agent.plugin.PluginToolExecutor
import io.github.mangi.eta.agent.overlay.AgentOverlayVisibilityPolicy
import io.github.mangi.eta.agent.skill.SkillCompatibilityChecker
import io.github.mangi.eta.agent.skill.SkillContext
import io.github.mangi.eta.agent.skill.SkillIndexService
import io.github.mangi.eta.agent.skill.SkillLoader
import io.github.mangi.eta.agent.skill.SkillRuntime
import io.github.mangi.eta.agent.skill.PublicGitHubSkillSource
import io.github.mangi.eta.agent.tool.AgentLocalTools
import io.github.mangi.eta.agent.tool.AgentToolRequirements
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import io.github.mangi.eta.agent.tool.PendingSkillConflictCapabilityParser
import io.github.mangi.eta.agent.tool.ToolExecutionDecision
import io.github.mangi.eta.agent.voice.EtaAssistantOverlayService
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.data.mind.MindVaultRepository
import io.github.mangi.eta.data.mind.MindVolume
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.model.ScheduledTaskSessionMode
import io.github.mangi.eta.data.repository.AgentMemoryRepository
import io.github.mangi.eta.data.repository.ImageGenSettingsRepository
import io.github.mangi.eta.data.repository.McpServerRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import io.github.mangi.eta.agent.runtime.archive.AgentExternalArchivePayload
import io.github.mangi.eta.agent.runtime.archive.AgentRunArchiveStore
import io.github.mangi.eta.agent.runtime.archive.AgentRunCheckpointRecorder
import io.github.mangi.eta.agent.runtime.archive.AgentRunCheckpointStore
import io.github.mangi.eta.agent.runtime.archive.recoveryProjection
import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import io.github.mangi.eta.agent.runtime.ipc.AgentRuntimeWire
import io.github.mangi.eta.agent.runtime.ipc.AgentUiHandoffPayload

/**
 * 单次 Runtime run 的阻塞执行器。
 *
 * 它只拥有模型、工具和终态提交，不持有 Service、Messenger、Compose 或 WindowManager 状态。
 * 所有外部副作用都通过窄回调交回宿主。
 */
internal class AgentRuntimeRunExecutor(
    context: Context,
    private val currentPermissions: () -> AgentRuntimePolicy.Permissions,
    private val snapshotRequest: (AgentRuntimeWire.RunRequest) -> AgentRuntimeWire.RunRequest,
    private val guiControl: GuiControlCoordinator,
    private val onAcceptedEvent: (AgentEvent, EntrySurfaceGuard?) -> Unit,
    private val onFinalizing: () -> Unit = {},
    private val persistArtifacts: (
        AgentRuntimeWire.RunRequest,
        AgentRuntimeWire.RunResult,
        List<AgentEvent>,
    ) -> Unit,
) {
    data class Outcome(
        val result: AgentRuntimeWire.RunResult,
        val entrySurfaceGuard: EntrySurfaceGuard?,
        val completedRequest: AgentRuntimeWire.RunRequest? = null,
        val response: AgentModelClient.ModelResponse.Text? = null,
        val shouldUpdateHost: Boolean,
    )

    private val appContext = context.applicationContext

    fun execute(
        session: AgentRuntimeSession,
        request: AgentRuntimeWire.RunRequest,
    ): Outcome {
        val runController = session.controller
        val archivedEvents = AgentRunArchiveStore.createEventBuffer(request.handoff)
        var entrySurfaceGuard: EntrySurfaceGuard? = null
        var toolExecutor: AutoCloseable? = null
        var subagentMailbox: SubagentMailbox? = null
        var toolsBinding: AgentRunController.ResourceBinding? = null
        var guiRun: GuiControlCoordinator.RunControl? = null
        var browserBinding: AutoCloseable? = null
        var disposableBrowserKey: String? = null
        var isolatedProactiveBrowser: AgentBrowserSession? = null
        val proactiveBrowserDisposeRequested = java.util.concurrent.atomic.AtomicBoolean(false)
        var pulseGate: ProactiveActionGate? = null
        var response: AgentModelClient.ModelResponse.Text? = null
        var cancelled = false
        var checkpointRecorder: AgentRunCheckpointRecorder? = null
        val timing = AgentRunTiming(AndroidAgentLogger)

        // 失败清理需要在 try 外拿到会话 id。
        var memoryConversationId: String? = null
        val result = try {
            val contextWindow = request.config.knownContextWindow
            checkpointRecorder = AgentRunCheckpointRecorder.create(appContext, request)
            entrySurfaceGuard = EntrySurfaceGuard.from(
                handoff = request.handoff,
                logger = AndroidAgentLogger,
                etaVoiceSurfaceDismissal = {
                    EtaAssistantOverlayService.dismissForForegroundOperation(appContext)
                },
            )
            val skillIndexService = SkillRuntime.createIndexService(appContext)
            val skillLoader = SkillRuntime.createLoader(appContext)
            val skillResourceReader = SkillRuntime.createResourceReader(appContext)
            val skillPackageInstaller = SkillRuntime.createPackageInstaller(appContext)
            val githubSkillSource = PublicGitHubSkillSource(
                cacheRoot = appContext.cacheDir,
                baseClient = AgentHttpClient.client,
                sharedCache = PublicGitHubSkillSource.processCache,
            )
            val skillContext = runCatching {
                SkillContext(
                    installedSkills = skillIndexService.listInstalledSkills()
                        .filter { SkillCompatibilityChecker.evaluate(it).available },
                )
            }.getOrElse { error ->
                AndroidAgentLogger.warn("Agent skill index load skipped: type=${error.safeLogType()}")
                SkillContext.EMPTY
            }
            val memoryEnabled = runBlocking { AgentMemoryRepository.isEnabled() }
            val uiPayload = request.handoff
                ?.takeIf { it.source == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE }
                ?.let { AgentUiHandoffPayload.from(it.payload) }
            val scheduledRunContext = request.handoff
                ?.takeIf { it.source == AgentRuntimeWire.SCHEDULED_TASK_HANDOFF_SOURCE }
                ?.let { AgentExternalArchivePayload.from(it.payload)?.adapterPayload }
                ?.let(ScheduledTaskRunContext::fromAdapterPayload)
            val conversationId = uiPayload?.conversationId
                ?.takeIf { it.isNotBlank() }
            memoryConversationId = conversationId
            val roleplayContext = conversationId?.let { id ->
                runBlocking { RoleplayRunContext.resolve(appContext, id, contextWindow, memoryEnabled) }
            }
            val baseTerminalContext = TerminalExecutionContext.capture(appContext)
            val projectContext = conversationId?.let { id ->
                runBlocking { ProjectRunContext.resolve(appContext, id, baseTerminalContext) }
            }
            val effectiveTerminalContext = projectContext?.applyTo(baseTerminalContext) ?: baseTerminalContext
            if (request.operation == AgentRuntimeWire.OP_REWRITE_REPLY) {
                require(roleplayContext != null) {
                    AppStrings.get(R.string.runtime_err_rewrite_roleplay_only, "只有角色会话可以改写角色回复")
                }
                val target = request.rewriteTargetMessageId?.takeIf { it.isNotBlank() && it.length <= 256 }
                    ?: throw IllegalArgumentException(
                        AppStrings.get(R.string.runtime_err_rewrite_target_missing, "缺少有效的角色回复目标")
                    )
                require(runBlocking {
                    EtaDatabase.get(appContext).conversationDao().hasAssistantMessage(conversationId, target)
                }) {
                    AppStrings.get(
                        R.string.runtime_err_rewrite_target_not_found,
                        "角色回复目标不存在或不属于当前会话",
                    )
                }
            }
            val characterMemoryTools = roleplayContext?.let { roleplay ->
                CharacterMemoryTools(appContext, roleplay.characterId) {
                    runBlocking { AgentMemoryRepository.isEnabled() }
                }
            }
            val memoryContext = if (memoryEnabled) {
                runCatching {
                    ConversationMemoryPins.contextFor(
                        conversationId = conversationId,
                        snapshot = AgentMemoryRepository.snapshot(),
                        contextWindow = request.config.contextWindow,
                    )
                }.getOrElse { throwable ->
                    AndroidAgentLogger.warnThrottled("agent_memory_context_failed") {
                        "Agent memory context unavailable: type=${throwable.safeLogType()}"
                    }
                    AgentMemoryContextBuilder.empty(request.config.contextWindow)
                }
            } else {
                AgentMemoryContext.DISABLED
            }
            if (request.config.terminalTools || request.config.deviceDirectTools) {
                // 启动探测由 App 拥有；模型首轮等待其结果，并在历史曾授权但临时未就绪时自动复检。
                runController.throwIfCancelled()
                io.github.mangi.eta.agent.device.RootAccess.awaitOrRetryIfPreviouslyGranted(appContext)
            }
            val pendingSkillConflict = PendingSkillConflictCapabilityParser.parse(request.history)
            val isMindPulseRun = request.handoff?.source == AgentRuntimeWire.ETA_MIND_PULSE_HANDOFF_SOURCE
            if (isMindPulseRun) {
                pulseGate = MindPulseSandboxRegistry.get(request.runId)?.gate
                    ?: ProactiveActionGate(initiallyTainted = true)
            }
            val mcpSnapshot = if (isMindPulseRun || scheduledRunContext?.capabilities?.mcpTools == false) {
                McpRunSnapshot.EMPTY
            } else {
                runBlocking {
                    runCatching { McpRunSnapshot.load() }.getOrElse { throwable ->
                        AndroidAgentLogger.warnThrottled("agent_mcp_snapshot_failed") {
                            "MCP tool snapshot unavailable: type=${throwable.safeLogType()}"
                        }
                        McpRunSnapshot.EMPTY
                    }
                }
            }
            val mcpTools = JSONArray().also(mcpSnapshot::appendModelTools)
            val browserKey = AgentConversationIdentity.fromHandoff(request.handoff, request.runId)
            val targetBrowserSession = if (isMindPulseRun) {
                lateinit var proactiveSession: AgentBrowserSession
                proactiveSession = AgentBrowserSession(
                    onIdle = {
                        if (proactiveBrowserDisposeRequested.get()) {
                            Handler(Looper.getMainLooper()).post {
                                runCatching {
                                    if (proactiveSession.releaseIdlePage(dispose = true)) {
                                        io.github.mangi.eta.agent.browser.BrowserWebViewController
                                            .clearIsolatedProfileData(ProactiveActionGate.ISOLATED_BROWSER_PROFILE)
                                    }
                                }
                            }
                        }
                    },
                    isolatedProfileName = ProactiveActionGate.ISOLATED_BROWSER_PROFILE,
                )
                isolatedProactiveBrowser = proactiveSession
                proactiveSession
            } else {
                browserBinding = BrowserSessionRegistry.acquireRun(browserKey, request.runId)
                if (shouldDisposeBrowserSessionOnFinish(request.handoff, browserKey, scheduledRunContext)) {
                    disposableBrowserKey = browserKey
                }
                BrowserSessionRegistry.get(browserKey)
            }
            guiRun = if (isMindPulseRun) {
                null
            } else {
                guiControl.openRun(request.runId, runController) { status ->
                    acceptEvent(
                        session, AgentEvent.GuiControlChanged(status), archivedEvents,
                        entrySurfaceGuard, checkpointRecorder,
                    )
                }
            }
            fun createLocalTools(
                targetModelConfig: AgentModelClient.ModelConfig = request.config,
                targetBrowserRunId: String,
                targetBrowserSession: io.github.mangi.eta.agent.browser.AgentBrowserSession? = null,
                targetBrowserSessionProvider: (() -> io.github.mangi.eta.agent.browser.AgentBrowserSession)? = null,
                targetGuiControl: GuiControlCoordinator.RunControl?,
            ): AgentLocalTools = AgentLocalTools(
                context = appContext,
                logger = AndroidAgentLogger,
                currentModelConfigProvider = { targetModelConfig },
                browserRunId = targetBrowserRunId,
                browserSession = targetBrowserSession,
                browserSessionProvider = targetBrowserSessionProvider,
                guiControl = targetGuiControl,
                imageBudgetProvider = {
                    io.github.mangi.eta.agent.media.ModelImageBudget.forProviderType(request.config.providerType)
                },
                browserToolsEnabled = {
                    request.config.browserTools && currentPermissions().browserTools
                },
                terminalToolsEnabled = {
                    request.config.terminalTools && currentPermissions().terminalTools
                },
                deviceDirectToolsEnabled = {
                    request.config.deviceDirectTools && currentPermissions().deviceDirectTools
                },
                deviceSensitiveReadToolsEnabled = {
                    request.config.deviceSensitiveReadTools &&
                        currentPermissions().deviceSensitiveReadTools
                },
                deviceSensitiveActionToolsEnabled = {
                    request.config.deviceSensitiveActionTools &&
                        currentPermissions().deviceSensitiveActionTools
                },
                supportsImageInput = { request.config.supportsImageInput },
                memoryToolsEnabled = {
                    runBlocking { AgentMemoryRepository.isEnabled() }
                },
                memoryWritable = roleplayContext == null,
                screenshotExcludedPackages = {
                    entrySurfaceGuard?.consumeScreenshotExcludedPackages().orEmpty()
                },
                beforeToolExecution = { toolName ->
                    val requiresAccessibility =
                        AgentToolRequirements.requiresAccessibility(toolName)
                    if (
                        !requiresAccessibility &&
                        !AgentOverlayVisibilityPolicy.requiresEntrySurfaceDismissal(toolName)
                    ) {
                        ToolExecutionDecision.Allow
                    } else {
                        val accessibility = if (requiresAccessibility) {
                            AgentAccessibilityKeeper.ensureEnabledForGuiOperation(appContext)
                        } else {
                            null
                        }
                        when {
                            accessibility != null && !accessibility.available ->
                                ToolExecutionDecision.Reject(
                                    code = accessibility.code,
                                    message = accessibility.message,
                                )
                            entrySurfaceGuard?.dismissOnce() == false ->
                                ToolExecutionDecision.Reject(
                                    code = "ENTRY_SURFACE_NOT_READY",
                                    message = "入口窗口关闭未完成；本次工具未执行，请勿在当前任务中重复调用",
                                )
                            else -> ToolExecutionDecision.Allow
                        }
                    }
                },
                skillIndexService = skillIndexService,
                skillLoader = skillLoader,
                skillResourceReader = skillResourceReader,
                githubSkillSource = githubSkillSource,
                skillPackageInstaller = skillPackageInstaller,
                runAvailableSkillIds = skillContext.installedSkills.mapTo(mutableSetOf()) { it.id },
                pendingSkillConflict = pendingSkillConflict,
                virtualDisplayEnabled = { currentPermissions().virtualDisplay },
                terminalExecutionContextOverride = effectiveTerminalContext,
            )

            val executor = createLocalTools(
                targetBrowserRunId = request.runId,
                targetBrowserSession = targetBrowserSession,
                targetGuiControl = guiRun,
            )
            val rootMcp = McpToolExecutor(mcpSnapshot, appContext)
            val routingExecutor = RoutingToolExecutor(
                local = executor,
                mcp = rootMcp,
                plugins = PluginToolExecutor(appContext, executor, rootMcp),
            )
            toolExecutor = routingExecutor
            toolsBinding = runController.register(routingExecutor::close)
            timing.preparationFinished(skillContext.installedSkills.size)
            // 手动压缩复用主会话工具目录以保持 Provider 前缀缓存，必须暴露与 OP_CHAT 一致的 conversation_history。
            val trustedDirectives = resolveTrustedComposerDirectives(request)
            val historyTool = if (!isMindPulseRun && supportsHistoryTool(request.operation)) {
                val crossConversationLoader: (String) -> List<AgentModelClient.ConversationMessage>? = { targetId ->
                    loadStoredConversation(targetId)?.messages
                }
                val id = conversationId
                if (id != null) {
                    ConversationHistoryTool(
                        currentConversationId = id,
                        conversationLoader = crossConversationLoader,
                    ) {
                        val checkpoint = runBlocking { EtaDatabase.get(appContext).conversationDao().contextCheckpoint(id) }
                        val journal = AgentConversationCodec.decodeTranscript(checkpoint?.journalJson)
                            .ifEmpty { AgentConversationCodec.decodeTranscript(checkpoint?.historyJson) }
                        journal + session.transcript
                    }
                } else {
                    val baseHistory = request.history + listOfNotNull(
                        request.prompt.takeIf { it.isNotBlank() || request.images.isNotEmpty() }?.let { prompt ->
                            AgentModelClient.buildUserHistoryMessage(prompt, request.images)
                                .copy(messageId = "user-${request.runId}")
                        },
                    )
                    ConversationHistoryTool(
                        currentConversationId = null,
                        conversationLoader = crossConversationLoader,
                    ) { baseHistory + session.transcript }
                }
            } else null
            val subagentAllowed = {
                !isMindPulseRun && request.config.subagentTools && currentPermissions().subagentTools
            }
            val scheduledToolExecutor = ScheduledTaskToolExecutor(
                context = appContext,
                activeRunContext = scheduledRunContext,
            )
            val imageGenEnabled = !isMindPulseRun && runBlocking {
                runCatching { ImageGenSettingsRepository.settings().enabled }.getOrDefault(false)
            } && Prefs.isToolEnabled(ImageGenToolCatalog.TOOL_NAME) &&
                request.operation == AgentRuntimeWire.OP_CHAT
            val isVoiceOverlay = request.handoff?.source == AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE
            val imageGenToolExecutor = ImageGenToolExecutor(
                context = appContext,
                conversationId = conversationId,
                sessionKey = conversationId ?: request.effectiveModelSessionId,
                currentTurnUserImages = {
                    // 助手浮层自动采集的屏幕截图不属于用户授权附件，避免误传给第三方生图服务。
                    if (isVoiceOverlay) emptyList()
                    else request.images.filterNot { it.preserveOriginal }
                },
                runController = runController,
            )
            val runTools = buildRunTools(
                mcpTools = mcpTools,
                pluginTools = PluginCatalog.schemas(appContext),
                subagentAllowed = subagentAllowed(),
                includeHistoryTool = historyTool != null,
                includeCharacterMemoryTools = characterMemoryTools != null && memoryEnabled,
                includeScheduledManageTool = !isMindPulseRun && scheduledRunContext == null &&
                    supportsHistoryTool(request.operation),
                includeScheduledSelfRunTools = !isMindPulseRun && scheduledRunContext != null,
                includeImageGenTool = imageGenEnabled,
                subagentSettings = runBlocking { RuntimeConfigRepository.subagentSettings() },
            )
            val scheduledToolFilter: ((JSONArray) -> JSONArray)? =
                when {
                    pulseGate != null -> pulseGate::filterTools
                    scheduledRunContext != null && !scheduledRunContext.capabilities.guiTools -> { sourceTools ->
                        JSONArray().also { filtered ->
                            for (index in 0 until sourceTools.length()) {
                                val tool = sourceTools.getJSONObject(index)
                                val name = tool.optJSONObject("function")?.optString("name").orEmpty()
                                if (!AgentToolRequirements.requiresGuiControl(name)) {
                                    filtered.put(tool)
                                }
                            }
                        }
                    }
                    else -> null
                }
            val deviceProfile = AgentDeviceProfile.current()
            // 远程执行位置：当前对话归属主机时注入稳定段落，默认走 ssh_exec 并钉死 host_id。
            // 对话行已存在时以其 host_id 为准（null = 本机，不注入）；行尚不存在
            // （新建草稿首发、归属还没落盘）或无对话上下文时，用当前选中主机
            // selected_host_id 兜底。定时任务与 Mind Pulse 不兜底，避免串到远程。
            // 对话归属主机对象同时保留：连接方式为 Codex Agent 时，本轮消息
            // 直接交远程 Codex 执行（见下方 completedResponse 分支），不经本机模型。
            var sshRemoteHost: SshHost? = null
            val sshRemoteContext = if (isMindPulseRun) {
                null
            } else {
                runCatching {
                    val dao = EtaDatabase.get(appContext).conversationDao()
                    val conversationHostId = conversationId?.let { id ->
                        runBlocking {
                            if (dao.conversationExists(id)) {
                                ConversationHostResolution.Stored(dao.conversationHostId(id))
                            } else {
                                ConversationHostResolution.Unstored
                            }
                        }
                    } ?: ConversationHostResolution.Unstored
                    val hostId = when (conversationHostId) {
                        is ConversationHostResolution.Stored -> conversationHostId.hostId
                        ConversationHostResolution.Unstored ->
                            if (scheduledRunContext == null) {
                                SshAgentTools.selectedHostId(appContext)
                            } else {
                                null
                            }
                    }
                    hostId?.let { id ->
                        SshHostStore(appContext).list().firstOrNull { it.id == id }?.let { host ->
                            sshRemoteHost = host
                            buildSshRemoteSystemContext(
                                host = host,
                                fullAccess = Prefs.chatPermissionMode() == ChatPermissionMode.FULL,
                            )
                        }
                    }
                }.getOrElse { error ->
                    AndroidAgentLogger.warn(
                        "Agent SSH remote context skipped: type=${error.safeLogType()}"
                    )
                    null
                }
            }
            val extraSystemContext = listOfNotNull(
                projectContext?.buildSystemGuidance()?.takeIf { it.isNotBlank() },
                scheduledRunContext?.buildSystemGuidance()?.takeIf { it.isNotBlank() },
                sshRemoteContext,
            ).joinToString("\n\n")

            val forkHistoryProviderRef = AtomicReference<() -> List<AgentModelClient.ConversationMessage>> {
                request.history
            }

            val mailbox = SubagentMailbox(runController)
            subagentMailbox = mailbox
            val backgroundOrigins = java.util.concurrent.ConcurrentHashMap<String, AgentModelClient.ToolCall>()
            val subagentSnapshots = java.util.concurrent.ConcurrentHashMap<String, SubagentActivitySnapshot>()
            val backgroundCalls = java.util.concurrent.ConcurrentHashMap<String, AgentModelClient.ToolCall>()
            val subagentExecutor = SubagentExecutor(
                appContext = appContext,
                parentRunId = request.runId,
                sessionScopeKey = browserKey,
                conversationId = conversationId,
                parentController = runController,
                settingsProvider = {
                    runBlocking { RuntimeConfigRepository.subagentSettings() }
                },
                configProvider = { forked ->
                    val rawSubagentConfig = runBlocking {
                        RuntimeConfigRepository.subagentRuntimeConfig(
                            primaryConfig = request.config,
                            forked = forked,
                        )
                    }
                    AgentRuntimePolicy.constrain(rawSubagentConfig, currentPermissions())
                },
                restoreConfigProvider = { provider, model, effort, authorized ->
                    val rawConfig = runBlocking {
                        RuntimeConfigRepository.restoredSubagentRuntimeConfig(request.config, provider, model, effort, authorized)
                    }
                    AgentRuntimePolicy.constrain(rawConfig, currentPermissions())
                },
                delegationAllowed = subagentAllowed,
                routesProvider = { runBlocking { RuntimeConfigRepository.subagentRoutes() } },
                routeConfigProvider = { route, effort ->
                    val rawConfig = runBlocking {
                        RuntimeConfigRepository.subagentRuntimeConfig(request.config, route = route, effort = effort)
                    }
                    AgentRuntimePolicy.constrain(rawConfig, currentPermissions())
                },
                capabilitiesProvider = { AgentToolCapabilities.capture(appContext) },
                scopedToolsFactory = { subagentId, childController, resourceScope, childConfig ->
                    val childGuiRun = if (scheduledRunContext != null && !scheduledRunContext.capabilities.guiTools) {
                        null
                    } else {
                        guiControl.openRun("${request.runId}:$subagentId", childController).also {
                            resourceScope.attachCloseable(it)
                        }
                    }
                    val childLocalTools = createLocalTools(
                        targetModelConfig = childConfig,
                        targetBrowserRunId = resourceScope.browserRunId,
                        targetBrowserSessionProvider = resourceScope::acquireIsolatedBrowserSession,
                        targetGuiControl = childGuiRun,
                    )
                    val childMcp = McpToolExecutor(mcpSnapshot)
                    val childRouting = RoutingToolExecutor(
                        local = childLocalTools,
                        mcp = childMcp,
                        plugins = PluginToolExecutor(appContext, childLocalTools, childMcp),
                    )
                    resourceScope.attachCloseable(childRouting)
                    AgentModelClient.ToolExecutor { subCall ->
                        if (scheduledRunContext != null &&
                            !scheduledRunContext.capabilities.guiTools &&
                            AgentToolRequirements.requiresGuiControl(subCall.name)
                        ) {
                            AgentModelClient.ToolResult(
                                JSONObject()
                                    .put("ok", false)
                                    .put("code", "GUI_DISABLED_IN_SCHEDULED_TASK")
                                    .put("message", "当前定时任务未开启应用界面（GUI）操作权限，本次未执行")
                                    .toString(),
                            )
                        } else if (subCall.name == AgentConversationToolCatalog.READ_HISTORY && historyTool != null) {
                            historyTool.execute(subCall)
                        } else if (subCall.name in CharacterMemoryTools.NAMES && characterMemoryTools != null) {
                            if (!Prefs.isToolEnabled(subCall.name)) {
                                AgentModelClient.ToolResult(
                                    JSONObject()
                                        .put("ok", false)
                                        .put("code", "TOOL_DISABLED")
                                        .put("message", "工具 ${subCall.name} 已在工具列表中关闭，本次未执行")
                                        .toString(),
                                )
                            } else {
                                characterMemoryTools.execute(subCall)
                            }
                        } else {
                            childRouting.execute(subCall)
                        }
                    }
                },
                skillContext = skillContext,
                memoryContext = memoryContext,
                roleplayContext = roleplayContext,
                extraSystemContext = extraSystemContext,
                deviceProfile = deviceProfile,
                additionalToolsProvider = { JSONArray(runTools.toString()) },
                parentToolFilter = scheduledToolFilter,
                forkHistoryProvider = { forkHistoryProviderRef.get().invoke() },
                executionContext = executor.terminalExecutionContext,
                onProgress = { progressEvent ->
                    SubagentActivitySnapshot.decode(progressEvent.snapshotJson)?.let {
                        subagentSnapshots[it.subagentId] = it
                    }
                    val origin = backgroundOrigins[progressEvent.toolCallId]
                    val visibleEvent = if (origin == null) progressEvent else progressEvent.copy(
                        round = origin.round, toolCallId = origin.id,
                    )
                    acceptEvent(
                        session,
                        visibleEvent,
                        archivedEvents,
                        entrySurfaceGuard,
                        checkpointRecorder,
                    )
                },
            )
            fun dispatchSubagent(call: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
                val args = JSONObject(call.argumentsJson)
                if (call.name == AgentSubagentToolCatalog.LIST_MODELS) {
                    return AgentModelClient.ToolResult(SubagentRoute.list(
                        runBlocking { RuntimeConfigRepository.subagentRoutes() }, args,
                    ))
                }
                if (call.name in AgentSubagentToolCatalog.controls) {
                    val tree = linkedMapOf<String, SubagentActivitySnapshot>()
                    fun visit(prefix: String, node: SubagentActivitySnapshot) {
                        val path = prefix + node.subagentId
                        tree[path] = node
                        node.children.forEach { visit("$path/", it) }
                    }
                    subagentSnapshots.values.forEach { visit("", it) }
                    if (call.name == "list_agents") {
                        return AgentModelClient.ToolResult(JSONObject().put("ok", true).put("agents", JSONArray(
                            tree.map { (path, node) -> JSONObject().put("name", path).put("status", node.status)
                                .put("description", node.description).put("model", node.model)
                                .put("depth", node.depth).put("rounds", node.rounds).put("max_steps", node.maxSteps)
                            },
                        )).toString())
                    }
                    val agentName = args.optString("agent", args.optString("name")).trim()
                    val target = tree[agentName]
                    if ('/' in agentName && target?.isActive == true && call.name in setOf("send_message", "interrupt_agent")) {
                        val message = args.optString("message").trim()
                        require(call.name != "send_message" || (message.isNotEmpty() && message.length <= 8000)) { "补充指令长度应在 1–8000 字符内" }
                        val accepted = if (call.name == "send_message") {
                            SubagentSessionStore.steerSubagent(request.runId, target.parentToolCallId, message)
                        } else SubagentSessionStore.cancelSubagentByUser(request.runId, target.parentToolCallId, target.subagentId)
                        if (accepted) return AgentModelClient.ToolResult(JSONObject().put("ok", true)
                            .put("agent", agentName).put("accepted", true).toString())
                    }
                    val control = mailbox.control(call.name, args)
                    if (call.name != "send_message" || JSONObject(control).optString("code") != "AGENT_IDLE") {
                        return AgentModelClient.ToolResult(control)
                    }
                    val name = args.optString("agent", args.optString("name")).trim()
                    val previous = backgroundCalls[name] ?: return AgentModelClient.ToolResult(control)
                    val next = JSONObject(previous.argumentsJson)
                    next.remove("fork")
                    next.remove("provider")
                    next.remove("model")
                    next.remove("reasoning_effort")
                    next.put("resume", name).put("prompt", args.optString("message"))
                    return dispatchSubagent(previous.copy(id = call.id,
                        round = call.round, name = AgentSubagentToolCatalog.TOOL_NAME, argumentsJson = next.toString()))
                }
                if (!args.optBoolean("background")) return subagentExecutor.execute(call.round, call)
                val resumeId = args.optString("resume").trim()
                val name = resumeId.ifEmpty {
                    args.optString("name").trim().ifEmpty {
                        "bg-" + java.util.UUID.randomUUID().toString().take(20)
                    }
                }
                if (args.optString("prompt").isBlank() || args.optString("description").isBlank()) {
                    return AgentModelClient.ToolResult(JSONObject().put("ok", false)
                        .put("code", "INVALID_ARGUMENTS").put("message", "prompt 和 description 不能为空").toString())
                }
                args.put("name", name)
                val childCall = call.copy(id = java.util.UUID.randomUUID().toString(), argumentsJson = args.toString())
                val forkSeed = if (args.optBoolean("fork")) forkHistoryProviderRef.get().invoke() else null
                val queued = (SubagentActivitySnapshot.initialFromArguments(args.toString()) ?: SubagentActivitySnapshot())
                    .copy(subagentId = name, parentRunId = request.runId, parentToolCallId = childCall.id,
                        sessionScopeKey = browserKey, status = SubagentActivitySnapshot.STATUS_QUEUED)
                backgroundOrigins[childCall.id] = call
                val previousSnapshot = subagentSnapshots.put(name, queued)
                var pendingBinding: SubagentSessionStore.PendingRegistration? = null
                val result = mailbox.start(name, resume = resumeId.isNotEmpty(), onAdmitted = { controller ->
                    pendingBinding = SubagentSessionStore.registerPending(request.runId, childCall.id, name, browserKey, controller)
                    controller.register { pendingBinding?.close() }
                }) { controller ->
                    val completed = try {
                        subagentExecutor.execute(call.round, childCall, controller, forkSeed)
                    } catch (e: Exception) {
                        AgentModelClient.ToolResult(JSONObject().put("ok", false)
                            .put("code", if (controller.isCancelled) "SUBAGENT_CANCELLED" else "SUBAGENT_FAILED")
                            .put("message", e.message ?: "子任务未能启动").toString())
                    }
                    val payload = JSONObject(completed.content)
                    val userStopped = pendingBinding?.handle?.userCancelled?.get() == true
                    if (userStopped) {
                        payload.put("ok", false).put("code", "SUBAGENT_STOPPED_BY_USER")
                            .put("stop_reason", SubagentActivitySnapshot.STOP_USER_CANCELLED)
                            .put("next_step", "用户已停止此子任务，请结合已有结果回复，未经用户再次要求不要自动重启。")
                    }
                    val terminal = SubagentActivitySnapshot.decode(completed.command)
                        ?: queued.copy(status = if (controller.isCancelled) SubagentActivitySnapshot.STATUS_CANCELLED
                            else SubagentActivitySnapshot.STATUS_FAILED, error = payload.optString("message"),
                            stopReason = if (userStopped) SubagentActivitySnapshot.STOP_USER_CANCELLED else "")
                    subagentSnapshots[name] = terminal
                    // Progress is transient in recovery archives. Persist the final snapshot as a tool completion.
                    acceptEvent(session, AgentEvent.ToolFinished(
                        round = call.round, toolCallId = call.id, name = AgentSubagentToolCatalog.TOOL_NAME,
                        resultSummary = if (payload.optBoolean("ok")) "子任务已完成"
                            else payload.optString("message").ifBlank { payload.optString("code") },
                        imageCount = 0, imageBytes = 0, success = payload.optBoolean("ok"),
                        command = terminal.encodeForWire(),
                    ), archivedEvents, entrySurfaceGuard, checkpointRecorder)
                    backgroundOrigins.remove(childCall.id)
                    pendingBinding?.close()
                    payload.toString()
                }
                if (!JSONObject(result).optBoolean("ok")) {
                    backgroundOrigins.remove(childCall.id)
                    subagentSnapshots.compute(name) { _, current -> if (current === queued) previousSnapshot else current }
                    return AgentModelClient.ToolResult(result)
                }
                backgroundCalls[name] = call.copy(argumentsJson = args.toString())
                return AgentModelClient.ToolResult(result, command = queued.encodeForWire())
            }

            val baseRunToolExecutor = AgentModelClient.ToolExecutor { call ->
                if (call.name in ImageGenToolCatalog.names) {
                    if (!Prefs.isToolEnabled(call.name)) {
                        AgentModelClient.ToolResult(
                            JSONObject()
                                .put("ok", false)
                                .put("code", "TOOL_DISABLED")
                                .put("message", "工具 ${call.name} 已在工具列表中关闭，本次未执行")
                                .toString(),
                        )
                    } else {
                        imageGenToolExecutor.execute(call)
                    }
                } else if (call.name in ScheduledTaskToolCatalog.manageNames) {
                    scheduledToolExecutor.executeManage(call)
                } else if (call.name in ScheduledTaskToolCatalog.selfRunNames) {
                    scheduledToolExecutor.executeSelfRun(call)
                } else if (scheduledRunContext != null &&
                    !scheduledRunContext.capabilities.guiTools &&
                    AgentToolRequirements.requiresGuiControl(call.name)
                ) {
                    AgentModelClient.ToolResult(
                        JSONObject()
                            .put("ok", false)
                            .put("code", "GUI_DISABLED_IN_SCHEDULED_TASK")
                            .put("message", "当前定时任务未开启应用界面（GUI）操作权限，本次未执行")
                            .toString(),
                    )
                } else if (call.name in AgentSubagentToolCatalog.names) {
                    if (!subagentAllowed()) {
                        AgentModelClient.ToolResult(
                            JSONObject()
                                .put("ok", false)
                                .put("code", "SUBAGENT_DISABLED")
                                .put("message", "子智能体权限已关闭")
                                .toString(),
                        )
                    } else {
                        dispatchSubagent(call)
                    }
                } else if (call.name == AgentConversationToolCatalog.READ_HISTORY && historyTool != null) {
                    historyTool.execute(call)
                } else if (call.name in CharacterMemoryTools.NAMES && characterMemoryTools != null) {
                    if (!Prefs.isToolEnabled(call.name)) {
                        AgentModelClient.ToolResult(
                            JSONObject()
                                .put("ok", false)
                                .put("code", "TOOL_DISABLED")
                                .put("message", "工具 ${call.name} 已在工具列表中关闭，本次未执行")
                                .toString(),
                        )
                    } else {
                        characterMemoryTools.execute(call)
                    }
                } else routingExecutor.execute(call).also { result ->
                    if (call.name == "memory_write" || call.name == AgentMindToolCatalog.UPDATE) {
                        runCatching { JSONObject(result.content) }.getOrNull()
                            ?.takeIf { it.optBoolean("ok") && (call.name == "memory_write" || it.optString("volume") == "memory") }
                            ?.let { ConversationMemoryPins.recordOwnWrite(conversationId, it.optString("revision")) }
                    }
                }
            }
            val activePulseGate = pulseGate
            val runToolExecutor = if (activePulseGate != null) {
                AgentModelClient.ToolExecutor { call ->
                    activePulseGate.executeThroughGate(call, baseRunToolExecutor::execute)
                }
            } else {
                baseRunToolExecutor
            }
            val effectivePrompt = expandComposerDirectivesPrompt(
                request = request,
                directives = trustedDirectives,
                currentConversationId = conversationId,
                modelContextWindowTokens = contextWindow,
                skillIndexService = skillIndexService,
                skillLoader = skillLoader,
                availableSkillIds = skillContext.installedSkills.mapTo(mutableSetOf()) { it.id },
                mcpSnapshot = mcpSnapshot,
                isRoleplay = roleplayContext != null,
            )
            AgentSessionContextCache.shared.bindCacheDir(appContext.cacheDir)
            val codingBackend = CodingAgentBackend.fromId(uiPayload?.codingAgent)
            // 对话切到 Codex Agent 主机：消息直接交远程 Codex 执行（ssh exec
            // 启动/复用会话，工作目录为该主机保存目录），不经本机模型转发，
            // 省一轮模型输入。未装/未连/运行报错都如实抛给界面，不假装成功；
            // 切回本机或其它连接方式的主机即恢复模型对话。
            val remoteCodexHost = sshRemoteHost?.takeIf {
                it.connectionMode == SshConnectionMode.CODEX_AGENT &&
                    codingBackend == null &&
                    request.operation == AgentRuntimeWire.OP_CHAT &&
                    scheduledRunContext == null &&
                    !isMindPulseRun
            }
            val completedResponse = if (remoteCodexHost != null) {
                check(request.images.isEmpty()) { "远程 Codex 目前支持文本消息" }
                check(Prefs.chatPermissionMode() == ChatPermissionMode.FULL) {
                    "远程 Codex 仅「完全访问」权限档可用，请在输入栏切换权限档位"
                }
                fun publish(event: AgentEvent) {
                    timing.accept(event)
                    acceptEvent(session, event, archivedEvents, entrySurfaceGuard, checkpointRecorder)
                }
                val traceFormatter = io.github.mangi.eta.agent.model.format.AgentTraceFormatter()
                val remoteEvents = RemoteCodexEvents(::publish, traceFormatter::redactTextForDisplay)
                publish(AgentEvent.ToolStarted(1, "ssh-codex", "ssh_codex", remoteCodexHost.name))
                val codexResult = SshAgentTools.runRemoteCodex(
                    context = appContext,
                    host = remoteCodexHost,
                    prompt = effectivePrompt,
                    sessionKey = "chat:" + (conversationId ?: request.effectiveModelSessionId),
                    timeoutSeconds = 1_800,
                    shouldCancel = { runController.isCancelled },
                    onItem = remoteEvents::accept,
                )
                publish(
                    AgentEvent.ToolFinished(
                        1, "ssh-codex", "ssh_codex",
                        if (codexResult.ok) {
                            "远程 Codex 已完成" + if (codexResult.resumed) "（复用会话）" else ""
                        } else {
                            codexResult.errorMessage ?: codexResult.errorCode ?: "远程 Codex 执行失败"
                        },
                        0, 0, codexResult.ok,
                    ),
                )
                if (!codexResult.ok) {
                    throw IllegalStateException(
                        codexResult.errorMessage ?: "远程 Codex 执行失败（${codexResult.errorCode}）",
                    )
                }
                if (codexResult.inputTokens != null || codexResult.outputTokens != null) {
                    publish(
                        AgentEvent.UsageReceived(
                            round = 1,
                            usage = AgentTokenUsage(
                                inputTokens = codexResult.inputTokens,
                                cachedTokens = codexResult.cachedTokens,
                                outputTokens = codexResult.outputTokens,
                            ),
                        ),
                    )
                }
                AgentModelClient.ModelResponse.Text(content = codexResult.text, transcript = listOf(
                    AgentModelClient.ConversationMessage(role = "assistant", content = codexResult.text)
                ))
            } else if (codingBackend != null && request.operation == AgentRuntimeWire.OP_CHAT) {
                check(request.config.terminalTools && currentPermissions().terminalTools) { "请先开启终端工具权限" }
                check(request.images.isEmpty()) { "编程代理目前支持文本消息" }
                check(io.github.mangi.eta.config.Prefs.chatPermissionMode() != io.github.mangi.eta.config.ChatPermissionMode.READ_ONLY) { "当前权限档位禁止调用终端" }
                fun publish(event: AgentEvent) {
                    timing.accept(event)
                    acceptEvent(session, event, archivedEvents, entrySurfaceGuard, checkpointRecorder)
                }
                val kind = AgentEvent.AssistantBlockKind.TEXT
                val tools = mutableMapOf<String, String>()
                publish(AgentEvent.AssistantBlockStart(1, kind, 0))
                val reply = runCodingAgent(
                    appContext, executor.terminalExecutionContext, codingBackend, conversationId ?: request.effectiveModelSessionId,
                    request.history, effectivePrompt, runController,
                    onText = { delta -> publish(AgentEvent.AssistantBlockDelta(1, kind, 0, delta.length, delta)) },
                    onTool = { id, name, status ->
                        if (id.isNotBlank()) {
                            val label = name.ifBlank { tools[id] ?: codingBackend.label }
                            if (tools.putIfAbsent(id, label) == null) publish(AgentEvent.ToolStarted(1, id, label, ""))
                            if (status == "completed" || status == "failed") {
                                publish(AgentEvent.ToolFinished(1, id, label, status, 0, 0, status == "completed"))
                            }
                        }
                    },
                )
                publish(AgentEvent.AssistantBlockEnd(1, kind, 0, contentChars = reply.length))
                AgentModelClient.ModelResponse.Text(content = reply, transcript = listOf(
                    AgentModelClient.ConversationMessage(role = "assistant", content = reply)
                ))
            } else AgentModelClient.complete(
                config = request.config,
                sessionId = request.effectiveModelSessionId,
                sessionCache = AgentSessionContextCache.shared,
                operationId = request.runId,
                initialUserMessageId = uiPayload?.promptMessageId(request.runId) ?: "user-${request.runId}",
                initialSupplementIndex = uiPayload?.lastSupplementIndex ?: 0,
                roleplayContext = roleplayContext,
                rewriteReply = request.operation == AgentRuntimeWire.OP_REWRITE_REPLY,
                compactOnly = request.operation == AgentRuntimeWire.OP_COMPACT,
                onContextSnapshot = { snapshot ->
                    // 压缩会把历史里的记忆写入摘要掉，下一轮需要重新注入最新记忆。
                    ConversationMemoryPins.forget(conversationId)
                    val committed = snapshot.copy(operationId = request.runId)
                    AgentRunCheckpointStore.saveContext(appContext, request.runId, committed)
                    session.updateContext(committed)
                },
                onTranscript = { transcript ->
                    AgentRunCheckpointStore.saveTranscript(appContext, request.runId, transcript)
                    session.updateTranscript(transcript)
                },
                capabilitiesProvider = { AgentToolCapabilities.capture(appContext) },
                prompt = effectivePrompt,
                assistantScreenContext = request.assistantScreenContext,
                extraSystemContext = extraSystemContext,
                deviceProfile = deviceProfile,
                toolFilter = scheduledToolFilter,
                maxRounds = if (isMindPulseRun) MindDeepResearchRunner.MAX_RESEARCH_ROUNDS else null,
                repeatToolBreakerEnabled = isMindPulseRun,
                subagentsDigestProvider = {
                    SubagentSessionStore.formatCompactionDigest(appContext, browserKey)
                },
                backgroundResultsProvider = { waitForAll -> mailbox.drain(waitForAll) },
                onForkHistoryProviderReady = { provider ->
                    forkHistoryProviderRef.set(provider)
                },
                toolExecutor = runToolExecutor,
                images = request.images,
                history = request.history,
                runController = runController,
                skillContext = skillContext,
                memoryContext = memoryContext,
                additionalTools = runTools,
                executionContext = executor.terminalExecutionContext,
            ) { event ->
                timing.accept(event)
                acceptEvent(
                    session,
                    event,
                    archivedEvents,
                    entrySurfaceGuard,
                    checkpointRecorder,
                )
            }
            response = completedResponse
            AgentRuntimeWire.RunResult(
                runId = request.runId,
                ok = true,
                content = completedResponse.content,
                reasoningContent = completedResponse.reasoningContent,
                transcript = completedResponse.transcript,
                contextSnapshot = completedResponse.contextSnapshot?.copy(operationId = request.runId),
                operation = request.operation,
                rewriteTargetMessageId = request.rewriteTargetMessageId,
            )
        } catch (throwable: Throwable) {
            // 失败时历史是否完整落盘不确定，放弃固定的记忆快照；记忆未变时重新注入的内容逐字节相同。
            ConversationMemoryPins.forget(memoryConversationId)
            cancelled = runController.isCancelled || throwable is AgentRunCancelledException
            val modelFailure = throwable as? AgentModelExecutionException
            val message = if (cancelled) {
                AppStrings.get(R.string.runtime_err_stopped, "已停止")
            } else {
                throwable.message ?: throwable.javaClass.simpleName
            }
            if (cancelled) {
                AndroidAgentLogger.info("Agent runtime stopped")
            } else {
                val requestFailure = modelFailure?.cause as? AgentModelFailure
                AndroidAgentLogger.error(
                    "Agent runtime failed: type=${throwable.safeLogType()}, " +
                        "model_code=${requestFailure?.code.orEmpty()}, " +
                        "cause_type=${requestFailure?.cause?.safeLogType().orEmpty()}"
                )
                val event = AgentEvent.RunFailed(message)
                runCatching {
                    acceptEvent(
                        session,
                        event,
                        archivedEvents,
                        entrySurfaceGuard,
                        checkpointRecorder,
                    )
                }.onFailure { checkpointFailure ->
                    AndroidAgentLogger.error(
                        "Agent runtime failure checkpoint failed: " +
                            "type=${checkpointFailure.safeLogType()}"
                    )
                    session.emit(event)
                }
            }
            AgentRuntimeWire.RunResult(
                runId = request.runId,
                ok = false,
                content = "",
                error = message,
                reasoningContent = modelFailure?.reasoningContent.orEmpty(),
                transcript = modelFailure?.transcript.orEmpty(),
                contextSnapshot = modelFailure?.contextSnapshot?.copy(operationId = request.runId) ?: session.contextSnapshot,
                operation = request.operation,
                rewriteTargetMessageId = request.rewriteTargetMessageId,
            )
        } finally {
            // 先标记收尾，再释放 GUI 控制权，防止释放胶囊到 session.complete 落盘之间出现灵动岛误提升空窗。
            try {
                onFinalizing()
            } catch (_: Exception) {
                // 收尾标记失败不影响后续资源释放。
            }
            runCatching { subagentMailbox?.close() }
            runCatching { toolsBinding?.close() }
            runCatching { toolExecutor?.close() }
            runCatching { guiRun?.close() }
            runCatching { browserBinding?.close() }
            disposableBrowserKey?.let { key ->
                runCatching { BrowserSessionRegistry.requestRemove(key) }
            }
            isolatedProactiveBrowser?.let { sessionToDispose ->
                proactiveBrowserDisposeRequested.set(true)
                runCatching {
                    Handler(Looper.getMainLooper()).post {
                        runCatching {
                            if (sessionToDispose.releaseIdlePage(dispose = true)) {
                                io.github.mangi.eta.agent.browser.BrowserWebViewController
                                    .clearIsolatedProfileData(ProactiveActionGate.ISOLATED_BROWSER_PROFILE)
                            }
                        }
                    }
                }
            }
        }

        if (cancelled && session.isTerminal) {
            runCatching {
                persistArtifacts(snapshotRequest(request), result, snapshotArchivedEvents(archivedEvents))
            }.onFailure { throwable ->
                AndroidAgentLogger.error(
                    "Agent runtime cancelled result persistence failed: " +
                        "type=${throwable.safeLogType()}"
                )
            }
            return Outcome(
                result = result,
                entrySurfaceGuard = entrySurfaceGuard,
                shouldUpdateHost = true,
            )
        }

        val completedRequest = runCatching { snapshotRequest(request) }
            .getOrElse { throwable ->
                AndroidAgentLogger.error(
                    "Agent runtime request snapshot failed: type=${throwable.safeLogType()}"
                )
                request
            }
            .let { snapped ->
                val gate = pulseGate
                if (gate != null) enrichPulseArchivePayload(snapped, gate) else snapped
            }
        val committed = session.complete(result) {
            runCatching { checkpointRecorder?.seal() }
                .onFailure { throwable ->
                    AndroidAgentLogger.error(
                        "Agent runtime checkpoint seal failed: type=${throwable.safeLogType()}"
                    )
                }
            runCatching { persistArtifacts(completedRequest, result, snapshotArchivedEvents(archivedEvents)) }
                .onFailure { throwable ->
                    AndroidAgentLogger.error(
                        "Agent runtime artifact persistence failed: type=${throwable.safeLogType()}"
                    )
                }
        }
        return Outcome(
            result = result,
            entrySurfaceGuard = entrySurfaceGuard,
            completedRequest = completedRequest.takeIf { committed },
            response = response.takeIf { committed },
            shouldUpdateHost = committed,
        )
    }

    private fun acceptEvent(
        session: AgentRuntimeSession,
        event: AgentEvent,
        archivedEvents: MutableList<AgentEvent>?,
        entrySurfaceGuard: EntrySurfaceGuard?,
        checkpointRecorder: AgentRunCheckpointRecorder?,
    ) {
        checkpointRecorder?.accept(event)
        if (!session.emit(event)) return
        // 多 Subagent 并发会跨线程回调 acceptEvent；只缓存可落盘事件，避免瞬态进度堆积内存。
        if (archivedEvents != null) {
            event.recoveryProjection()?.let { durable ->
                synchronized(archivedEvents) {
                    archivedEvents.add(durable)
                }
            }
        }
        if (event is AgentEvent.ModelRetryScheduled) {
            AndroidAgentLogger.warn("Agent runtime event: ${event.toLogLine()}")
        } else if (event !is AgentEvent.AssistantBlockDelta) {
            AndroidAgentLogger.debug { "Agent runtime event: ${event.toLogLine()}" }
        }
        runCatching { onAcceptedEvent(event, entrySurfaceGuard) }
            .onFailure { throwable ->
                AndroidAgentLogger.warnThrottled("runtime_event_projection_failed") {
                    "Agent runtime event projection failed: type=${throwable.safeLogType()}"
                }
            }
    }

    private fun snapshotArchivedEvents(archivedEvents: MutableList<AgentEvent>?): List<AgentEvent> {
        if (archivedEvents == null) return emptyList()
        return synchronized(archivedEvents) { archivedEvents.toList() }
    }

    private fun expandComposerDirectivesPrompt(
        request: AgentRuntimeWire.RunRequest,
        directives: AgentComposerDirectives,
        currentConversationId: String?,
        modelContextWindowTokens: Int?,
        skillIndexService: SkillIndexService,
        skillLoader: SkillLoader,
        availableSkillIds: Set<String>,
        mcpSnapshot: McpRunSnapshot,
        isRoleplay: Boolean,
    ): String {
        if (directives.isEmpty) return request.prompt
        val enabledMcpServers: List<McpServerSetting> by lazy {
            runBlocking {
                runCatching { McpServerRepository.enabledServers() }
                    .onFailure { throwable ->
                        AndroidAgentLogger.warnThrottled("composer_mcp_servers_lookup_failed") {
                            "Enabled MCP servers lookup failed: type=${throwable.safeLogType()}"
                        }
                    }
                    .getOrDefault(emptyList())
            }
        }
        return AgentComposerPromptExpander.expand(
            basePrompt = request.prompt,
            directives = directives,
            resolveSkill = { skillId ->
                val entry = runCatching { skillIndexService.findInstalledSkill(skillId) }
                    .onFailure { throwable ->
                        AndroidAgentLogger.warnThrottled("composer_explicit_skill_lookup_failed") {
                            "Explicit skill lookup failed: type=${throwable.safeLogType()}"
                        }
                    }
                    .getOrNull()
                when {
                    entry == null || !entry.installed || !entry.enabled ->
                        AgentComposerPromptExpander.ExplicitSkillResolution.Unavailable(
                            skillId = skillId,
                            reasonCode = "not_found_or_disabled",
                        )
                    !SkillCompatibilityChecker.evaluate(entry).available || entry.id !in availableSkillIds ->
                        AgentComposerPromptExpander.ExplicitSkillResolution.Unavailable(
                            skillId = entry.id,
                            reasonCode = "incompatible",
                        )
                    else -> {
                        val loaded = runCatching {
                            skillLoader.load(entry, "user explicit skill invocation")
                        }.onFailure { throwable ->
                            AndroidAgentLogger.warnThrottled("composer_explicit_skill_load_failed") {
                                "Explicit skill load failed: type=${throwable.safeLogType()}"
                            }
                        }.getOrNull()
                        if (loaded == null) {
                            AgentComposerPromptExpander.ExplicitSkillResolution.Unavailable(
                                skillId = entry.id,
                                reasonCode = "load_failed",
                            )
                        } else {
                            AgentComposerPromptExpander.ExplicitSkillResolution.Loaded(
                                skillId = entry.id,
                                name = entry.name,
                                source = entry.source,
                                bodyMarkdown = loaded.bodyMarkdown,
                                rootPath = entry.rootPath,
                                skillFilePath = entry.skillFilePath,
                                scriptsDir = loaded.scriptsDir,
                                assetsDir = loaded.assetsDir,
                                references = loaded.loadedReferences,
                            )
                        }
                    }
                }
            },
            readMindVault = { target ->
                runCatching {
                    when (target) {
                        AgentMindVaultTarget.Memory ->
                            MindVaultRepository.snapshot(appContext, MindVolume.MEMORY).content
                        AgentMindVaultTarget.Focus ->
                            MindVaultRepository.snapshot(appContext, MindVolume.FOCUS).content
                        AgentMindVaultTarget.Rapport ->
                            MindVaultRepository.snapshot(appContext, MindVolume.RAPPORT).content
                        is AgentMindVaultTarget.Brief ->
                            MindVaultRepository.readBrief(appContext, target.slug)?.content
                    }
                }.onFailure { throwable ->
                    AndroidAgentLogger.warnThrottled("composer_mind_vault_read_failed") {
                        "Mind vault context reference read failed: type=${throwable.safeLogType()}"
                    }
                }.getOrNull()
            },
            isRoleplay = isRoleplay,
            resolveMcpHint = { hint ->
                resolveMcpHintAgainstEnabledServers(
                    hint = hint,
                    enabledServers = enabledMcpServers,
                    snapshot = mcpSnapshot,
                )
            },
            resolveConversation = { targetId ->
                val stored = loadStoredConversation(targetId)
                if (stored == null) {
                    AgentComposerPromptExpander.ConversationResolution.NotFound(targetId)
                } else {
                    buildConversationResolution(
                        conversationId = stored.conversationId,
                        title = stored.title,
                        messages = stored.messages,
                        isTargetRoleplay = stored.isRoleplay,
                    )
                }
            },
            modelContextWindowTokens = modelContextWindowTokens,
            currentConversationId = currentConversationId,
        )
    }

    private data class StoredConversationRecord(
        val conversationId: String,
        val title: String,
        val messages: List<AgentModelClient.ConversationMessage>,
        val isRoleplay: Boolean,
    )

    private fun loadStoredConversation(targetConversationId: String): StoredConversationRecord? {
        val cleanId = targetConversationId.trim()
        if (cleanId.isEmpty() || cleanId.length > 128) return null
        return runBlocking {
            runCatching {
                val dao = EtaDatabase.get(appContext).conversationDao()
                val metadata = dao.conversationMetadataRow(cleanId) ?: return@runCatching null
                val checkpoint = dao.contextCheckpoint(cleanId)
                val transcript = runCatching {
                    AgentConversationCodec.decodeTranscript(checkpoint?.journalJson)
                }.getOrDefault(emptyList())
                    .ifEmpty {
                        runCatching {
                            AgentConversationCodec.decodeTranscript(checkpoint?.historyJson)
                        }.getOrDefault(emptyList())
                    }
                    .ifEmpty {
                        dao.messagesPage(cleanId, limit = 500, offset = 0).mapNotNull { row ->
                            if (row.type != "user" && row.type != "assistant") return@mapNotNull null
                            if (row.content.isBlank()) return@mapNotNull null
                            AgentModelClient.ConversationMessage(
                                role = row.type,
                                content = row.content,
                                messageId = row.id,
                            )
                        }
                    }
                StoredConversationRecord(
                    conversationId = metadata.id,
                    title = metadata.title,
                    messages = transcript,
                    isRoleplay = metadata.roleplayJson.isNotBlank(),
                )
            }.onFailure { throwable ->
                AndroidAgentLogger.warnThrottled("runtime_cross_conversation_load_failed") {
                    "Cross-conversation history load failed: type=${throwable.safeLogType()}"
                }
            }.getOrNull()
        }
    }

    private fun enrichPulseArchivePayload(
        request: AgentRuntimeWire.RunRequest,
        gate: ProactiveActionGate,
    ): AgentRuntimeWire.RunRequest {
        val handoff = request.handoff ?: return request
        val payload = AgentExternalArchivePayload.from(handoff.payload) ?: return request
        val briefSlug = gate.writtenBriefSlug ?: payload.briefSlug
        val proposal = gate.pendingProposal?.let { prop ->
            if (prop.evidenceBriefSlug == null && briefSlug != null) {
                prop.copy(evidenceBriefSlug = briefSlug)
            } else {
                prop
            }
        }
        val pendingJson = proposal?.encode() ?: payload.pendingActionJson
        if (briefSlug == payload.briefSlug && pendingJson == payload.pendingActionJson) {
            return request
        }
        val updated = payload.copy(
            briefSlug = briefSlug,
            pendingActionJson = pendingJson,
        )
        return request.copy(
            handoff = handoff.copy(payload = updated.toJson()),
        )
    }

    companion object {
        /**
         * 仅信任来自 Eta UI（`AGENT_UI_HANDOFF_SOURCE`）的正常对话请求；
         * 其他来源或非对话操作一律忽略结构化指令，防止伪造注入。
         */
        internal fun resolveTrustedComposerDirectives(
            request: AgentRuntimeWire.RunRequest,
        ): AgentComposerDirectives {
            if (request.operation != AgentRuntimeWire.OP_CHAT) return AgentComposerDirectives.EMPTY
            val handoff = request.handoff
                ?.takeIf { it.source == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE }
                ?: return AgentComposerDirectives.EMPTY
            val uiPayload = AgentUiHandoffPayload.from(handoff.payload)
            return AgentComposerDirectives.merge(
                primary = AgentComposerDirectives(
                    explicitSkillIds = request.explicitSkillIds,
                    contextReferences = request.contextReferences,
                ),
                secondary = AgentComposerDirectives(
                    explicitSkillIds = uiPayload.explicitSkillIds,
                    contextReferences = uiPayload.contextReferences,
                ),
            )
        }

        /**
         * 将前端传入的 [AgentContextReference.McpHint] 对照真实已启用的 MCP 服务器列表校验：
         * 仅放行已启用服务器及其已启用工具，绝不信任未启用或伪造的 ID，且不透出 URL 或凭据。
         */
        internal fun resolveMcpHintAgainstEnabledServers(
            hint: AgentContextReference.McpHint,
            enabledServers: List<McpServerSetting>,
            snapshot: McpRunSnapshot = McpRunSnapshot.EMPTY,
        ): AgentComposerPromptExpander.McpHintResolution {
            val server = enabledServers.firstOrNull { it.enabled && it.id == hint.serverId }
                ?: return AgentComposerPromptExpander.McpHintResolution.Unavailable(
                    serverId = hint.serverId,
                    reasonCode = "server_not_enabled",
                )
            val activeToolNames = server.activeTools.map { it.name }
            if (activeToolNames.isEmpty()) {
                return AgentComposerPromptExpander.McpHintResolution.Unavailable(
                    serverId = server.id,
                    reasonCode = "no_enabled_tools",
                )
            }
            val modelToolNamesByRaw = snapshot.tools
                .asSequence()
                .filter { it.server.id == server.id }
                .associate { it.definition.name to it.modelName }
            val requestedTool = hint.toolName?.trim()?.takeIf { it.isNotEmpty() }
            if (requestedTool != null) {
                if (requestedTool !in activeToolNames) {
                    return AgentComposerPromptExpander.McpHintResolution.Unavailable(
                        serverId = server.id,
                        reasonCode = "tool_not_enabled",
                    )
                }
                return AgentComposerPromptExpander.McpHintResolution.Resolved(
                    serverId = server.id,
                    serverName = server.name,
                    targetToolName = requestedTool,
                    targetModelToolName = modelToolNamesByRaw[requestedTool],
                    usesCatalogMode = snapshot.usesCatalogMode,
                )
            }
            return AgentComposerPromptExpander.McpHintResolution.Resolved(
                serverId = server.id,
                serverName = server.name,
                enabledToolNames = activeToolNames,
                enabledModelToolNames = modelToolNamesByRaw,
                usesCatalogMode = snapshot.usesCatalogMode,
            )
        }

        internal fun buildConversationResolution(
            conversationId: String,
            title: String,
            messages: List<AgentModelClient.ConversationMessage>,
            isTargetRoleplay: Boolean = false,
        ): AgentComposerPromptExpander.ConversationResolution.Found {
            val excerpts = messages.mapIndexedNotNull { index, item ->
                if (item.role != "user" && item.role != "assistant") return@mapIndexedNotNull null
                val plainText = when (val parsed = runCatching { AgentConversationCodec.toAgentMessage(item) }.getOrNull()) {
                    is AgentMessage.User -> parsed.plainText("\n")
                    is AgentMessage.Assistant -> parsed.textContent
                    else -> item.content
                }.trim()
                if (plainText.isEmpty()) return@mapIndexedNotNull null
                val isCheckpoint = item.contextSummary || item.compactionArchiveId.isNotBlank()
                AgentComposerPromptExpander.ConversationTurnExcerpt(
                    index = index,
                    role = item.role,
                    content = plainText,
                    isCheckpoint = isCheckpoint,
                )
            }
            return AgentComposerPromptExpander.ConversationResolution.Found(
                conversationId = conversationId,
                title = title,
                messages = excerpts,
                totalMessages = messages.size,
                isTargetRoleplay = isTargetRoleplay,
            )
        }

        internal fun shouldDisposeBrowserSessionOnFinish(
            handoff: AgentRuntimeWire.EntryHandoff?,
            browserKey: String,
            scheduledRunContext: ScheduledTaskRunContext?,
        ): Boolean =
            browserKey.startsWith("run:") ||
                handoff?.source == AgentRuntimeWire.ETA_MIND_PULSE_HANDOFF_SOURCE ||
                scheduledRunContext?.sessionMode == ScheduledTaskSessionMode.ISOLATED

        internal fun supportsHistoryTool(operation: String): Boolean =
            operation == AgentRuntimeWire.OP_CHAT || operation == AgentRuntimeWire.OP_COMPACT

        internal fun buildRunTools(
            mcpTools: JSONArray,
            pluginTools: JSONArray = JSONArray(),
            subagentAllowed: Boolean,
            includeHistoryTool: Boolean,
            includeCharacterMemoryTools: Boolean,
            isToolEnabled: (String) -> Boolean = Prefs::isToolEnabled,
            includeScheduledManageTool: Boolean = false,
            includeScheduledSelfRunTools: Boolean = false,
            includeImageGenTool: Boolean = false,
            subagentSettings: SubagentSettings = SubagentSettings(),
        ): JSONArray = JSONArray(mcpTools.toString()).also { tools ->
            for (index in 0 until pluginTools.length()) {
                pluginTools.opt(index)?.let(tools::put)
            }
            if (subagentAllowed) AgentSubagentToolCatalog.appendSchemas(tools, subagentSettings)
            if (includeHistoryTool) tools.put(AgentConversationToolCatalog.schema())
            if (includeScheduledManageTool) ScheduledTaskToolCatalog.appendManageTool(tools)
            if (includeScheduledSelfRunTools) ScheduledTaskToolCatalog.appendSelfRunTools(tools)
            if (includeImageGenTool) ImageGenToolCatalog.appendTo(tools)
            if (includeCharacterMemoryTools) {
                val temp = JSONArray().also(CharacterMemoryTools::appendSchemas)
                for (index in 0 until temp.length()) {
                    val schema = temp.getJSONObject(index)
                    val name = schema.getJSONObject("function").getString("name")
                    if (isToolEnabled(name)) {
                        tools.put(schema)
                    }
                }
            }
        }
    }
}

/** 对话归属主机的解析结果：已落盘（hostId 可为 null=本机）与尚未落盘需兜底。 */
private sealed interface ConversationHostResolution {
    data class Stored(val hostId: String?) : ConversationHostResolution
    data object Unstored : ConversationHostResolution
}
