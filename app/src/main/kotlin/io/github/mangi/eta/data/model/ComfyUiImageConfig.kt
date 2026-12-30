package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

/** ComfyUI 渠道：连用户自建服务器。凭据不在这里，走 ImageGenCredentials 加密存储。 */
@Serializable
internal enum class ComfyUiAuthMode {
    NONE,
    BEARER,
    BASIC,
}

@Serializable
internal data class ComfyUiWorkflowBindings(
    /** 形如 "6.text"：节点 id + 输入名。空表示未绑定。 */
    val positivePrompt: String = "",
    val negativePrompt: String = "",
    val seed: String = "",
    val width: String = "",
    val height: String = "",
    val batchSize: String = "",
    val referenceImage: String = "",
)

@Serializable
internal data class ComfyUiWorkflow(
    val id: String,
    val name: String,
    /** ComfyUI 导出的 API 格式工作流 JSON 原文。 */
    val workflowJson: String,
    val bindings: ComfyUiWorkflowBindings = ComfyUiWorkflowBindings(),
)

@Serializable
internal data class ComfyUiImageConfig(
    val linkedProviderId: String = ImageGenSettings.STANDALONE_LINK_ID,
    /** 展示用名称（当前工作流名），不参与请求。 */
    val model: String = DEFAULT_MODEL,
    val baseUrl: String = DEFAULT_BASE_URL,
    val authMode: ComfyUiAuthMode = ComfyUiAuthMode.NONE,
    val username: String = "",
    val workflows: List<ComfyUiWorkflow> = emptyList(),
    val selectedWorkflowId: String = "",
) {
    fun selectedWorkflow(): ComfyUiWorkflow? =
        workflows.firstOrNull { it.id == selectedWorkflowId } ?: workflows.firstOrNull()

    companion object {
        const val DEFAULT_MODEL = "ComfyUI"
        const val DEFAULT_BASE_URL = "http://127.0.0.1:8188"
    }
}
