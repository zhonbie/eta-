package io.github.mangi.eta.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.connector.GitHubApiClient
import io.github.mangi.eta.agent.connector.GitHubApiException
import io.github.mangi.eta.agent.connector.GitHubConnectorStore
import io.github.mangi.eta.agent.plugin.EtaPlugin
import io.github.mangi.eta.agent.plugin.PluginStore
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SecretVisibilityToggleButton
import io.github.mangi.eta.ui.components.SecureTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「连接器与插件」页：把外部服务接给智能体调用。
 *
 * 当前真正接通的是 GitHub（读：检索仓库/代码、读文件、看 Issue；
 * 写：建/改/删文件、建分支、建/评/关 Issue，写工具仅完全访问档可用）；
 * Pixiv / 小红书 / B站 尚未接入，点开只显示明确说明，不假装可用。
 * .etaplugin 插件包采用声明式格式，复用现有工具执行器，不执行包内任意代码。
 * Token 用系统 Keystore 加密保存在本机（复用余额凭据存储），只发往对应服务。
 */
@Composable
internal fun ConnectorsScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    var plugins by remember { mutableStateOf(PluginStore.list(appContext)) }
    var pluginStatus by remember { mutableStateOf<String?>(null) }
    val pluginPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val installed = withContext(Dispatchers.IO) {
                        appContext.contentResolver.openInputStream(uri)?.use { PluginStore.importPackage(appContext, it) }
                            ?: error("无法读取插件文件")
                    }
                    plugins = PluginStore.list(appContext)
                    pluginStatus = "已导入插件「${installed.name}」，启用了 ${installed.tools.size} 个声明工具"
                } catch (failure: Throwable) {
                    pluginStatus = "插件导入失败：${failure.message ?: "文件格式无效"}"
                }
            }
        }
    }
    ScaffoldPage(
        title = "连接器与插件",
        onBack = onBack,
    ) {
        item(key = "connectors_recommended_title") {
            SmallTitle("推荐连接器")
        }
        item(key = "connector_github") {
            GitHubConnectorCard()
        }
        item(key = "connector_etaplugins") {
            PluginConnectorCard(
                plugins = plugins,
                status = pluginStatus,
                onImport = { pluginPicker.launch(arrayOf("application/zip", "application/octet-stream", "application/json", "text/*")) },
                onToggle = { plugin, enabled ->
                    if (PluginStore.setEnabled(appContext, plugin.id, enabled)) plugins = PluginStore.list(appContext)
                },
                onDelete = { plugin ->
                    if (PluginStore.delete(appContext, plugin.id)) plugins = PluginStore.list(appContext)
                },
            )
        }
        item(key = "connector_pixiv") {
            UnavailableConnectorCard(
                title = "Pixiv 插画",
                summary = "尚未接入",
                detail = "Pixiv 连接器尚未接入当前版本，点开只显示本说明，不会闪退。" +
                    "接入需要 Pixiv 账号授权与插画检索接口，开放后会在这里出现启用开关。",
            )
        }
        item(key = "connector_xiaohongshu") {
            UnavailableConnectorCard(
                title = "小红书",
                summary = "尚未接入",
                detail = "小红书连接器尚未接入当前版本，点开只显示本说明，不会闪退。" +
                    "该平台没有面向个人的公开 API，接入方式确认前不提供假入口。",
            )
        }
        item(key = "connector_bilibili") {
            UnavailableConnectorCard(
                title = "B站",
                summary = "尚未接入",
                detail = "B站连接器尚未接入当前版本，点开只显示本说明，不会闪退。" +
                    "接入后可让智能体检索视频与查看 UP 主动态，开放后会在这里出现启用开关。",
            )
        }
        item(key = "connectors_hint") {
            FooterHint(
                "连接器让智能体直接调用外部服务：启用后对应工具会出现在智能体的工具列表里。" +
                    "Token 用系统 Keystore 加密保存在本机，只会发往对应服务，不要把 Token 发到聊天或截图里。" +
                    "插件包采用声明式格式，只能映射到已启用的本地工具或 MCP 工具，不会执行插件包内的任意代码。",
            )
        }
    }
}

