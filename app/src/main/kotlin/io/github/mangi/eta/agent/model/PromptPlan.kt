package io.github.mangi.eta.agent.model

/**
 * Prompt 计划纯值对象（候选3增量深化）：一次系统提示词组装先算成 [PromptPlan]
 * ——每段一个 [PromptSectionTag] 标签、是否纳入、字符预算——再由
 * [AgentPromptBuilder] 照计划拼文本。计划本身不含文本、不读配置，纯逻辑可单测；
 * 省 token 的裁剪决策从此有唯一出处，不再散落在拼装代码的布尔表达式里。
 * 本批只把既有判定搬进计划，纳入/排除结果与抽取前逐段一致。
 */
internal enum class PromptSectionTag {
    CORE,
    GUI,
    PHONE_CONTEXT,
    TERMINAL_AND_FILES,
    WEB_AND_BROWSER,
    SUBAGENT,
    TEACHING,
    MEMORY,
    SKILL,
    CUSTOM_EXECUTION,
}

/** 一段的计划：标签 + 是否纳入 + 字符预算（0 表示未设预算）。 */
internal data class PromptSectionPlan(
    val tag: PromptSectionTag,
    val included: Boolean,
    val budgetChars: Int = 0,
)

/** 字符预算：总量上限与单段上限，0 表示不限。 */
internal data class PromptBudget(
    val maxTotalChars: Int = 0,
    val maxSectionChars: Int = 0,
) {
    fun sectionBudget(tag: PromptSectionTag): Int = maxSectionChars

    /** 给定各段实际字符数，是否在预算内；未设上限的维度不约束。 */
    fun withinBudget(sectionChars: Map<PromptSectionTag, Int>): Boolean {
        if (maxSectionChars > 0 && sectionChars.values.any { it > maxSectionChars }) return false
        if (maxTotalChars > 0 && sectionChars.values.sum() > maxTotalChars) return false
        return true
    }
}

internal data class PromptPlan(
    val sections: List<PromptSectionPlan>,
    val visibleToolNames: Set<String>? = null,
    val budget: PromptBudget = PromptBudget(),
) {
    fun includes(tag: PromptSectionTag): Boolean =
        sections.firstOrNull { it.tag == tag }?.included == true

    val includedTags: Set<PromptSectionTag>
        get() = sections.filter { it.included }.map { it.tag }.toSet()

    /** 已纳入段的预算合计（未设预算的段记 0）。 */
    val totalBudgetChars: Int
        get() = sections.filter { it.included }.sumOf { it.budgetChars }

    companion object {
        /**
         * 由既有判定结果组装计划。参数即抽取前 buildSystemMessages 里的
         * 各段布尔量，逐段对应，保证行为不变。
         */
        fun of(
            hasGuiTools: Boolean,
            hasPhoneContextTools: Boolean,
            hasTerminalTools: Boolean,
            hasWebOrBrowserTools: Boolean,
            hasSubagentTools: Boolean,
            teachingIncluded: Boolean,
            visibleToolNames: Set<String>? = null,
            budget: PromptBudget = PromptBudget(),
        ): PromptPlan = PromptPlan(
            sections = listOf(
                PromptSectionPlan(PromptSectionTag.CORE, included = true, budget.sectionBudget(PromptSectionTag.CORE)),
                PromptSectionPlan(PromptSectionTag.GUI, hasGuiTools, budget.sectionBudget(PromptSectionTag.GUI)),
                PromptSectionPlan(PromptSectionTag.PHONE_CONTEXT, hasPhoneContextTools, budget.sectionBudget(PromptSectionTag.PHONE_CONTEXT)),
                PromptSectionPlan(PromptSectionTag.TERMINAL_AND_FILES, hasTerminalTools, budget.sectionBudget(PromptSectionTag.TERMINAL_AND_FILES)),
                PromptSectionPlan(PromptSectionTag.WEB_AND_BROWSER, hasWebOrBrowserTools, budget.sectionBudget(PromptSectionTag.WEB_AND_BROWSER)),
                PromptSectionPlan(PromptSectionTag.SUBAGENT, hasSubagentTools, budget.sectionBudget(PromptSectionTag.SUBAGENT)),
                PromptSectionPlan(PromptSectionTag.TEACHING, teachingIncluded, budget.sectionBudget(PromptSectionTag.TEACHING)),
            ),
            visibleToolNames = visibleToolNames,
            budget = budget,
        )
    }
}
