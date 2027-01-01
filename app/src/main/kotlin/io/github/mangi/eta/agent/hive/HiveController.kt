package io.github.mangi.eta.agent.hive

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * 蜂巢界面层 controller（候选1增量深化）：把 [HiveManager] 的四条 StateFlow
 * 合成一条 [HiveControllerState]，界面意图统一走 [HiveIntent]。
 * 调度、审批、持久化与执行仍由 HiveManager 负责，这里不复制业务规则，
 * 只收敛界面与调度器之间的 interface，改布局时不必再摸调度细节。
 */
internal data class HiveControllerState(
    val tasks: List<HiveTask> = emptyList(),
    val approvals: List<HiveApproval> = emptyList(),
    val seatConfigs: List<HiveSeatConfig> = emptyList(),
    val members: List<HiveMember> = emptyList(),
) {
    val pendingApprovalCount: Int
        get() = approvals.count { it.status == HiveApprovalStatus.PENDING }
    val runningTaskCount: Int
        get() = tasks.count { it.status == HiveTaskStatus.RUNNING }
}

/** 界面发给蜂巢的意图；需要返回值的操作（分发/加成员）仍直调 HiveManager。 */
internal sealed interface HiveIntent {
    data class Approve(val approvalId: String) : HiveIntent
    data class Reject(val approvalId: String) : HiveIntent
    data object ClearFinished : HiveIntent
    data class UpdateSeatConfig(val config: HiveSeatConfig) : HiveIntent
    data class UpdateMemberPermission(
        val memberId: String,
        val permission: HiveSeatPermission,
    ) : HiveIntent
    data class RemoveMember(val memberId: String) : HiveIntent
}

internal object HiveController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val state: StateFlow<HiveControllerState> = combine(
        HiveManager.tasks,
        HiveManager.approvals,
        HiveManager.seatConfigs,
        HiveManager.members,
    ) { tasks, approvals, seatConfigs, members ->
        HiveControllerState(
            tasks = tasks,
            approvals = approvals,
            seatConfigs = seatConfigs,
            members = members,
        )
    }.stateIn(scope, SharingStarted.Eagerly, HiveControllerState())

    fun onIntent(intent: HiveIntent) {
        when (intent) {
            is HiveIntent.Approve -> HiveManager.approve(intent.approvalId)
            is HiveIntent.Reject -> HiveManager.reject(intent.approvalId)
            HiveIntent.ClearFinished -> HiveManager.clearFinished()
            is HiveIntent.UpdateSeatConfig -> HiveManager.updateSeatConfig(intent.config)
            is HiveIntent.UpdateMemberPermission ->
                HiveManager.updateMemberPermission(intent.memberId, intent.permission)
            is HiveIntent.RemoveMember -> HiveManager.removeMember(intent.memberId)
        }
    }
}