@Composable
private fun PluginConnectorCard(
    plugins: List<EtaPlugin>,
    status: String?,
    onImport: () -> Unit,
    onToggle: (EtaPlugin, Boolean) -> Unit,
    onDelete: (EtaPlugin) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    GlassCard(
        modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
    ) {
        ArrowPreference(
            title = "Eta 插件（.etaplugin）",
            summary = if (plugins.isEmpty()) "未导入插件" else "已导入 ${plugins.size} 个插件",
            onClick = { expanded = !expanded },
        )
        if (expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
            ) {
                TextButton(text = "导入 .etaplugin", onClick = onImport)
                Text(
                    text = "插件只能声明工具别名，并复用 Eta 已有的本地工具或 MCP 连接。插件不会携带 API Key，也不会执行包内脚本。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                plugins.forEach { plugin ->
                    Spacer(modifier = Modifier.height(8.dp))
                    SwitchPreference(
                        title = plugin.name,
                        summary = "${plugin.description.ifBlank { "声明工具" }} · ${plugin.tools.size} 个工具",
                        checked = plugin.enabled,
                        onCheckedChange = { onToggle(plugin, it) },
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(text = "删除", onClick = { onDelete(plugin) })
                    }
                }
                if (!status.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = status,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

@Composable
private fun GitHubConnectorCard() {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val coroutineScope = rememberCoroutineScope()

    var expanded by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(GitHubConnectorStore.isEnabled()) }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var secretVisible by remember { mutableStateOf(false) }
    // null 表示已保存 Token 还没加载完；加载前不渲染输入框，避免覆盖已保存值。
    var savedLogin by remember { mutableStateOf<String?>(null) }
    var hasSavedToken by remember { mutableStateOf(false) }
    val tokenState = remember { TextFieldState("") }

    LaunchedEffect(Unit) {
        val (token, login) = withContext(Dispatchers.IO) {
            GitHubConnectorStore.readToken(appContext) to
                GitHubConnectorStore.savedLogin(appContext)
        }
        hasSavedToken = token.isNotBlank()
        if (token.isNotBlank()) tokenState.setTextAndPlaceCursorAtEnd(token)
        savedLogin = login
    }

    val summary = when {
        enabled && !savedLogin.isNullOrBlank() -> "已启用 · 账号 $savedLogin"
        enabled && hasSavedToken -> "已启用"
        enabled -> "已启用，但还没填 Token"
        hasSavedToken -> "已保存 Token，未启用"
        else -> "未启用 · 填 Token 后可检索仓库、读代码、改文件、发 Issue"
    }

    GlassCard(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        ArrowPreference(
            title = "GitHub（API Token）",
            summary = summary,
            onClick = { expanded = !expanded },
        )
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = "启用 GitHub 连接器",
                    summary = "启用后智能体可用 github_* 工具（含写文件/建分支/Issue）；停用后工具立即从目录消失。写工具仅聊天权限「完全访问」档可用",
                    checked = enabled,
                    onCheckedChange = { value ->
                        if (GitHubConnectorStore.setEnabled(value)) {
                            enabled = value
                            status = if (value) {
                                "已启用。填好 Token 后，在聊天里让智能体查你的仓库即可"
                            } else {
                                "已停用，智能体不再能调用 GitHub 工具（Token 仍加密保存在本机）"
                            }
                        } else {
                            status = "启用状态保存失败，请重试"
                        }
                    },
                )
                Spacer(modifier = Modifier.height(10.dp))
                SecureTextField(
                    state = tokenState,
                    label = "GitHub Token",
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
                    text = "Token 在 GitHub 网页生成：Settings → Developer settings → " +
                        "Personal access tokens → Fine-grained tokens。只勾选要用的仓库，权限这样给：" +
                        "Contents 选 Read and write（建/改/删文件、建分支）、" +
                        "Issues 选 Read and write（建/评/关 Issue）、Metadata 保持 Read-only。" +
                        "若只给 Read-only，智能体只能读不能写，写操作会被 GitHub 以 403 拒绝。" +
                        "聊天权限「只查看」档禁用全部工具、「工作区内修改」档禁用 GitHub 写工具，" +
                        "只有「完全访问」档能改仓库；连接器不提供删仓库、改仓库设置等高危操作。" +
                        "Token 只存本机 Keystore，不要发到聊天里。",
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
                        enabled = hasSavedToken && !testing,
                        onClick = {
                            coroutineScope.launch {
                                try {
                                    val deleted = withContext(Dispatchers.IO) {
                                        GitHubConnectorStore.clearToken(appContext)
                                    }
                                    if (deleted) {
                                        hasSavedToken = false
                                        savedLogin = ""
                                        tokenState.setTextAndPlaceCursorAtEnd("")
                                        status = "已清除本机保存的 GitHub Token"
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
                        text = "仅保存",
                        enabled = !testing,
                        onClick = {
                            val token = tokenState.text.toString().trim()
                            if (token.isBlank()) {
                                status = "Token 不能为空，请先粘贴 GitHub Token"
                                return@TextButton
                            }
                            coroutineScope.launch {
                                try {
                                    val saved = withContext(Dispatchers.IO) {
                                        GitHubConnectorStore.saveToken(appContext, token)
                                    }
                                    if (saved) {
                                        hasSavedToken = true
                                        status = "已保存（加密存储）。建议再点「保存并测试连接」确认可用"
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
                    TextButton(
                        text = if (testing) "测试中…" else "保存并测试连接",
                        enabled = !testing,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = {
                            val token = tokenState.text.toString().trim()
                            if (token.isBlank()) {
                                status = "Token 不能为空，请先粘贴 GitHub Token"
                                return@TextButton
                            }
                            testing = true
                            status = "正在连接 GitHub 验证 Token…"
                            coroutineScope.launch {
                                try {
                                    val login = withContext(Dispatchers.IO) {
                                        GitHubApiClient(token).fetchLogin()
                                    }
                                    val saved = withContext(Dispatchers.IO) {
                                        GitHubConnectorStore.saveToken(appContext, token, login)
                                    }
                                    if (!saved) {
                                        status = "连接成功（账号 $login），但加密保存失败，请重试"
                                        return@launch
                                    }
                                    hasSavedToken = true
                                    savedLogin = login
                                    // 测试通过顺手启用，省一步开关操作；失败不改变原启用状态。
                                    if (!enabled && GitHubConnectorStore.setEnabled(true)) {
                                        enabled = true
                                    }
                                    status = "连接成功：账号 $login，已保存并启用。" +
                                        "现在可以在聊天里让智能体查你的仓库、读代码、改文件、发 Issue" +
                                        "（改文件等写操作需聊天权限切到「完全访问」）"
                                    Toast.makeText(
                                        appContext,
                                        "GitHub 已连接：$login",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: GitHubApiException) {
                                    status = failure.message ?: "连接 GitHub 失败"
                                } catch (throwable: Throwable) {
                                    status = "连接失败：${throwable.message ?: "未知错误"}"
                                } finally {
                                    testing = false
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
                title = "GitHub 连接器",
                summary = status,
            )
        }
    }
}

@Composable
private fun UnavailableConnectorCard(
    title: String,
    summary: String,
    detail: String,
) {
    var expanded by remember(title) { mutableStateOf(false) }
    GlassCard(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        ArrowPreference(
            title = title,
            summary = summary,
            onClick = { expanded = !expanded },
        )
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = "启用$title",
                    summary = "尚未接入，暂不能启用",
                    checked = false,
                    onCheckedChange = {},
                    enabled = false,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = detail,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}
