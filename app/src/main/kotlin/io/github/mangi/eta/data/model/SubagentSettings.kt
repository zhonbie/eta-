package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

/**
 * Subagent 运行与模型配置。
 *
 * - [modelId]：独立子分身（`fork = false`）的工作模型；为空表示跟随当前会话主模型并复用前缀缓存，
 *   指定轻量/快速模型时支持“主模型规划指挥 + 子智能体并行检索与编码执行”。
 * - `fork = true` 的派生子分身始终沿用父会话当前模型，以保证完整历史前缀缓存与推理块兼容。
 */
@Serializable
internal data class SubagentSettings(
    val modelId: String? = null,
    val reasoningEffort: String? = null,
    val maxConcurrent: Int = DEFAULT_MAX_CONCURRENT,
    val maxSteps: Int = DEFAULT_MAX_STEPS,
    val autoSteps: Boolean = true,
    val maxDepth: Int = 1,
    val allowModelSelection: Boolean = false,
    val allowedModelIds: List<String> = emptyList(),
) {
    val resolvedReasoningEffort: ReasoningEffort?
        get() = ReasoningEffort.fromWireValue(reasoningEffort)

    val effectiveMaxConcurrent: Int
        get() = maxConcurrent.coerceIn(MIN_MAX_CONCURRENT, MAX_MAX_CONCURRENT)

    val effectiveMaxSteps: Int
        get() = maxSteps.coerceIn(MIN_MAX_STEPS, MAX_MAX_STEPS)

    val effectiveMaxDepth: Int
        get() = maxDepth.coerceIn(1, 3)

    /** 每次派发独立计算。无有效建议时，短只读查证采用小预算，其他任务保留完整上限。 */
    fun stepBudget(requested: Int?, readonly: Boolean, prompt: String): Int {
        if (!autoSteps) return effectiveMaxSteps
        val fallback = if (readonly && prompt.length <= 240) 12 else effectiveMaxSteps
        return (requested?.takeIf { it > 0 } ?: fallback).coerceIn(MIN_MAX_STEPS, effectiveMaxSteps)
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT = 3
        const val MIN_MAX_CONCURRENT = 1
        const val MAX_MAX_CONCURRENT = 8

        const val DEFAULT_MAX_STEPS = 24
        const val MIN_MAX_STEPS = 8
        const val MAX_MAX_STEPS = 64

        val CONCURRENT_CHOICES = listOf(2, 3, 4, 6, 8)
        val MAX_STEPS_CHOICES = listOf(8, 16, 24, 32, 48, 64)
    }
}
