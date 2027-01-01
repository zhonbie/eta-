package io.github.mangi.eta.agent.hive

import android.content.Context
import io.github.mangi.eta.agent.ssh.SshAgentTools
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 蜂巢调度器（进程内单例）：任务分发、并行执行、审批队列、状态持久化。
 *
 * - 手机直连多 SSH 调度：远程席位走现有 ssh_exec 执行通道
 *   （[SshAgentTools]，含指纹已信任/待补凭据等全部校验），各席位并行，
 *   不依赖任何官方中继；本机席位在应用沙盒 `/system/bin/sh` 执行。
 * - 敏感命令与只读席位的非只读命令默认拦截进统一审批队列：
 *   批准才真正执行，拒绝把子任务标记失败。审批决定与任务板都持久化，
 *   应用重启后待审批仍在（执行中的子任务重启后标记失败，不假装还在跑）。
 * - 命令与输出只进加密存储，不写日志。
 */
internal object HiveManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var store: HiveStore? = null

    private val lock = Any()
    private var state = HivePersistedState()

    private val _tasks = MutableStateFlow<List<HiveTask>>(emptyList())
    val tasks: StateFlow<List<HiveTask>> = _tasks.asStateFlow()

    private val _approvals = MutableStateFlow<List<HiveApproval>>(emptyList())
    val approvals: StateFlow<List<HiveApproval>> = _approvals.asStateFlow()

    private val _seatConfigs = MutableStateFlow<List<HiveSeatConfig>>(emptyList())
    val seatConfigs: StateFlow<List<HiveSeatConfig>> = _seatConfigs.asStateFlow()

    private val _members = MutableStateFlow<List<HiveMember>>(emptyList())
    val members: StateFlow<List<HiveMember>> = _members.asStateFlow()

    /** 读取持久状态。重复调用无副作用；上次进程遗留的执行中子任务标记失败。 */
    fun initialize(context: Context) {
        if (store != null) return
        synchronized(lock) {
            if (store != null) return
            val app = context.applicationContext
            appContext = app
            val hiveStore = HiveStore(app)
            store = hiveStore
            val loaded = runCatching { hiveStore.load() }.getOrDefault(HivePersistedState())
            // 进程被杀时正在跑的子任务不可能还在跑：如实标记失败，不留假状态。
            val recovered = loaded.copy(
                tasks = loaded.tasks.map { task ->
                    val subtasks = task.subtasks.map { subtask ->
                        if (subtask.status == HiveSubtaskStatus.RUNNING ||
                            subtask.status == HiveSubtaskStatus.PENDING
                        ) {
                            // 待审批的子任务保持等待（审批队列还在）；其余未完成标记失败。
                            val waiting = loaded.approvals.any {
                                it.subtaskId == subtask.id &&
                                    it.status == HiveApprovalStatus.PENDING
                            }
                            if (waiting) {
                                subtask.copy(status = HiveSubtaskStatus.WAITING_APPROVAL)
                            } else {
                                subtask.copy(
                                    status = HiveSubtaskStatus.FAILED,
                                    error = "应用重启，执行中断",
                                    finishedAt = System.currentTimeMillis(),
                                )
                            }
                        } else {
                            subtask
                        }
                    }
                    task.copy(subtasks = subtasks, status = hiveTaskStatus(subtasks))
                },
            )
            // 默认成员播种（本机 Codex+白泽）；已播种删光不复活，见 hiveSeedDefaultMembers。
            state = hiveSeedDefaultMembers(recovered, System.currentTimeMillis())
            publishLocked()
            persistLocked()
        }
    }

    fun seatConfig(seatId: String): HiveSeatConfig =
        _seatConfigs.value.firstOrNull { it.seatId == seatId } ?: HiveSeatConfig(seatId)

    /** 保存席位权限/加入状态（自动加入的主机不依赖 joined，但权限照样存）。 */
    fun updateSeatConfig(config: HiveSeatConfig) {
        synchronized(lock) {
            state = state.copy(
                seatConfigs = state.seatConfigs.filterNot { it.seatId == config.seatId } + config,
            )
            publishLocked()
            persistLocked()
        }
    }

    /** 添加一个成员实例（昵称留空自动分配）；返回新建成员。 */
    fun addMember(
        seatId: String,
        kind: HiveAgentKind,
        nickname: String,
        modelId: String,
        modelName: String,
        permission: HiveSeatPermission = HiveSeatPermission.ASK_EACH,
    ): HiveMember {
        synchronized(lock) {
            val member = HiveMember(
                id = UUID.randomUUID().toString(),
                seatId = seatId,
                kind = kind,
                nickname = nickname.trim().ifEmpty {
                    hiveAutoNickname(kind, state.members.filter { it.seatId == seatId }, seatId)
                },
                modelId = modelId,
                modelName = modelName,
                permission = permission,
                createdAt = System.currentTimeMillis(),
            )
            state = state.copy(members = state.members + member)
            publishLocked()
            persistLocked()
            return member
        }
    }

    /** 更新成员权限（全部放行/每次询问/只读），立即持久化。 */
    fun updateMemberPermission(memberId: String, permission: HiveSeatPermission) {
        synchronized(lock) {
            state = state.copy(
                members = state.members.map {
                    if (it.id == memberId) it.copy(permission = permission) else it
                },
            )
            publishLocked()
            persistLocked()
        }
    }

    /** 移除一个成员实例（不影响所在席位与历史任务）。 */
    fun removeMember(memberId: String) {
        synchronized(lock) {
            state = state.copy(members = state.members.filterNot { it.id == memberId })
            publishLocked()
            persistLocked()
        }
    }

    /** 某席位当前在做什么：正在执行的子任务命令；空闲返回 null。 */
    fun currentActivity(seatId: String): String? =
        _tasks.value.asReversed().firstNotNullOfOrNull { task ->
            task.subtasks.firstOrNull {
                it.seatId == seatId && it.status == HiveSubtaskStatus.RUNNING
            }?.command
        }

    /**
     * 分发一个蜂巢任务。返回新建任务 id；席位或命令为空返回 null。
     * 需要审批的子任务停在等待审批，其余立即并行执行。
     */
    fun dispatch(
        title: String,
        mode: HiveMode,
        commandsText: String,
        seats: List<HiveSeatSelection>,
    ): String? {
        val assignments = hiveDistribute(mode, commandsText, seats)
        if (assignments.isEmpty()) return null
        val now = System.currentTimeMillis()
        val taskId = UUID.randomUUID().toString()
        val subtasks = mutableListOf<HiveSubtask>()
        val newApprovals = mutableListOf<HiveApproval>()
        val runnable = mutableListOf<String>()
        for ((seat, command) in assignments) {
            val subtaskId = UUID.randomUUID().toString()
            val gate = hiveApprovalReason(command, seat.permission)
            if (gate == null) {
                subtasks += HiveSubtask(
                    id = subtaskId,
                    seatId = seat.seatId,
                    seatName = seat.seatName,
                    command = command,
                )
                runnable += subtaskId
            } else {
                subtasks += HiveSubtask(
                    id = subtaskId,
                    seatId = seat.seatId,
                    seatName = seat.seatName,
                    command = command,
                    status = HiveSubtaskStatus.WAITING_APPROVAL,
                )
                newApprovals += HiveApproval(
                    id = UUID.randomUUID().toString(),
                    taskId = taskId,
                    subtaskId = subtaskId,
                    seatId = seat.seatId,
                    seatName = seat.seatName,
                    command = command,
                    reason = gate.first,
                    sensitiveLabel = gate.second,
                    createdAt = now,
                )
            }
        }
        val task = HiveTask(
            id = taskId,
            title = title.trim().ifEmpty { assignments.first().second.take(40) },
            mode = mode,
            createdAt = now,
            subtasks = subtasks,
            status = hiveTaskStatus(subtasks),
        )
        synchronized(lock) {
            state = state.copy(
                tasks = state.tasks + task,
                approvals = state.approvals + newApprovals,
            )
            publishLocked()
            persistLocked()
        }
        if (runnable.isNotEmpty()) {
            scope.launch {
                coroutineScope {
                    runnable.map { subtaskId ->
                        async { runSubtask(taskId, subtaskId) }
                    }.awaitAll()
                }
            }
        }
        return taskId
    }

    /** 批准一条审批：标记批准并真正执行对应子任务（不再二次拦截）。 */
    fun approve(approvalId: String) {
        val target = synchronized(lock) {
            val approval = state.approvals.firstOrNull {
                it.id == approvalId && it.status == HiveApprovalStatus.PENDING
            } ?: return
            state = state.copy(
                approvals = state.approvals.map {
                    if (it.id == approvalId) {
                        it.copy(
                            status = HiveApprovalStatus.APPROVED,
                            decidedAt = System.currentTimeMillis(),
                        )
                    } else {
                        it
                    }
                },
            )
            publishLocked()
            persistLocked()
            approval
        }
        scope.launch { runSubtask(target.taskId, target.subtaskId) }
    }

    /** 拒绝一条审批：对应子任务标记失败，绝不执行。 */
    fun reject(approvalId: String) {
        synchronized(lock) {
            val approval = state.approvals.firstOrNull {
                it.id == approvalId && it.status == HiveApprovalStatus.PENDING
            } ?: return
            state = state.copy(
                approvals = state.approvals.map {
                    if (it.id == approvalId) {
                        it.copy(
                            status = HiveApprovalStatus.REJECTED,
                            decidedAt = System.currentTimeMillis(),
                        )
                    } else {
                        it
                    }
                },
            )
            publishLocked()
            persistLocked()
            updateSubtaskLocked(approval.taskId, approval.subtaskId) { subtask ->
                subtask.copy(
                    status = HiveSubtaskStatus.FAILED,
                    error = "审批已拒绝，未执行",
                    finishedAt = System.currentTimeMillis(),
                )
            }
        }
    }

    /** 清空已结束的任务与已决定的审批记录（待审批与进行中保留）。 */
    fun clearFinished() {
        synchronized(lock) {
            state = state.copy(
                tasks = state.tasks.filter {
                    it.status == HiveTaskStatus.PENDING || it.status == HiveTaskStatus.RUNNING
                },
                approvals = state.approvals.filter { it.status == HiveApprovalStatus.PENDING },
            )
            publishLocked()
            persistLocked()
        }
    }

    private suspend fun runSubtask(taskId: String, subtaskId: String) {
        val subtask = synchronized(lock) {
            val found = state.tasks.firstOrNull { it.id == taskId }
                ?.subtasks?.firstOrNull { it.id == subtaskId } ?: return
            updateSubtaskLocked(taskId, subtaskId) {
                it.copy(
                    status = HiveSubtaskStatus.RUNNING,
                    startedAt = System.currentTimeMillis(),
                    error = "",
                )
            }
            found
        }
        val result = withContext(Dispatchers.IO) { executeOnSeat(subtask) }
        synchronized(lock) {
            updateSubtaskLocked(taskId, subtaskId) {
                it.copy(
                    status = if (result.ok) {
                        HiveSubtaskStatus.DONE
                    } else {
                        HiveSubtaskStatus.FAILED
                    },
                    exitCode = result.exitCode,
                    stdout = hiveTruncateOutput(result.stdout),
                    stderr = hiveTruncateOutput(result.stderr),
                    error = result.error,
                    finishedAt = System.currentTimeMillis(),
                )
            }
        }
    }

    private data class SeatExecResult(
        val ok: Boolean,
        val exitCode: Int?,
        val stdout: String,
        val stderr: String,
        val error: String,
    )

    private fun executeOnSeat(subtask: HiveSubtask): SeatExecResult {
        val context = appContext
            ?: return SeatExecResult(false, null, "", "", "蜂巢未初始化")
        return if (subtask.seatId == HIVE_LOCAL_SEAT_ID) {
            executeLocal(subtask.command)
        } else {
            executeRemote(context, subtask)
        }
    }

    /** 远程席位：复用现有 ssh_exec 通道（含指纹/凭据校验），不新开连接逻辑。 */
    private fun executeRemote(context: Context, subtask: HiveSubtask): SeatExecResult {
        val raw = runCatching {
            SshAgentTools.execute(
                context,
                "ssh_exec",
                JSONObject()
                    .put("host_id", subtask.seatId)
                    .put("command", subtask.command)
                    .put("timeout_seconds", EXEC_TIMEOUT_SECONDS),
            )
        }.getOrElse {
            return SeatExecResult(false, null, "", "", "SSH 执行失败")
        }
        val json = runCatching { JSONObject(raw) }.getOrNull()
            ?: return SeatExecResult(false, null, "", "", "SSH 执行失败")
        if (!json.optBoolean("ok", false) && !json.has("exit_code")) {
            return SeatExecResult(
                ok = false,
                exitCode = null,
                stdout = "",
                stderr = "",
                error = json.optString("message").ifEmpty { "SSH 执行失败" },
            )
        }
        val exitCode = if (json.isNull("exit_code")) null else json.optInt("exit_code")
        val timedOut = json.optBoolean("timed_out", false)
        return SeatExecResult(
            ok = !timedOut && (exitCode == null || exitCode == 0),
            exitCode = exitCode,
            stdout = json.optString("stdout"),
            stderr = json.optString("stderr"),
            error = when {
                timedOut -> "执行超时"
                exitCode != null && exitCode != 0 -> "退出码 $exitCode"
                else -> ""
            },
        )
    }

    /** 本机席位：应用沙盒 shell（无 root），超时强杀，输出限量读取防堵死。 */
    private fun executeLocal(command: String): SeatExecResult {
        val process = runCatching {
            ProcessBuilder("/system/bin/sh", "-c", command).start()
        }.getOrElse {
            return SeatExecResult(false, null, "", "", "本机 shell 启动失败")
        }
        val stdout = BoundedReader(process.inputStream)
        val stderr = BoundedReader(process.errorStream)
        val outThread = Thread(stdout).apply { isDaemon = true; start() }
        val errThread = Thread(stderr).apply { isDaemon = true; start() }
        val finished = runCatching {
            process.waitFor(EXEC_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
        }.getOrDefault(false)
        if (!finished) {
            process.destroyForcibly()
        }
        runCatching { outThread.join(2_000) }
        runCatching { errThread.join(2_000) }
        val exitCode = if (finished) runCatching { process.exitValue() }.getOrNull() else null
        return SeatExecResult(
            ok = finished && exitCode == 0,
            exitCode = exitCode,
            stdout = stdout.text(),
            stderr = stderr.text(),
            error = when {
                !finished -> "执行超时"
                exitCode != null && exitCode != 0 -> "退出码 $exitCode"
                else -> ""
            },
        )
    }

    private class BoundedReader(private val input: InputStream) : Runnable {
        private val buffer = StringBuilder()

        override fun run() {
            runCatching {
                val chunk = ByteArray(4096)
                while (true) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    synchronized(buffer) {
                        if (buffer.length < MAX_CAPTURE_CHARS) {
                            buffer.append(String(chunk, 0, count, Charsets.UTF_8))
                        }
                    }
                }
            }
        }

        fun text(): String = synchronized(buffer) { buffer.toString() }
    }

    /** 须在 lock 内调用：更新子任务并重算任务状态，发布+落盘。 */
    private fun updateSubtaskLocked(
        taskId: String,
        subtaskId: String,
        transform: (HiveSubtask) -> HiveSubtask,
    ) {
        state = state.copy(
            tasks = state.tasks.map { task ->
                if (task.id != taskId) {
                    task
                } else {
                    val subtasks = task.subtasks.map {
                        if (it.id == subtaskId) transform(it) else it
                    }
                    task.copy(subtasks = subtasks, status = hiveTaskStatus(subtasks))
                }
            },
        )
        publishLocked()
        persistLocked()
    }

    private fun publishLocked() {
        _tasks.value = state.tasks
        _approvals.value = state.approvals
        _seatConfigs.value = state.seatConfigs
        _members.value = state.members
    }

    private fun persistLocked() {
        val hiveStore = store ?: return
        runCatching { hiveStore.save(state) }
    }

    private const val EXEC_TIMEOUT_SECONDS = 120
    private const val MAX_CAPTURE_CHARS = 64_000
}
