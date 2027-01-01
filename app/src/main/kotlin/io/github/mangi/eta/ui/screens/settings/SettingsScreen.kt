package io.github.mangi.eta.ui.screens.settings

import com.itos.coui.icons.CouiIcons
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.accessibility.AccessibilityProtectionClient
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.agent.voice.AssistantControlClient
import io.github.mangi.eta.agent.voice.AssistantRoleHelper
import io.github.mangi.eta.config.PowerAssistantTarget
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.components.glassSurface
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.mind.MindMarkdownStructuredCodec
import io.github.mangi.eta.data.mind.MindSettings
import io.github.mangi.eta.data.mind.MindVaultRepository
import io.github.mangi.eta.data.mind.MindVolume
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.SimpleModeModule
import io.github.mangi.eta.data.model.StartupConversationMode
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.data.update.AppLatestRelease
import io.github.mangi.eta.data.update.AppUpdateChecker
import io.github.mangi.eta.ui.state.EnhancementSettingsHistory
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.LanguagePreference
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.AgentModelPickerProjector
import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.setValue

@Composable
private fun SettingsIcon(icon: ImageVector) {
    Image(imageVector = icon, contentDescription = null, modifier = Modifier.padding(end = 12.dp).size(22.dp))
}

@Composable
private fun SettingsIcon(symbol: VariableSymbol, color: Color) {
    Image(
        painter = rememberSymbolPainter(symbol),
        contentDescription = null,
        modifier = Modifier.padding(end = 12.dp).size(22.dp),
        colorFilter = ColorFilter.tint(color),
    )
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp)
            .glassSurface(),
        colors = CardDefaults.defaultColors(color = androidx.compose.ui.graphics.Color.Transparent),
    ) {
        content()
    }
}

private data class SettingsSystemStatus(
    val accessibilityGranted: Boolean = false,
    val accessibilityProtectionEnabled: Boolean = false,
    val activeFocusCount: Int = 0,
)

@Volatile
private var cachedSettingsSystemStatus: SettingsSystemStatus? = null

/**
 * 模块配置界面。
 *
 * 开关默认值由 [Prefs.Keys.BOOLEAN_DEFAULTS] 统一定义。Eta Runtime 自己消费的开关写入
 * App 本地配置；仅 Hook 消费的开关通过 RemotePreferences 提交到 LSPosed。
 */
@Composable
internal fun SettingsScreen(
    context: Context,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
    selectedRoute: AppRoute? = null,
) {
    SettingsPageContent(
        context = context,
        selectedRoute = selectedRoute,
        onNavigate = onNavigate,
        onBack = onBack,
    )
}

