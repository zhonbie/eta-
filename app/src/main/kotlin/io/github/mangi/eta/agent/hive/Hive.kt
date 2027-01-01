package io.github.mangi.eta.agent.hive

import kotlinx.serialization.Serializable

/**
 * 蜂巢跨网的数据模型与纯逻辑（clean-room 自研，不含任何第三方源码）。
 *
 * 席位 = 本机 + 已保存的 SSH 主机。任务由手机直连各主机经现有 ssh_exec
 * 通道并行执行，不经过任何官方中继；本机席位在应用沙盒 shell 执行。
 * 这里只放可单测的纯逻辑：敏感命令判定、只读判定、两种模式的任务分发、
 * 任务状态归纳。持久化与执行分别在 [HiveStore] / [HiveManager]。
 */

/** 本机席位的固定 id；SSH 席位 id 直接用主机 id。 */
internal const val HIVE_LOCAL_SEAT_ID = "local"

/**
 * 席位/成员权限：
 * - [EXECUTE] 全部放行：普通命令直接执行，敏感命令仍进审批队列；
 * - [ASK_EACH] 每次询问：每条命令都进审批队列，批准才执行；
 * - [READ_ONLY] 只读：只读命令直接执行，其余进审批队列。
 */
@Serializable
internal enum class HiveSeatPermission { READ_ONLY, EXECUTE, ASK_EACH }

/** 成员的 Agent 种类（界面标识；执行通道同为所在席位的 shell）。 */
@Serializable
internal enum class HiveAgentKind { CODEX, DSH }

/** 蜂巢两种协作模式。 */
@Serializable
internal enum class HiveMode {
    /** 房间分工：多条子任务轮流拆给各席位。 */
    ROOM,

    /** 各想各的：同一任务发给每个席位各自执行，结果并排对比。 */
    INDEPENDENT,
}

@Serializable
internal enum class HiveSubtaskStatus { PENDING, RUNNING, WAITING_APPROVAL, DONE, FAILED }

@Serializable
internal enum class HiveTaskStatus { PENDING, RUNNING, DONE, FAILED }

@Serializable
internal enum class HiveApprovalStatus { PENDING, APPROVED, REJECTED }

@Serializable
internal enum class HiveApprovalReason { SENSITIVE, READ_ONLY_SEAT, ASK_EACH }

/** 席位在本机的持久配置；主机开了「自动加入蜂巢」时 joined 不看这里。 */
@Serializable
internal data class HiveSeatConfig(
    val seatId: String,
    val permission: HiveSeatPermission = HiveSeatPermission.EXECUTE,
    val joined: Boolean = false,
    /**
     * 和其他设备互通：开时该席位成员可被拉进群、经本机分发一起做事；
     * 关时群分发跳过该席位（单独点节点发命令不受影响）。
     */
    val interop: Boolean = true,
)

/**
 * 蜂巢成员：某台设备（席位）上的一个 Agent 实例，可重复添加同一种类，
 * 每个实例独立昵称/模型/权限。模型记在成员配置上（白泽现有模型列表里选）；
 * 当前分发执行的是命令，经所在席位的 shell 通道跑。
 */
@Serializable
internal data class HiveMember(
    val id: String,
    val seatId: String,
    val kind: HiveAgentKind,
    val nickname: String,
    /** 选中的模型 id；空表示默认模型。 */
    val modelId: String = "",
    val modelName: String = "",
    val permission: HiveSeatPermission = HiveSeatPermission.ASK_EACH,
    val createdAt: Long = 0L,
)

@Serializable
internal data class HiveSubtask(
    val id: String,
    val seatId: String,
    val seatName: String,
    val command: String,
    val status: HiveSubtaskStatus = HiveSubtaskStatus.PENDING,
    val exitCode: Int? = null,
    val stdout: String = "",
    val stderr: String = "",
    /** 失败原因（脱敏短文案，不含凭据）。 */
    val error: String = "",
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
)

@Serializable
internal data class HiveTask(
    val id: String,
    val title: String,
    val mode: HiveMode,
    val createdAt: Long,
    val subtasks: List<HiveSubtask> = emptyList(),
    val status: HiveTaskStatus = HiveTaskStatus.PENDING,
) {
    val finishedCount: Int
        get() = subtasks.count {
            it.status == HiveSubtaskStatus.DONE || it.status == HiveSubtaskStatus.FAILED
        }
    val doneCount: Int get() = subtasks.count { it.status == HiveSubtaskStatus.DONE }
    val failedCount: Int get() = subtasks.count { it.status == HiveSubtaskStatus.FAILED }
}

