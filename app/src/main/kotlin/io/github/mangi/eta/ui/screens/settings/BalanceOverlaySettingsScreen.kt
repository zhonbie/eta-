package io.github.mangi.eta.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.agent.overlay.BalanceOverlayPrefs
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.agent.overlay.BalanceOverlayService
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.repository.BalanceCredential
import io.github.mangi.eta.data.repository.BalanceCredentialStore
import io.github.mangi.eta.data.repository.BalanceResult
import io.github.mangi.eta.data.repository.ProviderBalanceFetcher
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SecretVisibilityToggleButton
import io.github.mangi.eta.ui.components.SecureTextField
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「悬浮窗与余额」设置页：胶囊悬浮窗开关/刷新间隔，以及每个供应商的中转站
 * 登录配置（地址、账号、密码/Token，加密存储）与余额立即查询。
 *
 * 无悬浮窗权限时先引导去系统设置授权，回来后才真正开启；查询失败明确显示原因。
 */
@Composable
internal fun BalanceOverlaySettingsScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val coroutineScope = rememberCoroutineScope()

    val initialProviders = remember { ProviderRepository.cachedProviders() }
    val providers by ProviderRepository.providersFlow()
        .collectAsStateWithLifecycle(initialValue = initialProviders)

    var overlayEnabled by remember { mutableStateOf(BalanceOverlayPrefs.isEnabled(appContext)) }
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(appContext)) }
    var pendingEnable by remember { mutableStateOf(false) }
    var overlayStatus by remember { mutableStateOf<String?>(null) }
    var refreshMinutes by remember { mutableStateOf(BalanceOverlayPrefs.refreshMinutes(appContext)) }

    // 已保存的凭据（providerId -> 配置）；null 表示还没加载完，先不渲染表单避免覆盖输入。
    var credentials by remember { mutableStateOf<Map<String, BalanceCredential?>?>(null) }
    LaunchedEffect(providers.map { it.id }) {
        val loaded = withContext(Dispatchers.IO) {
            val store = BalanceCredentialStore(appContext)
            providers.associate { it.id to store.read(it.id) }
        }
        // 只在首次加载或供应商集合变化时填充；保存/清除后本地状态已同步，不回读覆盖表单。
        if (credentials == null || credentials?.keys != loaded.keys) {
            credentials = loaded
        }
    }

    val enableOverlay: () -> Unit = {
        if (BalanceOverlayService.start(appContext)) {
            BalanceOverlayPrefs.setEnabled(appContext, true)
            overlayEnabled = true
            overlayStatus = "悬浮窗已开启，可拖拽移动，点击打开应用"
        } else {
            overlayEnabled = false
            overlayStatus = "悬浮窗启动失败，请稍后重试"
        }
    }

    // 从系统悬浮窗权限页返回时复查：已授权且之前点了开启就真正开启，未授权如实提示。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(appContext)
                overlayEnabled = BalanceOverlayPrefs.isEnabled(appContext)
                if (!pendingEnable && overlayEnabled && hasOverlayPermission &&
                    !BalanceOverlayService.isRunning
                ) {
                    // 进程被杀后回到本页自动恢复悬浮窗。
                    enableOverlay()
                }
                if (pendingEnable) {
                    pendingEnable = false
                    if (hasOverlayPermission) {
                        enableOverlay()
                    } else {
                        overlayStatus = "未授予悬浮窗权限，悬浮窗未开启"
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val onOverlayToggle: (Boolean) -> Unit = { enabled ->
        if (enabled) {
            if (Settings.canDrawOverlays(appContext)) {
                hasOverlayPermission = true
                enableOverlay()
            } else {
                pendingEnable = true
                overlayStatus = "需要先授予悬浮窗权限，正在打开系统设置…"
                val opened = runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${appContext.packageName}"),
                        ),
                    )
                }.isSuccess
                if (!opened) {
                    pendingEnable = false
                    overlayStatus = "无法打开系统悬浮窗权限设置，请到系统设置中手动授予"
                }
            }
        } else {
            BalanceOverlayPrefs.setEnabled(appContext, false)
            BalanceOverlayService.stop(appContext)
            overlayEnabled = false
            overlayStatus = "悬浮窗已关闭"
        }
    }

    ScaffoldPage(
        title = "悬浮窗与余额",
        onBack = onBack,
    ) {
        item(key = "balance_overlay_title") {
            SmallTitle("胶囊悬浮窗")
        }
        item(key = "balance_overlay") {
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = "显示余额悬浮窗",
                    summary = when {
                        overlayEnabled && hasOverlayPermission ->
                            "显示余额与今日/累计 token 消耗，可拖拽，点击打开应用"
                        !hasOverlayPermission ->
                            "开启时需要授予「显示在其他应用上层」权限"
                        else -> "显示余额与今日/累计 token 消耗"
                    },
                    checked = overlayEnabled && hasOverlayPermission,
                    onCheckedChange = onOverlayToggle,
                )
                GlassDropdownPreference(
                    title = "刷新间隔",
                    items = BalanceOverlayPrefs.REFRESH_OPTIONS_MINUTES.map { "$it 分钟" },
                    selectedIndex = BalanceOverlayPrefs.REFRESH_OPTIONS_MINUTES
                        .indexOf(refreshMinutes).coerceAtLeast(0),
                    backdrop = currentGlassOverlayBackdrop(),
                    onSelectedIndexChange = { index ->
                        BalanceOverlayPrefs.REFRESH_OPTIONS_MINUTES.getOrNull(index)?.let { minutes ->
                            refreshMinutes = minutes
                            BalanceOverlayPrefs.setRefreshMinutes(appContext, minutes)
                            BalanceOverlayService.requestRefresh(appContext)
                        }
                    },
                )
                if (overlayStatus != null) {
                    Text(
                        text = overlayStatus.orEmpty(),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }

        item(key = "balance_providers_title") {
            SmallTitle("中转站余额查询")
        }
        val loadedCredentials = credentials
        when {
            providers.isEmpty() -> item(key = "balance_providers_empty") {
                FooterHint("暂无供应商，请先在「模型供应商」中添加后再配置中转站余额查询。")
            }
            loadedCredentials == null -> item(key = "balance_providers_loading") {
                FooterHint("正在加载已保存的配置…")
            }
            else -> {
                providers.forEach { provider ->
                    item(key = "balance_provider_${provider.id}") {
                        ProviderBalanceCard(
                            context = context,
                            provider = provider,
                            savedCredential = loadedCredentials[provider.id],
                            onCredentialChanged = { updated ->
                                credentials = loadedCredentials.toMutableMap().apply {
                                    this[provider.id] = updated
                                }
                            },
                        )
                    }
                }
            }
        }

        item(key = "balance_hint") {
            FooterHint(
                "账号与密码/Token 用系统 Keystore 加密保存在本机，只会发往你填写的中转站地址。" +
                    "查询依次尝试 /api/usage/token/（API Key 即可）、/api/user/self、/user/balance、" +
                    "/api/v1/auth/key、" +
                    "/v1/dashboard/billing 等常见接口；全部失败时显示未知，不会编造余额。" +
                    "未填密码/Token 时会用该供应商的 API Key 尝试查询。",
            )
        }
    }
}