@Composable
private fun SettingsPageContent(
    context: Context,
    selectedRoute: AppRoute?,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    // 简洁模式：勾选模块的入口在此隐藏（只藏入口，功能与数据不受影响，关掉即恢复）。
    // 侧边栏只有权限/设置两个按钮、无模块入口，设置入口必须保留以便关掉简洁模式。
    val appearance = LocalAppearanceSettings.current
    fun hidden(module: SimpleModeModule): Boolean = appearance.isSimpleModeModuleHidden(module)
    val enhancementHistory = remember(context.applicationContext) { EnhancementSettingsHistory(context) }
    var hasConnectedFramework by remember { mutableStateOf(enhancementHistory.hasConnected) }

    // 无障碍状态走异步查询，避免首帧进入设置页时在主线程触发同步 Binder IPC。
    var systemStatus by remember {
        mutableStateOf(cachedSettingsSystemStatus ?: SettingsSystemStatus())
    }
    val accessibilityGranted = systemStatus.accessibilityGranted
    val accessibilityProtectionEnabled = systemStatus.accessibilityProtectionEnabled
    var accessibilityProtectionPending by remember { mutableStateOf(false) }

    // 关于组：版本信息与更新检查。结果对话框在列表外渲染，状态需要页面级 owner。
    val appVersionName = BuildConfig.VERSION_NAME
    val appVersionSummary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    val openUrl: (String) -> Unit = { url ->
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
    var checkingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AppLatestRelease?>(null) }
    var retainedUpdate by remember { mutableStateOf<AppLatestRelease?>(null) }
    if (availableUpdate != null) retainedUpdate = availableUpdate
    val checkForUpdate: () -> Unit = {
        if (!checkingUpdate) {
            checkingUpdate = true
            coroutineScope.launch {
                val release = runCatching {
                    withContext(Dispatchers.IO) { AppUpdateChecker.fetchLatest() }
                }.getOrNull()
                checkingUpdate = false
                when {
                    release == null -> Toast.makeText(
                        context.applicationContext,
                        context.getString(R.string.ui_update_check_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                    AppUpdateChecker.isNewer(release.version, appVersionName) -> availableUpdate = release
                    else -> Toast.makeText(
                        context.applicationContext,
                        context.getString(R.string.ui_update_already_latest),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    // Provider / Model 选中状态展示
    val initialProviders = remember { ProviderRepository.cachedProviders() }
    val initialProviderId = remember { RuntimeConfigRepository.cachedSelectedProviderId() }
    val initialModelId = remember { RuntimeConfigRepository.cachedSelectedModelId() }
    val initialStartupMode = remember {
        RuntimeConfigRepository.cachedStartupConversationMode()
            ?: StartupConversationMode.NEW_CONVERSATION
    }
    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = initialProviders)
    val selectedProviderId by RuntimeConfigRepository.selectedProviderIdFlow()
        .collectAsStateWithLifecycle(initialValue = initialProviderId)
    val selectedModelId by RuntimeConfigRepository.selectedModelIdFlow()
        .collectAsStateWithLifecycle(initialValue = initialModelId)
    val startupConversationMode by RuntimeConfigRepository.startupConversationModeFlow()
        .collectAsStateWithLifecycle(initialValue = initialStartupMode)
    remember(context.applicationContext) {
        SettingsDataStore.init(context.applicationContext)
        true
    }
    val mindSettings by SettingsDataStore.mindSettingsFlow()
        .collectAsStateWithLifecycle(initialValue = MindSettings())
    val memoryEnabled by SettingsDataStore.memoryEnabledFlow()
        .collectAsStateWithLifecycle(initialValue = true)
    val mindEntryBadge: String? = when {
        !mindSettings.enabled && !memoryEnabled ->
            stringResource(R.string.mind_settings_summary_disabled)
        mindSettings.enabled && systemStatus.activeFocusCount > 0 ->
            stringResource(R.string.mind_settings_badge_tracking, systemStatus.activeFocusCount)
        else -> null
    }
    val startupConversationModes = StartupConversationMode.entries
    val startupConversationItems = listOf(
        stringResource(R.string.settings_startup_conversation_new),
        stringResource(R.string.settings_startup_conversation_resume),
    )
    val onStartupConversationModeSelect: (Int) -> Unit = { index ->
        startupConversationModes.getOrNull(index)?.let { mode ->
            coroutineScope.launch {
                RuntimeConfigRepository.setStartupConversationMode(mode)
            }
        }
    }
    val selectedProvider = remember(providers, selectedProviderId) {
        providers.find { it.id == selectedProviderId }
    }
    val selectedModel = remember(selectedProvider, selectedModelId) {
        selectedProvider?.models?.find { it.id == selectedModelId }
    }
    val providerSummary = selectedProvider?.let { provider ->
        val providerDisplayName = BuiltinProviders.defaultNameRes(provider.id, provider.name)?.let { stringResource(it) } ?: provider.name
        "$providerDisplayName / ${selectedModel?.displayName ?: stringResource(R.string.settings_model_not_selected)}"
    } ?: stringResource(R.string.settings_not_configured)

    // prefs 绑定到 XposedService：service 到达时切换到 RemotePreferences（跨进程提交到
    // LSPosed 数据库）；未就绪时保持 null，UI 禁止修改。
    var prefs by remember {
        mutableStateOf(Prefs.cachedRemotePreferencesForUi(EtaApp.serviceInstance))
    }
    val agentPrefs = remember { Prefs.localAgentPreferences() }
    val pickerState = remember(providers, selectedProviderId, selectedModelId) {
        AgentModelPickerProjector.project(providers, selectedProviderId, selectedModelId)
    }
    val effectivePrimary = remember(providers, pickerState.selectedModel?.id) {
        providers.enabledModel(pickerState.selectedModel?.id)
    }
    val effectiveCapabilities = remember(effectivePrimary) {
        effectivePrimary?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
    }
    val effortOptions = remember(effectiveCapabilities) {
        effectiveCapabilities?.selectableEfforts.orEmpty()
    }
    val providerDefaultLabel = stringResource(R.string.conversation_title_settings_reasoning_provider_default)
    val effortLabels = remember(effortOptions, providerDefaultLabel) {
        effortOptions.map { effort ->
            when (effort) {
                ReasoningEffort.DEFAULT -> providerDefaultLabel
                else -> effort.displayName
            }
        }
    }
    var savedDefaultEffort by remember(agentPrefs) {
        mutableStateOf(Prefs.defaultReasoningEffort(agentPrefs))
    }
    DisposableEffect(agentPrefs) {
        val targetPrefs = agentPrefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, key ->
            if (key == Prefs.Keys.AGENT_DEFAULT_REASONING_EFFORT) {
                savedDefaultEffort = Prefs.defaultReasoningEffort(changedPrefs)
            }
        }
        targetPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { targetPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val effectiveSelectedEffort = remember(effectiveCapabilities, savedDefaultEffort) {
        effectiveCapabilities?.normalize(savedDefaultEffort) ?: ReasoningEffort.DEFAULT
    }
    val selectedEffortIndex = remember(effortOptions, effectiveSelectedEffort) {
        effortOptions.indexOf(effectiveSelectedEffort).takeIf { it >= 0 } ?: 0
    }
    val onDefaultEffortSelect: (Int) -> Unit = { index ->
        val chosen = effortOptions.getOrNull(index)
        val targetPrefs = agentPrefs
        if (chosen != null && targetPrefs != null) {
            if (putStringSync(targetPrefs, Prefs.Keys.AGENT_DEFAULT_REASONING_EFFORT, chosen.wireValue)) {
                savedDefaultEffort = chosen
                Prefs.reconcileAgentPreferences(EtaApp.serviceInstance)
            } else {
                Toast.makeText(
                    context.applicationContext,
                    context.getString(R.string.settings_write_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    val defaultEffortTitle = stringResource(R.string.settings_default_reasoning_effort)
    val defaultEffortUnsupported = stringResource(R.string.conversation_title_settings_reasoning_unsupported)
    val defaultEffortEnabled = agentPrefs != null && effortOptions.size > 1
    var powerAssistantTarget by remember(prefs) {
        mutableStateOf(prefs?.let(Prefs::powerAssistantTarget) ?: enhancementHistory.powerTarget())
    }
    val openAssistantSettings: () -> Unit = {
        if (!AssistantRoleHelper.openSystemSettings(context)) {
            Toast.makeText(context, context.getString(R.string.settings_open_assistant_failed), Toast.LENGTH_SHORT).show()
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val refreshSystemStatuses: () -> Unit = {
        coroutineScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val activeFocusCount = runCatching {
                    val focusSnap = MindVaultRepository.snapshot(context, MindVolume.FOCUS)
                    MindMarkdownStructuredCodec.parse(focusSnap.content)
                        .findSection(MindMarkdownStructuredCodec.FOCUS_SECTION_ACTIVE)
                        ?.items
                        ?.size
                        ?: 0
                }.getOrDefault(0)
                SettingsSystemStatus(
                    accessibilityGranted = isAgentAccessibilityEnabled(context),
                    accessibilityProtectionEnabled = AccessibilityProtectionClient.isEnabled(context),
                    activeFocusCount = activeFocusCount,
                )
            }
            cachedSettingsSystemStatus = snapshot
            systemStatus = snapshot
        }
    }
    LaunchedEffect(Unit) {
        refreshSystemStatuses()
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshSystemStatuses()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(prefs) {
        val targetPrefs = prefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, key ->
            if (key == Prefs.Keys.POWER_KEY_ASSISTANT_TARGET || key == Prefs.Keys.POWER_KEY_TAKEOVER) {
                powerAssistantTarget = Prefs.powerAssistantTarget(changedPrefs)
            }
        }
        targetPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { targetPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    DisposableEffect(Unit) {
        var lastService = EtaApp.serviceInstance
        val initialCached = Prefs.cachedRemotePreferencesForUi(lastService)
        if (initialCached != null) {
            prefs = initialCached
            hasConnectedFramework = true
        }
        val listener = object : EtaApp.ServiceStateListener {
            override fun onServiceStateChanged(service: io.github.libxposed.service.XposedService?) {
                if (service === lastService && prefs != null) return
                lastService = service
                coroutineScope.launch {
                    val resolvedPrefs = withContext(Dispatchers.IO) {
                        Prefs.remotePreferencesForUi(service).also { connected ->
                            if (connected != null) {
                                enhancementHistory.captureConnected(connected)
                            }
                            Prefs.reconcileAgentPreferences(service)
                            RuntimeConfigRepository.ensureDefaults(service)
                        }
                    }
                    prefs = resolvedPrefs
                    if (resolvedPrefs != null) {
                        hasConnectedFramework = true
                    }
                }
            }
        }
        EtaApp.addServiceStateListener(listener, notifyImmediately = initialCached == null)
        onDispose { EtaApp.removeServiceStateListener(listener) }
    }
    val powerAssistantTargets = PowerAssistantTarget.entries
    val powerAssistantItems = powerAssistantTargets.map { target -> target.displayName() }
    val onPowerTargetSelect: (Int) -> Unit = { index ->
        val target = powerAssistantTargets.getOrNull(index)
        val targetPrefs = prefs
        if (target != null && targetPrefs != null) {
            if (putStringSync(
                    prefs = targetPrefs,
                    key = Prefs.Keys.POWER_KEY_ASSISTANT_TARGET,
                    value = target.persistedValue,
                )
            ) {
                powerAssistantTarget = target
                enhancementHistory.recordCommittedTarget(target)
                val autoConfigDefault = Prefs.Keys.BOOLEAN_DEFAULTS
                    .getValue(Prefs.Keys.ASSISTANT_AUTO_CONFIG)
                AssistantControlClient.syncSelection(
                    context = context,
                    target = target,
                    autoConfig = targetPrefs.getBoolean(Prefs.Keys.ASSISTANT_AUTO_CONFIG, autoConfigDefault),
                )
            } else {
                Toast.makeText(
                    context.applicationContext,
                    context.getString(R.string.settings_write_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    val onAccessibilityProtectionToggle: (Boolean) -> Unit = { enabled ->
        if (!accessibilityProtectionPending) {
            accessibilityProtectionPending = true
            AccessibilityProtectionClient.setEnabled(
                context = context,
                enabled = enabled,
            ) { result ->
                accessibilityProtectionPending = false
                val updated = systemStatus.copy(
                    accessibilityProtectionEnabled = result.enabled,
                    accessibilityGranted = isAgentAccessibilityEnabled(context),
                )
                cachedSettingsSystemStatus = updated
                systemStatus = updated
                val failureMessage = when (result.status) {
                    AccessibilityProtectionClient.ControlStatus.APPLIED -> null
                    AccessibilityProtectionClient.ControlStatus.UNAVAILABLE ->
                        context.getString(R.string.accessibility_protection_unavailable)
                    AccessibilityProtectionClient.ControlStatus.REJECTED ->
                        context.getString(R.string.accessibility_protection_rejected)
                }
                if (failureMessage != null) {
                    Toast.makeText(
                        context.applicationContext,
                        failureMessage,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    ScaffoldPage(
        title = stringResource(R.string.ui_set_up_7debf9),
        onBack = onBack,
        overlay = {
            val activeUpdate = availableUpdate ?: retainedUpdate
            GlassDialog(
                show = availableUpdate != null,
                backdrop = currentGlassOverlayBackdrop(),
                title = stringResource(R.string.ui_update_available_title),
                summary = activeUpdate?.let { update ->
                    stringResource(R.string.ui_update_available_message, update.version, appVersionName)
                },
                onDismissRequest = { availableUpdate = null },
                onDismissFinished = { if (availableUpdate == null) retainedUpdate = null },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.ui_update_go_download),
                    confirmEnabled = activeUpdate != null,
                    onCancel = { availableUpdate = null },
                    onConfirm = {
                        val target = activeUpdate
                        availableUpdate = null
                        if (target != null) openUrl(target.url)
                    },
                )
            }
        },
    ) {
        if (!hidden(SimpleModeModule.CODING_AGENTS)) {
        item(key = "coding_agents_title") { SmallTitle("编程代理") }
        item(key = "coding_agents") {
            SettingsGroupCard {
                ArrowPreference(
                    title = "管理编程代理",
                    summary = "安装、更新及查看安装日志",
                    onClick = { onNavigate(AppRoute.CodingAgents) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.CodingAgents),
                )
            }
        }
        }
        item(key = "section_agent_title") {
            SmallTitle(stringResource(R.string.settings_llm_providers))
        }
        item(key = "section_agent") {
            SettingsGroupCard {
                ArrowPreference(
                    startAction = { SettingsIcon(MiuixIcons.Symbol.Processor, Color(0xFF197DEB)) },
                    title = stringResource(R.string.ui_model_provider_e8c7f5),
                    summary = providerSummary,
                    onClick = { onNavigate(AppRoute.ModelProviders) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.ModelProviders),
                )
                if (!hidden(SimpleModeModule.TOKEN_USAGE)) {
                ArrowPreference(
                    startAction = { SettingsIcon(MiuixIcons.Symbol.DigitalStatistics, Color(0xFF16A15A)) },
                    title = "Token 与性能监控",
                    summary = "用量、缓存命中率与输出速率",
                    onClick = { onNavigate(AppRoute.TokenUsage) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.TokenUsage),
                )
                }
                if (!hidden(SimpleModeModule.BALANCE)) {
                ArrowPreference(
                    startAction = { SettingsIcon(MiuixIcons.Symbol.Store, Color(0xFFEF851C)) },
                    title = "中转站余额",
                    summary = "中转站账号配置与余额查询",
                    onClick = { onNavigate(AppRoute.BalanceOverlaySettings) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.BalanceOverlaySettings),
                )
                }
                if (effortOptions.size > 1) {
                    GlassDropdownPreference(
                        startAction = { SettingsIcon(CouiIcons.Filled.AI) },
                        title = defaultEffortTitle,
                        items = effortLabels,
                        selectedIndex = selectedEffortIndex,
                        backdrop = currentGlassOverlayBackdrop(),
                        enabled = defaultEffortEnabled,
                        onSelectedIndexChange = onDefaultEffortSelect,
                    )
                } else {
                    BasicComponent(
                        startAction = { SettingsIcon(CouiIcons.Filled.AI) },
                        title = defaultEffortTitle,
                        summary = defaultEffortUnsupported,
                        enabled = false,
                    )
                }
            }
        }

        item(key = "section_conversation_memory_title") {
            SmallTitle(stringResource(R.string.settings_conversation_memory))
        }
        item(key = "section_conversation_memory") {
            SettingsGroupCard {
                GlassDropdownPreference(
                    startAction = { SettingsIcon(MiuixIcons.Symbol.NewMessage, Color(0xFF168CAA)) },
                    title = stringResource(R.string.settings_startup_conversation),
                    items = startupConversationItems,
                    selectedIndex = startupConversationModes.indexOf(startupConversationMode).coerceAtLeast(0),
                    backdrop = currentGlassOverlayBackdrop(),
                    onSelectedIndexChange = onStartupConversationModeSelect,
                )
                SwitchPref(
                    context = context,
                    prefs = agentPrefs,
                    title = stringResource(R.string.settings_auto_compaction),
                    summary = stringResource(R.string.settings_auto_compaction_summary),
                    key = Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED,
                    history = enhancementHistory,
                )
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Pen) },
                    title = stringResource(R.string.conversation_title_settings_title),
                    onClick = { onNavigate(AppRoute.ConversationTitleSettings) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.ConversationTitleSettings),
                )
                if (!hidden(SimpleModeModule.MEMORY)) {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.BookOpen) },
                    title = stringResource(R.string.mind_studio_title),
                    summary = stringResource(R.string.mind_settings_entry_summary),
                    endActions = {
                        if (mindEntryBadge != null) {
                            Text(
                                text = mindEntryBadge,
                                fontSize = MiuixTheme.textStyles.body2.fontSize,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            )
                        }
                    },
                    onClick = { onNavigate(AppRoute.Memory) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Memory),
                )
                }
            }
        }

        item(key = "section_extensions_title") {
            SmallTitle(stringResource(R.string.settings_extensions))
        }
        item(key = "section_extensions") {
            SettingsGroupCard {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.BookOpen) },
                    title = stringResource(R.string.route_skills),
                    summary = stringResource(R.string.settings_skills_summary),
                    onClick = { onNavigate(AppRoute.Skills) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Skills),
                )
                if (!hidden(SimpleModeModule.CONNECTORS)) {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Transfer) },
                    title = "连接器与插件",
                    summary = "连接 GitHub 等外部服务（只读）",
                    onClick = { onNavigate(AppRoute.Connectors) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Connectors),
                )
                }
                if (!hidden(SimpleModeModule.MCP_SERVERS)) {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.CloudLink) },
                    title = stringResource(R.string.route_mcp_servers),
                    summary = stringResource(R.string.settings_mcp_servers_summary),
                    onClick = { onNavigate(AppRoute.McpServers) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.McpServers),
                )
                }
                if (!hidden(SimpleModeModule.CHARACTERS)) {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.UserCircle) },
                    title = stringResource(R.string.conversation_dock_characters),
                    summary = stringResource(R.string.settings_characters_summary),
                    onClick = { onNavigate(AppRoute.Characters) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Characters),
                )
                }
                if (!hidden(SimpleModeModule.SCHEDULED_TASKS)) {
                ArrowPreference(
                    startAction = { SettingsIcon(MiuixIcons.Symbol.Alarm, Color(0xFF197DEB)) },
                    title = stringResource(R.string.route_scheduled_tasks),
                    onClick = { onNavigate(AppRoute.ScheduledTasks) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.ScheduledTasks),
                )
                }
            }
        }

        item(key = "section_builtin_features_title") {
            SmallTitle(stringResource(R.string.settings_builtin_features))
        }
        item(key = "section_builtin_features") {
            SettingsGroupCard {
                if (!hidden(SimpleModeModule.SUBAGENTS)) {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Users) },
                    title = stringResource(R.string.ui_misc_route_subagents),
                    summary = stringResource(R.string.settings_subagents_summary),
                    onClick = { onNavigate(AppRoute.Subagents) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Subagents),
                )
                }
                if (!hidden(SimpleModeModule.SPACES)) {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Grid) },
                    title = "空间",
                    summary = "白泽生成的本地 HTML 小工具，数据只存本机",
                    onClick = { onNavigate(AppRoute.Spaces) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Spaces),
                )
                }
                ArrowPreference(
                    startAction = { SettingsIcon(MiuixIcons.Symbol.Computer, Color(0xFF16A15A)) },
                    title = stringResource(R.string.ssh_settings_entry),
                    summary = stringResource(R.string.ssh_settings_summary),
                    onClick = { onNavigate(AppRoute.SshHosts) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.SshHosts),
                )
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Pen) },
                    title = "原词",
                    summary = "设置原词、天使提示词和聊天触发词",
                    onClick = { onNavigate(AppRoute.CustomExecutionPrompt) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.CustomExecutionPrompt),
                )
            }
        }

        item(key = "section_tools_title") {
            SmallTitle(stringResource(R.string.ui_tool_a72ef1))
        }
        item(key = "section_tools") {
            SettingsGroupCard {
                if (!hidden(SimpleModeModule.TOOLS)) {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.SettingDetail) },
                    title = stringResource(R.string.settings_tools_list),
                    onClick = { onNavigate(AppRoute.Tools) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Tools),
                )
                }
                if (!hidden(SimpleModeModule.WEB_TOOLS)) {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Wifi) },
                    title = stringResource(R.string.web_tools_settings_title),
                    onClick = { onNavigate(AppRoute.WebToolsSettings) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.WebToolsSettings),
                )
                }
                if (!hidden(SimpleModeModule.IMAGE_GEN)) {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Photo) },
                    title = stringResource(R.string.image_gen_settings_title),
                    onClick = { onNavigate(AppRoute.ImageGenSettings) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.ImageGenSettings),
                )
                }
                SwitchPref(
                    context = context,
                    prefs = agentPrefs,
                    title = stringResource(R.string.settings_virtual_display_title),
                    summary = stringResource(R.string.settings_virtual_display_summary),
                    key = Prefs.Keys.AGENT_VIRTUAL_DISPLAY_ENABLED,
                    history = enhancementHistory,
                )
                if (!hidden(SimpleModeModule.LINUX_ENVIRONMENT)) {
                ArrowPreference(
                    startAction = { SettingsIcon(MiuixIcons.Symbol.Computer, Color(0xFF16A15A)) },
                    title = stringResource(R.string.ui_linux_tool_environment_314d22),
                    onClick = { onNavigate(AppRoute.LinuxEnvironment) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.LinuxEnvironment),
                )
                }
            }
        }

        item(key = "section_general_title") {
            SmallTitle(stringResource(R.string.settings_general))
        }
        item(key = "section_general") {
            SettingsGroupCard {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.GridSliders) },
                    title = stringResource(R.string.appearance_title),
                    summary = stringResource(R.string.appearance_summary),
                    onClick = { onNavigate(AppRoute.AppearanceSettings) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.AppearanceSettings),
                )
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Microphone) },
                    title = stringResource(R.string.speech_settings_title),
                    onClick = { onNavigate(AppRoute.SpeechSettings) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.SpeechSettings),
                )
                LanguagePreference(startAction = { SettingsIcon(MiuixIcons.Symbol.GlobalVpn, Color(0xFF168CAA)) })
                SwitchPref(
                    context = context,
                    prefs = agentPrefs,
                    title = stringResource(R.string.settings_keep_screen_on),
                    key = Prefs.Keys.AGENT_KEEP_SCREEN_ON_ENABLED,
                    history = enhancementHistory,
                )
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.SafeBox) },
                    title = stringResource(R.string.data_backup_title),
                    onClick = { onNavigate(AppRoute.DataBackup) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.DataBackup),
                )
            }
        }

        item(key = "section_assistant_takeover_title") {
            SmallTitle(stringResource(R.string.ui_system_assistant_takes_over_f46043))
        }
        item(key = "section_assistant_takeover") {
            SettingsGroupCard {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.AI) },
                    title = stringResource(R.string.ui_eta_system_assistant_003e9b),
                    onClick = openAssistantSettings,
                )
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.PanelEnterRight) },
                    title = stringResource(R.string.assistant_overlay_settings_title),
                    onClick = { onNavigate(AppRoute.AssistantOverlaySettings) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.AssistantOverlaySettings),
                )
                if (prefs != null || hasConnectedFramework) {
                    GlassDropdownPreference(
                        startAction = { SettingsIcon(MiuixIcons.Symbol.MyDevice, Color(0xFF16A15A)) },
                        title = stringResource(R.string.ui_long_press_the_power_button_1958d0),
                        items = powerAssistantItems,
                        selectedIndex = powerAssistantTargets.indexOf(powerAssistantTarget),
                        backdrop = currentGlassOverlayBackdrop(),
                        onSelectedIndexChange = onPowerTargetSelect,
                        enabled = prefs != null,
                    )
                    SwitchPref(
                        context = context,
                        prefs = prefs,
                        title = stringResource(R.string.ui_automatically_set_default_assistant_f86963),
                        summary = stringResource(R.string.settings_auto_default_assistant_summary),
                        key = Prefs.Keys.ASSISTANT_AUTO_CONFIG,
                        onCommitted = { autoConfig ->
                            val currentTarget = prefs?.let(Prefs::powerAssistantTarget) ?: powerAssistantTarget
                            AssistantControlClient.syncSelection(
                                context = context,
                                target = currentTarget,
                                autoConfig = autoConfig,
                            )
                        },
                    )
                }
            }
        }

        if (prefs != null || hasConnectedFramework) {
            item(key = "section_circle_to_search_title") {
                SmallTitle(stringResource(R.string.ui_search_in_one_turn_179584))
            }
            item(key = "section_circle_to_search") {
                SettingsGroupCard {
                    SwitchPref(
                        context = context,
                        prefs = prefs,
                        title = stringResource(R.string.ui_long_press_on_the_gesture_bar_triggers_a_circle_to_s_b80117),
                        key = Prefs.Keys.GESTURE_BAR_CIRCLE_TO_SEARCH,
                    )
                    SwitchPref(
                        context = context,
                        prefs = prefs,
                        title = stringResource(R.string.ui_long_press_with_two_fingers_to_trigger_a_circle_sear_ab597a),
                        key = Prefs.Keys.DOUBLE_FINGER_CIRCLE_TO_SEARCH,
                    )
                }
            }
        }

        item(key = "section_permissions_title") {
            SmallTitle(stringResource(R.string.settings_permissions_enhancements))
        }
        item(key = "section_permissions") {
            SettingsGroupCard {
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.ShieldCheck) },
                    title = stringResource(R.string.ui_permission_health_3048bb),
                    onClick = { onNavigate(AppRoute.Permissions) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.Permissions),
                )
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Accessibility) },
                    title = stringResource(R.string.ui_accessibility_enhancement_tools_8fd257),
                    endActions = {
                        val enabled = accessibilityGranted || AgentAccessibilityService.isAvailable()
                        Text(
                            text = stringResource(
                                if (enabled) R.string.status_enabled else R.string.status_disabled,
                            ),
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = if (enabled) {
                                MiuixTheme.colorScheme.onSurfaceVariantActions
                            } else {
                                MiuixTheme.colorScheme.primary
                            },
                        )
                    },
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                            )
                        }
                    },
                )
                if (prefs != null || hasConnectedFramework) {
                    SwitchPreference(
                        startAction = { SettingsIcon(CouiIcons.Filled.Lock) },
                        title = stringResource(R.string.ui_enforce_accessibility_55e838),
                        summary = stringResource(R.string.settings_enforce_accessibility_summary),
                        checked = accessibilityProtectionEnabled,
                        onCheckedChange = onAccessibilityProtectionToggle,
                        enabled = prefs != null && !accessibilityProtectionPending,
                    )
                }
                ArrowPreference(
                    startAction = { SettingsIcon(MiuixIcons.Symbol.Rocket, Color(0xFF168CAA)) },
                    title = stringResource(R.string.capability_enhancements),
                    onClick = { onNavigate(AppRoute.SystemEnhance) },
                    holdDownState = selectedRoute.matchesSettingsEntry(AppRoute.SystemEnhance),
                )
            }
        }

        item(key = "section_about_title") {
            SmallTitle(stringResource(R.string.ui_about_bed172))
        }
        item(key = "section_about") {
            SettingsGroupCard {
                BasicComponent(
                    startAction = { SettingsIcon(CouiIcons.Filled.Info) },
                    title = stringResource(R.string.ui_about_app_name),
                    summary = stringResource(R.string.ui_about_app_summary),
                )
                BasicComponent(
                    startAction = { SettingsIcon(MiuixIcons.Symbol.Document, Color(0xFF16A15A)) },
                    title = stringResource(R.string.ui_about_version_title),
                    summary = appVersionSummary,
                )
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.AppUpdate) },
                    title = stringResource(R.string.ui_about_update_title),
                    summary = if (checkingUpdate) {
                        stringResource(R.string.ui_about_update_checking)
                    } else {
                        null
                    },
                    enabled = !checkingUpdate,
                    onClick = checkForUpdate,
                )
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Pen) },
                    title = stringResource(R.string.ui_about_feedback_title),
                    onClick = { openUrl("https://github.com/Mangi-11/Eta/issues") },
                )
                ArrowPreference(
                    startAction = { SettingsIcon(CouiIcons.Filled.Favorite) },
                    title = stringResource(R.string.ui_about_github_star_title),
                    summary = stringResource(R.string.ui_about_github_star_hint),
                    onClick = { openUrl("https://github.com/Mangi-11/Eta") },
                )
            }
        }
    }
}