/** 统一审批队列条目：敏感命令或只读席位的非只读命令先停在这里。 */
@Serializable
internal data class HiveApproval(
    val id: String,
    val taskId: String,
    val subtaskId: String,
    val seatId: String,
    val seatName: String,
    val command: String,
    val reason: HiveApprovalReason,
    /** 命中的敏感类别短标签（如「递归删除」），只读席位拦截时为空。 */
    val sensitiveLabel: String = "",
    val createdAt: Long,
    val status: HiveApprovalStatus = HiveApprovalStatus.PENDING,
    val decidedAt: Long = 0L,
)

/** 蜂巢全部持久状态（加密落盘，见 [HiveStore]）。 */
@Serializable
internal data class HivePersistedState(
    val seatConfigs: List<HiveSeatConfig> = emptyList(),
    val tasks: List<HiveTask> = emptyList(),
    val approvals: List<HiveApproval> = emptyList(),
    val members: List<HiveMember> = emptyList(),
    /**
     * 默认成员是否已播种。播种后置 true 并持久化：用户把默认成员删光后
     * 重启不再复活。旧存档无此字段时按 false 解码，首次启动补播种/补标记。
     */
    val seededDefaultMembers: Boolean = false,
)

/** 分发时选中的一个席位（界面组装，含当时的权限快照）。 */
internal data class HiveSeatSelection(
    val seatId: String,
    val seatName: String,
    val permission: HiveSeatPermission,
)

/**
 * 敏感命令判定：命中返回类别标签，未命中返回 null。
 * 命中不等于禁止——进审批队列，用户批准后才执行、拒绝标记失败。
 * 宁可多拦：宁愿用户多点一次批准，也不要误删/关机/提权悄悄跑掉。
 */
internal fun hiveSensitiveLabel(command: String): String? {
    val text = command.trim()
    if (text.isEmpty()) return null
    for ((regex, label) in HIVE_SENSITIVE_PATTERNS) {
        if (regex.containsMatchIn(text)) return label
    }
    return null
}

private val HIVE_SENSITIVE_PATTERNS: List<Pair<Regex, String>> = listOf(
    // 递归/强制删除
    Regex("""(?i)\brm\s+(-[a-z]*[rf][a-z]*\s+)*-[a-z]*[rf][a-z]*\b""") to "递归/强制删除",
    Regex("""(?i)\brm\s+[^|;&]*--(recursive|force)\b""") to "递归/强制删除",
    Regex("""(?i)\bfind\b[^|;&]*\s-delete\b""") to "批量删除",
    Regex("""(?i)\b(shred|wipefs)\b""") to "擦除数据",
    // 关机/重启
    Regex("""(?i)\b(shutdown|poweroff|reboot|halt)\b""") to "关机/重启",
    Regex("""(?i)\binit\s+[06]\b""") to "关机/重启",
    Regex("""(?i)\bsystemctl\s+(poweroff|reboot|halt)\b""") to "关机/重启",
    // 格式化/写裸设备
    Regex("""(?i)\bmkfs(\.\w+)?\b""") to "格式化磁盘",
    Regex("""(?i)\bdd\b[^|;&]*\bof=/dev/""") to "写裸设备",
    Regex(""">\s*/dev/(sd|nvme|mmcblk|vd)""") to "写裸设备",
    Regex("""(?i)\b(fdisk|parted|sgdisk)\b""") to "修改分区",
    // 改密码/账号
    Regex("""(?i)\b(passwd|chpasswd|usermod|useradd|userdel|groupadd|groupdel|visudo)\b""") to "修改账号/密码",
    // 提权
    Regex("""(?i)(^|[|;&]\s*)(sudo|doas)\b""") to "提权执行",
    Regex("""(?i)(^|[|;&]\s*)su\s+(-\s*)?(\w+\s*)?$""") to "切换用户",
    Regex("""(?i)\bchmod\s+(-[a-z]*r[a-z]*\s+)?(777|a\+rwx)\b""") to "放宽权限",
    Regex("""(?i)\bchown\s+-[a-z]*r""") to "递归改属主",
    // 停服务/关防火墙
    Regex("""(?i)\bsystemctl\s+(stop|disable|mask|kill)\b""") to "停止服务",
    Regex("""(?i)\b(iptables|nft)\b[^|;&]*\s(-F|--flush)\b""") to "清空防火墙",
    Regex("""(?i)\bufw\s+disable\b""") to "关闭防火墙",
    Regex("""(?i)\bservice\s+\S+\s+stop\b""") to "停止服务",
    // 远程脚本直跑 / 写系统目录
    Regex("""(?i)\b(curl|wget)\b[^|]*\|\s*(sudo\s+)?(sh|bash|zsh)\b""") to "远程脚本直跑",
    Regex(""">>?\s*/etc/""") to "写系统配置",
    Regex("""(?i)\btee\b[^|;&]*\s/etc/""") to "写系统配置",
    // fork 炸弹与杀 init
    Regex(""":\s*\(\s*\)\s*\{""") to "Fork 炸弹",
    Regex("""(?i)\bkill\s+(-9\s+1|-KILL\s+1)\b""") to "杀 init 进程",
    Regex("""(?i)\bkillall\b""") to "批量杀进程",
)

