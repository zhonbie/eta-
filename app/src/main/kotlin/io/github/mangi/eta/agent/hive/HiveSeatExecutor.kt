package io.github.mangi.eta.agent.hive

import android.content.Context
import io.github.mangi.eta.agent.ssh.SshAgentTools
import java.io.InputStream
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * 蜂巢席位执行 seam（候选1增量深化）：调度/审批/持久化仍在 [HiveManager]，
 * 「一条子任务怎么在某个席位上跑」收敛到 [HiveSeatExecutor] interface 后面。
 * 本机与远程是两个 adapter；测试可注入 fake adapter，不必真连 SSH 或起 shell。
 * 行为与抽取前一致：远程走现有 ssh_exec 通道，本机走应用沙盒 shell。
 */
internal data class HiveSeatExecResult(
    val ok: Boolean,
    val exitCode: Int?,
    val stdout: String,
    val stderr: String,
    val error: String,
)

internal interface HiveSeatExecutor {
    fun execute(subtask: HiveSubtask): HiveSeatExecResult
}

/** 按席位 id 选 adapter：本机席位走本机，其余走远程。 */
internal fun hiveSeatExecutorFor(
    seatId: String,
    local: HiveSeatExecutor,
    remote: HiveSeatExecutor,
): HiveSeatExecutor = if (seatId == HIVE_LOCAL_SEAT_ID) local else remote

/** 远程席位 adapter：复用现有 ssh_exec 通道（含指纹/凭据校验），不新开连接逻辑。 */
internal class HiveRemoteSeatExecutor(
    private val contextProvider: () -> Context?,
    private val timeoutSeconds: Int = HIVE_EXEC_TIMEOUT_SECONDS,
) : HiveSeatExecutor {
    override fun execute(subtask: HiveSubtask): HiveSeatExecResult {
        val context = contextProvider()
            ?: return HiveSeatExecResult(false, null, "", "", "蜂巢未初始化")
        val raw = runCatching {
            SshAgentTools.execute(
                context,
                "ssh_exec",
                JSONObject()
                    .put("host_id", subtask.seatId)
                    .put("command", subtask.command)
                    .put("timeout_seconds", timeoutSeconds),
            )
        }.getOrElse {
            return HiveSeatExecResult(false, null, "", "", "SSH 执行失败")
        }
        val json = runCatching { JSONObject(raw) }.getOrNull()
            ?: return HiveSeatExecResult(false, null, "", "", "SSH 执行失败")
        if (!json.optBoolean("ok", false) && !json.has("exit_code")) {
            return HiveSeatExecResult(
                ok = false,
                exitCode = null,
                stdout = "",
                stderr = "",
                error = json.optString("message").ifEmpty { "SSH 执行失败" },
            )
        }
        val exitCode = if (json.isNull("exit_code")) null else json.optInt("exit_code")
        val timedOut = json.optBoolean("timed_out", false)
        return HiveSeatExecResult(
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
}

/** 本机席位 adapter：应用沙盒 shell（无 root），超时强杀，输出限量读取防堵死。 */
internal class HiveLocalSeatExecutor(
    private val timeoutSeconds: Int = HIVE_EXEC_TIMEOUT_SECONDS,
) : HiveSeatExecutor {
    override fun execute(subtask: HiveSubtask): HiveSeatExecResult {
        val process = runCatching {
            ProcessBuilder("/system/bin/sh", "-c", subtask.command).start()
        }.getOrElse {
            return HiveSeatExecResult(false, null, "", "", "本机 shell 启动失败")
        }
        val stdout = BoundedReader(process.inputStream)
        val stderr = BoundedReader(process.errorStream)
        val outThread = Thread(stdout).apply { isDaemon = true; start() }
        val errThread = Thread(stderr).apply { isDaemon = true; start() }
        val finished = runCatching {
            process.waitFor(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        }.getOrDefault(false)
        if (!finished) {
            process.destroyForcibly()
        }
        runCatching { outThread.join(2_000) }
        runCatching { errThread.join(2_000) }
        val exitCode = if (finished) runCatching { process.exitValue() }.getOrNull() else null
        return HiveSeatExecResult(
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
                        if (buffer.length < HIVE_MAX_CAPTURE_CHARS) {
                            buffer.append(String(chunk, 0, count, Charsets.UTF_8))
                        }
                    }
                }
            }
        }

        fun text(): String = synchronized(buffer) { buffer.toString() }
    }
}

internal const val HIVE_EXEC_TIMEOUT_SECONDS = 120
internal const val HIVE_MAX_CAPTURE_CHARS = 64_000