@Composable
private fun SwitchPref(
    context: Context,
    prefs: SharedPreferences?,
    title: String,
    summary: String? = null,
    key: String,
    history: EnhancementSettingsHistory = remember(context.applicationContext) {
        EnhancementSettingsHistory(context)
    },
    onCommitted: ((Boolean) -> Unit)? = null,
) {
    val enabled = prefs != null
    val default = Prefs.Keys.BOOLEAN_DEFAULTS[key] ?: true
    var checked by remember(prefs, key) {
        mutableStateOf(prefs?.getBoolean(key, default) ?: history.checked(key, default))
    }
    DisposableEffect(prefs, key) {
        val targetPrefs = prefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, changedKey ->
            if (changedKey == key) {
                checked = changedPrefs.getBoolean(key, default)
            }
        }
        targetPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { targetPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val onToggle: (Boolean) -> Unit = { value ->
        val targetPrefs = prefs
        if (targetPrefs != null) {
            if (putBooleanSync(targetPrefs, key, value)) {
                checked = value
                history.recordCommittedBoolean(key, value)
                if (key in Prefs.Keys.LOCAL_AGENT_KEYS) {
                    Prefs.reconcileAgentPreferences(EtaApp.serviceInstance)
                }
                onCommitted?.invoke(value)
            } else {
                Toast.makeText(
                    context.applicationContext,
                    context.getString(R.string.settings_write_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    SwitchPreference(
        startAction = { SettingsIcon(CouiIcons.Filled.Setting) },
        title = title,
        summary = summary,
        checked = checked,
        onCheckedChange = onToggle,
        enabled = enabled,
    )
}

private fun putBooleanSync(
    prefs: SharedPreferences,
    key: String,
    value: Boolean,
): Boolean =
    runCatching { prefs.edit().putBoolean(key, value).commit() }.getOrDefault(false)

private fun putStringSync(
    prefs: SharedPreferences,
    key: String,
    value: String,
): Boolean =
    runCatching { prefs.edit().putString(key, value).commit() }.getOrDefault(false)

@Composable
private fun PowerAssistantTarget.displayName(): String =
    when (this) {
        PowerAssistantTarget.OEM -> stringResource(R.string.power_assistant_system_default)
        PowerAssistantTarget.GEMINI -> "Gemini"
        PowerAssistantTarget.ETA -> "白泽"
    }

private fun isAgentAccessibilityEnabled(context: Context): Boolean {
    val expected = ComponentName(
        context,
        AgentAccessibilityService::class.java,
    ).flattenToString()
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ).orEmpty()
    return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
}

internal fun AppRoute?.matchesSettingsEntry(entry: AppRoute): Boolean =
    this?.settingsMasterEntry() == entry

private fun AppRoute.settingsMasterEntry(): AppRoute? = when (this) {
    AppRoute.ModelProviders,
    is AppRoute.ModelProviderDetail,
    is AppRoute.ModelProviderNew,
    is AppRoute.ModelEditor,
    AppRoute.CommunityCatalog,
    is AppRoute.CommunityCatalogProvider,
    -> AppRoute.ModelProviders

    AppRoute.ConversationTitleSettings -> AppRoute.ConversationTitleSettings
    AppRoute.TokenUsage -> AppRoute.TokenUsage
    AppRoute.BalanceOverlaySettings -> AppRoute.BalanceOverlaySettings
    AppRoute.Memory -> AppRoute.Memory
    AppRoute.Skills -> AppRoute.Skills

    AppRoute.Connectors -> AppRoute.Connectors

    AppRoute.McpServers,
    is AppRoute.McpServerDetail,
    AppRoute.McpServerHost,
    AppRoute.McpServerCalls,
    -> AppRoute.McpServers

    AppRoute.Subagents -> AppRoute.Subagents
    AppRoute.Spaces,
    is AppRoute.SpaceDetail,
    -> AppRoute.Spaces

    AppRoute.SshHosts,
    is AppRoute.SshTerminal,
    AppRoute.Hive,
    is AppRoute.Devices,
    -> AppRoute.SshHosts

    AppRoute.CustomExecutionPrompt -> AppRoute.CustomExecutionPrompt
    is AppRoute.CustomExecutionPromptEditor -> null

    AppRoute.Characters,
    is AppRoute.CharacterDetail,
    is AppRoute.CharacterEditor,
    AppRoute.CharacterPersona,
    is AppRoute.CharacterMemory,
    -> AppRoute.Characters

    AppRoute.ScheduledTasks,
    is AppRoute.ScheduledTaskDetail,
    is AppRoute.ScheduledTaskEditor,
    -> AppRoute.ScheduledTasks

    AppRoute.Tools -> AppRoute.Tools
    AppRoute.WebToolsSettings -> AppRoute.WebToolsSettings

    AppRoute.ImageGenSettings,
    AppRoute.ImageGenGallery,
    -> AppRoute.ImageGenSettings

    AppRoute.CodingAgents,
    AppRoute.CodexDetails,
    AppRoute.CodexChannels,
    is AppRoute.CodexChannelEditor,
    AppRoute.CodexWorkspace,
    is AppRoute.CodexConversation,
    -> AppRoute.CodingAgents

    AppRoute.LinuxEnvironment,
    AppRoute.LocalMagpie,
    AppRoute.SharedFolders,
    is AppRoute.LinuxFiles,
    -> AppRoute.LinuxEnvironment

    AppRoute.AppearanceSettings -> AppRoute.AppearanceSettings

    AppRoute.SpeechSettings,
    AppRoute.SpeechRecognition,
    AppRoute.SpeechSynthesis,
    AppRoute.SpeechOss,
    -> AppRoute.SpeechSettings

    AppRoute.DataBackup -> AppRoute.DataBackup
    AppRoute.AssistantOverlaySettings -> AppRoute.AssistantOverlaySettings
    AppRoute.Permissions -> AppRoute.Permissions
    AppRoute.SystemEnhance -> AppRoute.SystemEnhance

    AppRoute.Home,
    is AppRoute.Browser,
    AppRoute.Terminal,
    AppRoute.Workspace,
    AppRoute.Settings,
    -> null
}