/** 只读命令白名单首词；不在表内的一律不算只读。 */
private val HIVE_READ_ONLY_COMMANDS = setOf(
    "ls", "cat", "pwd", "whoami", "hostname", "df", "free", "uptime", "ps",
    "date", "uname", "id", "head", "tail", "grep", "wc", "stat", "file",
    "du", "echo", "which", "groups", "last", "ss", "netstat", "ip", "ping",
)

/**
 * 是否只读命令：首词在白名单、且不含 shell 组合/重定向/替换元字符。
 * 含 `;` `&` `|` `>` `<` 反引号 `$(` 换行的都不算只读（组合后无法保证）。
 */
internal fun hiveIsReadOnlyCommand(command: String): Boolean {
    val text = command.trim()
    if (text.isEmpty()) return false
    if (text.any { it in ";&|><`\n" } || "$(" in text || "\${" in text) return false
    if (hiveSensitiveLabel(text) != null) return false
    val first = text.split(Regex("""\s+""")).firstOrNull()?.substringAfterLast('/') ?: return false
    if (first !in HIVE_READ_ONLY_COMMANDS) return false
    // find 不在白名单；grep 的危险参数不存在，但 tail -f 会挂住，仍按只读处理靠超时兜底。
    return true
}

/**
 * 一条子任务是否需要先审批：敏感命令永远要；只读席位的非只读命令也要。
 * 返回 null 表示可直接执行。
 */
internal fun hiveApprovalReason(
    command: String,
    permission: HiveSeatPermission,
): Pair<HiveApprovalReason, String>? {
    hiveSensitiveLabel(command)?.let { return HiveApprovalReason.SENSITIVE to it }
    if (permission == HiveSeatPermission.ASK_EACH) {
        return HiveApprovalReason.ASK_EACH to ""
    }
    if (permission == HiveSeatPermission.READ_ONLY && !hiveIsReadOnlyCommand(command)) {
        return HiveApprovalReason.READ_ONLY_SEAT to ""
    }
    return null
}

/**
 * 两种模式的分发（纯逻辑）：
 * - 房间分工：命令文本每行一条子任务，轮流分给选中席位；
 * - 各想各的：整段命令原样发给每个席位，各自执行后对比。
 * 返回 (席位, 命令) 列表；席位或命令为空返回空表。
 */
internal fun hiveDistribute(
    mode: HiveMode,
    commandsText: String,
    seats: List<HiveSeatSelection>,
): List<Pair<HiveSeatSelection, String>> {
    if (seats.isEmpty()) return emptyList()
    return when (mode) {
        HiveMode.ROOM -> commandsText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { index, command -> seats[index % seats.size] to command }
            .toList()
        HiveMode.INDEPENDENT -> {
            val command = commandsText.trim()
            if (command.isEmpty()) emptyList() else seats.map { it to command }
        }
    }
}

