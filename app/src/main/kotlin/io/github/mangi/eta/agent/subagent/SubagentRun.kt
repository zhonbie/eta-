package io.github.mangi.eta.agent.subagent

/**
 * 子智能体运行状态的密封类型（架构深化候选5）。
 *
 * Wire / Room 里仍存 [SubagentActivitySnapshot.status] 裸字符串（零迁移），
 * 但跨过快照边界后一律经 [SubagentRun] 投影成密封状态，UI 不再反复
 * 与 STATUS_* 字符串比对；未知值保留原文，不静默吞掉。
 */
internal sealed interface SubagentRunStatus {
    val wireValue: String
    val isActive: Boolean get() = this is Queued || this is Running

    data object Queued : SubagentRunStatus {
        override val wireValue: String = SubagentActivitySnapshot.STATUS_QUEUED
    }

    data object Running : SubagentRunStatus {
        override val wireValue: String = SubagentActivitySnapshot.STATUS_RUNNING
    }

    data object Completed : SubagentRunStatus {
        override val wireValue: String = SubagentActivitySnapshot.STATUS_COMPLETED
    }

    data object Failed : SubagentRunStatus {
        override val wireValue: String = SubagentActivitySnapshot.STATUS_FAILED
    }

    data object Cancelled : SubagentRunStatus {
        override val wireValue: String = SubagentActivitySnapshot.STATUS_CANCELLED
    }

    data class Unknown(override val wireValue: String) : SubagentRunStatus

    companion object {
        fun fromWire(raw: String): SubagentRunStatus = when (raw) {
            Queued.wireValue -> Queued
            Running.wireValue -> Running
            Completed.wireValue -> Completed
            Failed.wireValue -> Failed
            Cancelled.wireValue -> Cancelled
            else -> Unknown(raw)
        }
    }
}

/** 子智能体单步状态的密封类型；未知值保留原文。 */
internal sealed interface SubagentStepStatus {
    val wireValue: String

    data object Running : SubagentStepStatus {
        override val wireValue: String = SubagentStepSnapshot.STATUS_RUNNING
    }

    data object Success : SubagentStepStatus {
        override val wireValue: String = SubagentStepSnapshot.STATUS_SUCCESS
    }

    data object Failed : SubagentStepStatus {
        override val wireValue: String = SubagentStepSnapshot.STATUS_FAILED
    }

    data class Unknown(override val wireValue: String) : SubagentStepStatus

    companion object {
        fun fromWire(raw: String): SubagentStepStatus = when (raw) {
            Running.wireValue -> Running
            Success.wireValue -> Success
            Failed.wireValue -> Failed
            else -> Unknown(raw)
        }
    }
}

/** 子智能体单步种类的密封类型；未知值保留原文。 */
internal sealed interface SubagentStepKind {
    val wireValue: String

    data object Thinking : SubagentStepKind {
        override val wireValue: String = SubagentStepSnapshot.KIND_THINKING
    }

    data object Tool : SubagentStepKind {
        override val wireValue: String = SubagentStepSnapshot.KIND_TOOL
    }

    data class Unknown(override val wireValue: String) : SubagentStepKind

    companion object {
        fun fromWire(raw: String): SubagentStepKind = when (raw) {
            Thinking.wireValue -> Thinking
            Tool.wireValue -> Tool
            else -> Unknown(raw)
        }
    }
}

/** 停止原因的密封类型；只区分 UI 需要单独提示的上限类，其余保留原文。 */
internal sealed interface SubagentStopReason {
    val wireValue: String

    data object MaxSteps : SubagentStopReason {
        override val wireValue: String = SubagentActivitySnapshot.STOP_MAX_STEPS
    }

    data class Other(override val wireValue: String) : SubagentStopReason

    companion object {
        fun fromWire(raw: String): SubagentStopReason =
            if (raw == MaxSteps.wireValue) MaxSteps else Other(raw)
    }
}

/** 子智能体语义模式的密封类型，徽标文案由 UI 按模式取本地化字符串。 */
internal sealed interface SubagentMode {
    data object General : SubagentMode
    data object Readonly : SubagentMode
    data object Fork : SubagentMode
    data object ForkReadonly : SubagentMode
    data class Custom(val label: String) : SubagentMode
}

/** 单步的聚合视图：字段直达快照，kind/status 已密封。 */
internal data class SubagentStepRun(val snapshot: SubagentStepSnapshot) {
    val id: String get() = snapshot.id
    val title: String get() = snapshot.title
    val detail: String get() = snapshot.detail
    val toolName: String get() = snapshot.toolName
    val kind: SubagentStepKind get() = SubagentStepKind.fromWire(snapshot.kind)
    val status: SubagentStepStatus get() = SubagentStepStatus.fromWire(snapshot.status)
}

/**
 * 子智能体运行聚合根：包装持久化快照，对外只暴露密封状态与派生事实。
 * 快照本身仍是 wire/Room 的存储形态，[snapshot] 仅供需要完整字段的
 * 检视面板与持久化回填使用。
 */
internal data class SubagentRun(val snapshot: SubagentActivitySnapshot) {
    val status: SubagentRunStatus get() = SubagentRunStatus.fromWire(snapshot.status)
    val stopReason: SubagentStopReason get() = SubagentStopReason.fromWire(snapshot.stopReason)
    val isActive: Boolean get() = status.isActive
    val steps: List<SubagentStepRun> get() = snapshot.steps.map(::SubagentStepRun)
    val children: List<SubagentRun> get() = snapshot.children.map(::SubagentRun)

    val mode: SubagentMode
        get() {
            val raw = snapshot.subagentType.trim()
            return when {
                (snapshot.forked && snapshot.readonly) || raw == "fork·ro" -> SubagentMode.ForkReadonly
                snapshot.forked || raw == SubagentActivitySnapshot.MODE_FORK -> SubagentMode.Fork
                snapshot.readonly || raw == SubagentActivitySnapshot.MODE_READONLY -> SubagentMode.Readonly
                raw.isBlank() || raw == SubagentActivitySnapshot.DEFAULT_MODE_LABEL -> SubagentMode.General
                else -> SubagentMode.Custom(raw)
            }
        }

    companion object {
        fun decode(raw: String?): SubagentRun? =
            SubagentActivitySnapshot.decode(raw)?.let(::SubagentRun)
    }
}
