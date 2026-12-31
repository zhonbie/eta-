package io.github.mangi.eta.agent.imagegen.comfyui

import io.github.mangi.eta.data.model.ComfyUiWorkflow
import io.github.mangi.eta.data.model.ComfyUiWorkflowBindings
import org.json.JSONObject

/**
 * ComfyUI API 格式工作流的解析、字段自动绑定与请求组装。
 * API 格式形如 {"6":{"class_type":"CLIPTextEncode","inputs":{"text":"..."}}, ...}。
 */
internal object ComfyUiWorkflowEngine {

    class WorkflowException(message: String) : RuntimeException(message)

    fun parse(workflowJson: String): JSONObject {
        val root = runCatching { JSONObject(workflowJson) }.getOrElse {
            throw WorkflowException("工作流不是合法的 JSON，请在 ComfyUI 里用「保存 (API 格式)」导出后再导入")
        }
        if (root.length() == 0) throw WorkflowException("工作流为空")
        var nodeCount = 0
        val keys = root.keys()
        while (keys.hasNext()) {
            val node = root.optJSONObject(keys.next()) ?: continue
            if (node.has("class_type") && node.optJSONObject("inputs") != null) nodeCount++
        }
        if (nodeCount == 0) {
            throw WorkflowException("没有识别到 ComfyUI 节点，请确认导入的是 API 格式工作流（不是普通保存格式）")
        }
        return root
    }

    /**
     * 自动识别常用绑定：
     * - 正/负提示词：CLIPTextEncode 节点的 text，标题含 negative/负 的判为负向；
     *   无法区分时按节点顺序第一个正向、第二个负向。
     * - 种子：KSampler/KSamplerAdvanced 的 seed 或 noise_seed。
     * - 宽高/张数：EmptyLatentImage 的 width/height/batch_size。
     * - 参考图：LoadImage 的 image。
     */
    fun detectBindings(workflowJson: String): ComfyUiWorkflowBindings {
        val root = parse(workflowJson)
        var positive = ""
        var negative = ""
        var seed = ""
        var width = ""
        var height = ""
        var batch = ""
        var refImage = ""
        val textNodes = mutableListOf<Pair<String, String>>() // nodeId to title
        val ids = root.keys().asSequence().sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }.toList()
        for (id in ids) {
            val node = root.optJSONObject(id) ?: continue
            val classType = node.optString("class_type")
            val inputs = node.optJSONObject("inputs") ?: continue
            val title = node.optJSONObject("_meta")?.optString("title").orEmpty()
            when {
                classType == "CLIPTextEncode" && inputs.has("text") && inputs.opt("text") is String ->
                    textNodes += id to title
                (classType == "KSampler" || classType == "KSamplerAdvanced") && seed.isEmpty() -> {
                    seed = when {
                        inputs.has("seed") -> "$id.seed"
                        inputs.has("noise_seed") -> "$id.noise_seed"
                        else -> ""
                    }
                }
                classType == "EmptyLatentImage" -> {
                    if (inputs.has("width")) width = "$id.width"
                    if (inputs.has("height")) height = "$id.height"
                    if (inputs.has("batch_size")) batch = "$id.batch_size"
                }
                classType == "LoadImage" && inputs.has("image") && refImage.isEmpty() ->
                    refImage = "$id.image"
            }
        }
        val negativeNode = textNodes.firstOrNull {
            it.second.contains("negative", ignoreCase = true) || it.second.contains("负")
        }
        val positiveNode = textNodes.firstOrNull {
            it != negativeNode &&
                (it.second.contains("positive", ignoreCase = true) || it.second.contains("正"))
        } ?: textNodes.firstOrNull { it != negativeNode }
        if (positiveNode != null) positive = "${positiveNode.first}.text"
        val resolvedNegative = negativeNode ?: textNodes.firstOrNull { it != positiveNode }
        if (resolvedNegative != null) negative = "${resolvedNegative.first}.text"
        return ComfyUiWorkflowBindings(
            positivePrompt = positive,
            negativePrompt = negative,
            seed = seed,
            width = width,
            height = height,
            batchSize = batch,
            referenceImage = refImage,
        )
    }

    data class ApplyParams(
        val prompt: String,
        val negativePrompt: String? = null,
        val seed: Long? = null,
        val width: Int? = null,
        val height: Int? = null,
        val count: Int = 1,
        val uploadedImageName: String? = null,
    )

    /** 把参数写进工作流副本并返回可提交 /prompt 的 JSON。绑定指向不存在的节点时直接报错。 */
    fun apply(workflow: ComfyUiWorkflow, params: ApplyParams): JSONObject {
        val root = parse(workflow.workflowJson)
        val b = workflow.bindings
        if (b.positivePrompt.isBlank()) {
            throw WorkflowException("工作流「${workflow.name}」还没绑定正向提示词节点，请在设置里检查绑定")
        }
        setBound(root, b.positivePrompt, params.prompt, "正向提示词")
        if (params.negativePrompt != null && b.negativePrompt.isNotBlank()) {
            setBound(root, b.negativePrompt, params.negativePrompt, "负向提示词")
        }
        if (params.seed != null && b.seed.isNotBlank()) {
            setBound(root, b.seed, params.seed, "种子")
        }
        if (params.width != null && b.width.isNotBlank()) {
            setBound(root, b.width, params.width, "宽度")
        }
        if (params.height != null && b.height.isNotBlank()) {
            setBound(root, b.height, params.height, "高度")
        }
        if (b.batchSize.isNotBlank()) {
            setBound(root, b.batchSize, params.count.coerceIn(1, 4), "张数")
        }
        if (params.uploadedImageName != null) {
            if (b.referenceImage.isBlank()) {
                throw WorkflowException("工作流「${workflow.name}」没有参考图（LoadImage）节点，无法图生图；请换一个带 LoadImage 的工作流")
            }
            setBound(root, b.referenceImage, params.uploadedImageName, "参考图")
        }
        return root
    }

    private fun setBound(root: JSONObject, binding: String, value: Any, label: String) {
        val dot = binding.lastIndexOf('.')
        if (dot <= 0 || dot == binding.length - 1) {
            throw WorkflowException("${label}绑定「$binding」格式不对，应为 节点id.输入名，如 6.text")
        }
        val nodeId = binding.substring(0, dot)
        val inputName = binding.substring(dot + 1)
        val inputs = root.optJSONObject(nodeId)?.optJSONObject("inputs")
            ?: throw WorkflowException("${label}绑定的节点 $nodeId 在工作流里不存在，请重新检查绑定")
        if (!inputs.has(inputName)) {
            throw WorkflowException("${label}绑定的输入 $binding 在工作流里不存在，请重新检查绑定")
        }
        inputs.put(inputName, value)
    }
}
