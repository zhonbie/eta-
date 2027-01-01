package io.github.mangi.eta.agent.ssh

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * ssh_hosts / ssh_exec 工具的执行层。
 *
 * 安全边界：
 * - 只连接用户已保存的主机，凭据只从本机 Keystore 加密存储读出、只传给 JSch，
 *   不进入工具参数、返回值或日志；
 * - 主机指纹必须已被用户在界面信任（TOFU 落盘且绑定当前目标），
 *   工具调用绝不弹窗、绝不静默信任新指纹，未信任直接返回 HOST_KEY_UNTRUSTED；
 * - 输出截断、超时钳制见 [truncateSshOutput] / [clampSshExecTimeoutSeconds]。
 */
internal object SshAgentTools {
    // 与界面层 SshConnectionManager 共用同一份选择状态（只有主机 id，不含凭据）。
    private const val PREFS_NAME = "ssh_ui_prefs"
    private const val KEY_SELECTED_HOST_ID = "selected_host_id"

    fun execute(context: Context, name: String, args: JSONObject): String = when (name) {
        "ssh_hosts" -> listHosts(context)
        "ssh_exec" -> exec(context, args)
        else -> error("UNKNOWN_TOOL", "未知 SSH 工具：$name")
    }

    /** 当前选中的远程主机 id（与界面共用同一选择状态）；运行期注入远程段落时兜底用。 */
    internal fun selectedHostId(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED_HOST_ID, null)

    private fun listHosts(context: Context): String {
        val store = SshHostStore(context)
        val hosts = runCatching { store.list() }.getOrElse {
            return error("SSH_STORE_FAILED", "无法读取已保存的 SSH 主机")
        }
        val selected = selectedHostId(context)
        val array = JSONArray()
        hosts.forEach { host ->
            array.put(
                JSONObject()
                    .put("host_id", host.id)
                    .put("name", host.name)
                    .put("target", host.target)
                    .put("auth_type", host.authType.name.lowercase())
                    .put("connection_mode", host.connectionMode.name.lowercase())
                    .put("selected", host.id == selected)
                    .put("credential_pending", host.credentialPending)
                    .put("fingerprint_trusted", host.effectiveKnownFingerprint != null)
                    .put("working_directory", host.workingDirectory),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("hosts", array)
            .put("selected_host_id", selected ?: JSONObject.NULL)
            .toString()
    }

    private fun exec(context: Context, args: JSONObject): String {
        val command = args.optString("command").trim()
        if (command.isEmpty()) return error("INVALID_ARGUMENT", "command 不能为空")
        val store = SshHostStore(context)
        val hosts = runCatching { store.list() }.getOrElse {
            return error("SSH_STORE_FAILED", "无法读取已保存的 SSH 主机")
        }
        if (hosts.isEmpty()) {
            return error("SSH_NO_HOSTS", "还没有保存的 SSH 主机，请用户先在远程主机页添加")
        }
        val requested = args.optString("host_id").trim()
        val host = when {
            requested.isNotEmpty() ->
                hosts.firstOrNull { it.id == requested }
                    ?: hosts.firstOrNull { it.name == requested }
                    ?: return error(
                        "SSH_HOST_NOT_FOUND",
                        "找不到主机「$requested」，先调用 ssh_hosts 查看可用 host_id",
                    )
            else -> {
                val selected = selectedHostId(context)
                hosts.firstOrNull { it.id == selected }
                    ?: return error(
                        "SSH_NO_SELECTED_HOST",
                        "未指定 host_id 且当前没有选中的远程主机，先调用 ssh_hosts 并指定 host_id",
                    )
            }
        }
        // 待补凭据（备份恢复后未补填）直接明确报错，不拿空凭据试连接。
        if (host.credentialPending) {
            return error(
                "SSH_CREDENTIAL_PENDING",
                "主机「${host.name}」待补凭据：备份不含密码/私钥，请用户先在远程主机页编辑这台主机补填凭据，再重试",
            )
        }
        // 工具不弹窗：指纹未信任（或已绑定到旧目标）直接拒绝，
        // 让用户先在界面连接一次完成 TOFU 确认。
        if (host.effectiveKnownFingerprint == null) {
            return error(
                "HOST_KEY_UNTRUSTED",
                "主机「${host.name}」的指纹尚未被信任。请用户先在远程主机页连接一次并确认指纹，再重试",
            )
        }
        val credential = runCatching { store.get(host.id)?.second }.getOrNull()
            ?: return error("SSH_STORE_FAILED", "无法读取该主机的凭据")
        val timeoutSeconds = clampSshExecTimeoutSeconds(
            if (args.has("timeout_seconds")) args.optInt("timeout_seconds") else null,
        )
        val cwd = args.optString("cwd").trim().ifEmpty { host.workingDirectory.trim() }
        val session = SshSession(
            host = host,
            credential = credential,
            // 双保险：即便指纹中途变化也拒绝，绝不在工具里静默信任。
            hostKeyDecision = { false },
            onHostKeyAccepted = { _, _ -> },
        )
        return try {
            session.connectSessionOnly(
                timeoutMs = 15_000,
                prepareMode = true,
                includeStartupCommand = true,
            )
            val result = session.exec(
                command = command,
                timeoutMs = timeoutSeconds * 1_000L,
                cwd = cwd.ifEmpty { null },
            )
            val (stdout, stdoutTruncated) = truncateSshOutput(result.stdout)
            val (stderr, stderrTruncated) = truncateSshOutput(result.stderr, 4_000)
            JSONObject()
                .put("ok", !result.timedOut)
                .put("host_id", host.id)
                .put("host_name", host.name)
                .put("command", command)
                .put("exit_code", result.exitCode ?: JSONObject.NULL)
                .put("timed_out", result.timedOut)
                .put("stdout", stdout)
                .put("stderr", stderr)
                .put("truncated", result.truncated || stdoutTruncated || stderrTruncated)
                .put("managed_status", session.managedStatus ?: JSONObject.NULL)
                .put("local_forward", session.activeForward?.localAddress ?: JSONObject.NULL)
                .toString()
        } catch (failure: SshConnectException) {
            error(
                code = "SSH_" + failure.kind.name,
                message = when (failure.kind) {
                    SshConnectError.HOST_KEY_REJECTED,
                    SshConnectError.HOST_KEY_CHANGED_REJECTED,
                    SshConnectError.HOST_KEY_UNTRUSTED,
                    -> "主机指纹未被信任或已变更，已拒绝连接；请用户在远程主机页核对指纹"
                    SshConnectError.CREDENTIAL_PENDING ->
                        "该主机待补凭据，请用户先在远程主机页编辑补填密码/私钥"
                    SshConnectError.AUTH_FAILED -> "SSH 认证失败，检查该主机的凭据"
                    SshConnectError.MODE_SETUP_FAILED ->
                        "连接方式准备失败（托管实例启动或已有实例隧道），检查启动命令/转发端口"
                    else -> "SSH 连接失败（${failure.kind.name}）"
                },
            )
        } catch (_: Exception) {
            error("SSH_ERROR", "SSH 执行失败")
        } finally {
            session.close()
        }
    }

    private fun error(code: String, message: String): String =
        JSONObject().put("ok", false).put("code", code).put("message", message).toString()
}
