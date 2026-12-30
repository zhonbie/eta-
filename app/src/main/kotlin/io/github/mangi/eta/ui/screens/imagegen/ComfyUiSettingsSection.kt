package io.github.mangi.eta.ui.screens.imagegen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.agent.imagegen.ImageGenException
import io.github.mangi.eta.agent.imagegen.comfyui.ComfyUiClient
import io.github.mangi.eta.agent.imagegen.comfyui.ComfyUiWorkflowEngine
import io.github.mangi.eta.data.model.ComfyUiAuthMode
import io.github.mangi.eta.data.model.ComfyUiWorkflow
import io.github.mangi.eta.data.model.ComfyUiWorkflowBindings
import io.github.mangi.eta.data.model.ImageGenSettings
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference

/**
 * ComfyUI 渠道配置区：服务器地址、认证、工作流导入与字段绑定。
 * 凭据（Bearer Token / Basic 密码）在下方统一的加密凭据框填写，不在此明文展示。
 */
@Composable
internal fun ComfyUiSettingsSection(
    settings: ImageGenSettings,
    secret: String,
    onSettingsChange: (ImageGenSettings) -> Unit,
) {
    val comfy = settings.comfyUi
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    fun update(next: io.github.mangi.eta.data.model.ComfyUiImageConfig) {
        onSettingsChange(settings.copy(comfyUi = next))
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextField(
            state = rememberDraftTextFieldState(comfy.baseUrl) {
                update(comfy.copy(baseUrl = it))
            },
            lineLimits = TextFieldLineLimits.SingleLine,
            label = "ComfyUI 服务器地址（如 http://192.168.1.10:8188）",
            modifier = Modifier.fillMaxWidth(),
        )
        val authModes = ComfyUiAuthMode.entries
        GlassDropdownPreference(
            title = "认证方式",
            items = listOf("无认证", "Bearer Token", "Basic 账号密码"),
            selectedIndex = authModes.indexOf(comfy.authMode).coerceAtLeast(0),
            onSelectedIndexChange = { idx -> update(comfy.copy(authMode = authModes[idx])) },
            backdrop = currentGlassOverlayBackdrop(),
        )
        if (comfy.authMode == ComfyUiAuthMode.BASIC) {
            TextField(
                state = rememberDraftTextFieldState(comfy.username) {
                    update(comfy.copy(username = it))
                },
                lineLimits = TextFieldLineLimits.SingleLine,
                label = "Basic 用户名",
                modifier = Modifier.fillMaxWidth(),
            )
        }
        BasicComponent(
            title = if (testing) "正在测试连接…" else "测试连接",
            summary = "连通后会显示 ComfyUI 版本",
            enabled = !testing,
            onClick = {
                testing = true
                status = null
                error = null
                scope.launch {
                    try {
                        val result = withContext(Dispatchers.IO) {
                            ComfyUiClient.testConnection(
                                ComfyUiClient.connectionOf(comfy, secret),
                            )
                        }
                        status = result
                    } catch (e: ImageGenException) {
                        error = e.message
                    } catch (e: Exception) {
                        error = "连接失败（${e.javaClass.simpleName}）"
                    } finally {
                        testing = false
                    }
                }
            },
        )
        status?.let { Text(text = it, fontSize = 13.sp, color = StatusSuccess) }
        error?.let { Text(text = it, fontSize = 13.sp, color = StatusError) }

        // 已导入工作流：选择 / 删除 / 绑定编辑
        if (comfy.workflows.isNotEmpty()) {
            val selected = comfy.selectedWorkflow()
            GlassDropdownPreference(
                title = "当前工作流",
                items = comfy.workflows.map { it.name },
                selectedIndex = comfy.workflows.indexOfFirst { it.id == selected?.id }
                    .coerceAtLeast(0),
                onSelectedIndexChange = { idx ->
                    val wf = comfy.workflows[idx]
                    update(
                        comfy.copy(
                            selectedWorkflowId = wf.id,
                            model = wf.name,
                        ),
                    )
                },
                backdrop = currentGlassOverlayBackdrop(),
            )
            selected?.let { workflow ->
                Text(
                    text = "字段绑定（节点id.输入名，如 6.text；导入时已自动识别，可手动改）",
                    fontSize = 12.sp,
                )
                BindingField("正向提示词", workflow, workflow.bindings.positivePrompt) { v ->
                    updateWorkflow(comfy, workflow, workflow.bindings.copy(positivePrompt = v), ::update)
                }
                BindingField("负向提示词", workflow, workflow.bindings.negativePrompt) { v ->
                    updateWorkflow(comfy, workflow, workflow.bindings.copy(negativePrompt = v), ::update)
                }
                BindingField("种子", workflow, workflow.bindings.seed) { v ->
                    updateWorkflow(comfy, workflow, workflow.bindings.copy(seed = v), ::update)
                }
                BindingField("宽度", workflow, workflow.bindings.width) { v ->
                    updateWorkflow(comfy, workflow, workflow.bindings.copy(width = v), ::update)
                }
                BindingField("高度", workflow, workflow.bindings.height) { v ->
                    updateWorkflow(comfy, workflow, workflow.bindings.copy(height = v), ::update)
                }
                BindingField("张数 batch_size", workflow, workflow.bindings.batchSize) { v ->
                    updateWorkflow(comfy, workflow, workflow.bindings.copy(batchSize = v), ::update)
                }
                BindingField("参考图 LoadImage", workflow, workflow.bindings.referenceImage) { v ->
                    updateWorkflow(comfy, workflow, workflow.bindings.copy(referenceImage = v), ::update)
                }
                BasicComponent(
                    title = "删除当前工作流",
                    summary = workflow.name,
                    onClick = {
                        val remaining = comfy.workflows.filter { it.id != workflow.id }
                        update(
                            comfy.copy(
                                workflows = remaining,
                                selectedWorkflowId = remaining.firstOrNull()?.id.orEmpty(),
                                model = remaining.firstOrNull()?.name
                                    ?: io.github.mangi.eta.data.model.ComfyUiImageConfig.DEFAULT_MODEL,
                            ),
                        )
                    },
                )
            }
        } else {
            Text(
                text = "还没有工作流：在 ComfyUI 里用「保存 (API 格式)」导出 JSON，粘贴到下面导入。",
                fontSize = 13.sp,
            )
        }

        // 导入新工作流
        val nameState = remember { TextFieldState("") }
        val jsonState = remember { TextFieldState("") }
        TextField(
            state = nameState,
            lineLimits = TextFieldLineLimits.SingleLine,
            label = "新工作流名称",
            modifier = Modifier.fillMaxWidth(),
        )
        TextField(
            state = jsonState,
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 8),
            label = "粘贴 API 格式工作流 JSON",
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp),
        )
        BasicComponent(
            title = "导入工作流",
            summary = "自动识别正/负提示词、种子、宽高、参考图绑定",
            onClick = {
                val raw = jsonState.text.toString().trim()
                try {
                    val bindings = ComfyUiWorkflowEngine.detectBindings(raw)
                    val name = nameState.text.toString().trim()
                        .ifEmpty { "工作流 ${comfy.workflows.size + 1}" }
                    val workflow = ComfyUiWorkflow(
                        id = "wf_" + UUID.randomUUID().toString().replace("-", "").take(12),
                        name = name,
                        workflowJson = raw,
                        bindings = bindings,
                    )
                    update(
                        comfy.copy(
                            workflows = comfy.workflows + workflow,
                            selectedWorkflowId = workflow.id,
                            model = workflow.name,
                        ),
                    )
                    status = "已导入「$name」，正向绑定 ${bindings.positivePrompt.ifEmpty { "未识别" }}"
                    error = null
                } catch (e: ComfyUiWorkflowEngine.WorkflowException) {
                    error = e.message
                    status = null
                }
            },
        )
    }
}

private fun updateWorkflow(
    comfy: io.github.mangi.eta.data.model.ComfyUiImageConfig,
    workflow: ComfyUiWorkflow,
    bindings: ComfyUiWorkflowBindings,
    update: (io.github.mangi.eta.data.model.ComfyUiImageConfig) -> Unit,
) {
    update(
        comfy.copy(
            workflows = comfy.workflows.map {
                if (it.id == workflow.id) it.copy(bindings = bindings) else it
            },
        ),
    )
}

@Composable
private fun BindingField(
    label: String,
    workflow: ComfyUiWorkflow,
    value: String,
    onChange: (String) -> Unit,
) {
    key(workflow.id, label) {
        TextField(
            state = rememberDraftTextFieldState(value) { onChange(it.trim()) },
            lineLimits = TextFieldLineLimits.SingleLine,
            label = label,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