@Composable
private fun ProviderBalanceCard(
    context: Context,
    provider: ProviderSetting,
    savedCredential: BalanceCredential?,
    onCredentialChanged: (BalanceCredential?) -> Unit,
) {
    val appContext = context.applicationContext
    val coroutineScope = rememberCoroutineScope()
    val providerName = BuiltinProviders.defaultNameRes(provider.id, provider.name)
        ?.let { stringResource(it) } ?: provider.name

    var expanded by remember(provider.id) { mutableStateOf(false) }
    var status by remember(provider.id) { mutableStateOf<String?>(null) }
    var querying by remember(provider.id) { mutableStateOf(false) }
    var secretVisible by remember(provider.id) { mutableStateOf(false) }

    val addressState = remember(provider.id) {
        TextFieldState(savedCredential?.baseUrl ?: provider.baseUrl)
    }
    val accountState = remember(provider.id) {
        TextFieldState(savedCredential?.account.orEmpty())
    }
    val secretState = remember(provider.id) {
        TextFieldState(savedCredential?.secret.orEmpty())
    }

    val configuredSummary = when {
        savedCredential != null -> "已配置中转站登录"
        provider.apiKey.isNotBlank() -> "未配置，将用 API Key 查询"
        else -> "未配置"
    }

    GlassCard(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        ArrowPreference(
            title = providerName,
            summary = "$configuredSummary · ${provider.baseUrl}",
            onClick = { expanded = !expanded },
        )
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
            ) {
                GlassTextField(
                    state = addressState,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    label = "中转站地址",
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                GlassTextField(
                    state = accountState,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    label = "账号（可选）",
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                SecureTextField(
                    state = secretState,
                    label = "密码 / Token",
                    visible = secretVisible,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        SecretVisibilityToggleButton(
                            visible = secretVisible,
                            onToggle = { secretVisible = !secretVisible },
                        )
                    },
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "填访问令牌时按 Bearer Token 查询；填账号+密码时还会尝试登录中转站换取会话。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        text = "清除",
                        enabled = savedCredential != null,
                        onClick = {
                            coroutineScope.launch {
                              try {
                                val deleted = withContext(Dispatchers.IO) {
                                    BalanceCredentialStore(appContext).delete(provider.id)
                                }
                                if (deleted) {
                                    onCredentialChanged(null)
                                    addressState.setTextAndPlaceCursorAtEnd(provider.baseUrl)
                                    accountState.setTextAndPlaceCursorAtEnd("")
                                    secretState.setTextAndPlaceCursorAtEnd("")
                                    status = "已清除该供应商的中转站配置"
                                    BalanceOverlayService.requestRefresh(appContext)
                                } else {
                                    status = "清除失败，请重试"
                                }
                              } catch (cancelled: CancellationException) {
                                throw cancelled
                              } catch (throwable: Throwable) {
                                status = "清除失败：${throwable.message ?: "未知错误"}"
                              }
                            }
                        },
                    )
                    TextButton(
                        text = if (querying) "查询中…" else "立即查询",
                        enabled = !querying,
                        onClick = {
                            querying = true
                            status = "正在查询余额…"
                            val credential = BalanceCredential(
                                providerId = provider.id,
                                baseUrl = addressState.text.toString().trim(),
                                account = accountState.text.toString().trim(),
                                secret = secretState.text.toString().trim(),
                            )
                            coroutineScope.launch {
                                try {
                                    val result = ProviderBalanceFetcher.fetch(
                                        credential = credential,
                                        fallbackBaseUrl = provider.baseUrl,
                                        fallbackApiKey = provider.apiKey,
                                    )
                                    status = when (result) {
                                        is BalanceResult.Success -> result.detailText
                                        is BalanceResult.Failure -> result.reason
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (throwable: Throwable) {
                                    status = "查询失败：${throwable.message ?: "未知错误"}"
                                } finally {
                                    querying = false
                                }
                            }
                        },
                    )
                    TextButton(
                        text = "保存",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = {
                            val address = addressState.text.toString().trim()
                            if (address.isBlank()) {
                                status = "中转站地址不能为空"
                                return@TextButton
                            }
                            val credential = BalanceCredential(
                                providerId = provider.id,
                                baseUrl = address,
                                account = accountState.text.toString().trim(),
                                secret = secretState.text.toString().trim(),
                            )
                            coroutineScope.launch {
                              try {
                                val saved = withContext(Dispatchers.IO) {
                                    BalanceCredentialStore(appContext).write(credential)
                                }
                                if (saved) {
                                    onCredentialChanged(credential)
                                    status = "已保存（加密存储）"
                                    BalanceOverlayService.requestRefresh(appContext)
                                    Toast.makeText(
                                        appContext,
                                        "已保存 $providerName 的中转站配置",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } else {
                                    status = "保存失败：加密存储不可用，请重试"
                                }
                              } catch (cancelled: CancellationException) {
                                throw cancelled
                              } catch (throwable: Throwable) {
                                status = "保存失败：${throwable.message ?: "未知错误"}"
                              }
                            }
                        },
                    )
                }
                if (status != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = status.orEmpty(),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        } else if (status != null) {
            BasicComponent(
                title = "余额",
                summary = status,
            )
        }
    }
}