/** 由子任务状态归纳任务状态。 */
internal fun hiveTaskStatus(subtasks: List<HiveSubtask>): HiveTaskStatus {
    if (subtasks.isEmpty()) return HiveTaskStatus.PENDING
    val allPending = subtasks.all { it.status == HiveSubtaskStatus.PENDING }
    if (allPending) return HiveTaskStatus.PENDING
    val allTerminal = subtasks.all {
        it.status == HiveSubtaskStatus.DONE || it.status == HiveSubtaskStatus.FAILED
    }
    if (!allTerminal) return HiveTaskStatus.RUNNING
    return if (subtasks.any { it.status == HiveSubtaskStatus.FAILED }) {
        HiveTaskStatus.FAILED
    } else {
        HiveTaskStatus.DONE
    }
}

/** 落盘前截断输出，避免任务板无限膨胀。 */
internal fun hiveTruncateOutput(text: String, limit: Int = 8_000): String =
    if (text.length <= limit) text else text.take(limit) + "\n…（已截断）"

/** 成员种类显示名：本机 DSH 席位就是白泽本身，云机 DSH 保留真实 DSH。 */
internal fun hiveAgentKindLabel(kind: HiveAgentKind, seatId: String? = null): String = when (kind) {
    HiveAgentKind.CODEX -> "Codex"
    HiveAgentKind.DSH -> if (seatId == HIVE_LOCAL_SEAT_ID) "白泽" else "DSH"
}

/** 自动昵称：种类名，已占用时加序号（Codex、Codex 2、Codex 3…）。 */
internal fun hiveAutoNickname(
    kind: HiveAgentKind,
    existing: List<HiveMember>,
    seatId: String? = null,
): String {
    val taken = existing.map { it.nickname }.toSet()
    val base = hiveAgentKindLabel(kind, seatId)
    if (base !in taken) return base
    var index = 2
    while ("$base $index" in taken) index++
    return "$base $index"
}

/** 某席位上某类成员的数量（添加成员页 Codex×n / DSH×n 计数）。 */
internal fun hiveMemberCount(
    members: List<HiveMember>,
    seatId: String,
    kind: HiveAgentKind,
): Int = members.count { it.seatId == seatId && it.kind == kind }

/**
 * 播种默认成员：本机 Codex + 白泽各一个（权限默认每次询问）。
 * - 已播种（[HivePersistedState.seededDefaultMembers]）原样返回，删光不复活；
 * - 已有成员（老用户升级）不强加默认成员，只补播种标记；
 * - 无成员且未播种时补齐两名默认成员并置标记。
 */
internal fun hiveSeedDefaultMembers(
    state: HivePersistedState,
    nowMillis: Long,
): HivePersistedState {
    // 老版本本机默认成员叫 DSH，自动昵称迁移为白泽（用户自取昵称不动）。
    val migrated = state.copy(
        members = state.members.map { member ->
            if (member.seatId == HIVE_LOCAL_SEAT_ID &&
                member.kind == HiveAgentKind.DSH &&
                Regex("^DSH( \\d+)?$").matches(member.nickname)
            ) {
                member.copy(nickname = "白泽" + member.nickname.removePrefix("DSH"))
            } else {
                member
            }
        },
    )
    if (migrated.seededDefaultMembers) return migrated
    if (migrated.members.isNotEmpty()) return migrated.copy(seededDefaultMembers = true)
    val seeded = listOf(HiveAgentKind.CODEX, HiveAgentKind.DSH).map { kind ->
        HiveMember(
            id = "hive-seed-" + kind.name.lowercase(),
            seatId = HIVE_LOCAL_SEAT_ID,
            kind = kind,
            nickname = hiveAgentKindLabel(kind, HIVE_LOCAL_SEAT_ID),
            permission = HiveSeatPermission.ASK_EACH,
            createdAt = nowMillis,
        )
    }
    return migrated.copy(members = seeded, seededDefaultMembers = true)
}

/** 拉群默认选择：可入群成员全勾，队长优先第一个 Codex，否则第一个成员。 */
internal data class HiveGroupDefaultSelection(
    val checkedMemberIds: Set<String>,
    val leaderId: String?,
)

internal fun hiveDefaultGroupSelection(
    eligibleMembers: List<HiveMember>,
): HiveGroupDefaultSelection = HiveGroupDefaultSelection(
    checkedMemberIds = eligibleMembers.map { it.id }.toSet(),
    leaderId = eligibleMembers.firstOrNull { it.kind == HiveAgentKind.CODEX }?.id
        ?: eligibleMembers.firstOrNull()?.id,
)
