package io.github.mangi.eta.agent.ssh

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/**
 * ssh_hosts / ssh_exec / ssh_codex 工具的执行层。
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
        "ssh_codex" -> codex(context, args)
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


    /**
     * 远程 Codex 会话复用表：键为「主机 id + 对话键」，值为 Codex thread_id。
     * 只存会话 id（不含凭据/提示词）；进程重启后丢失，下一次新开会话，
     * 不假装还记得上次上下文。
     */
    private val codexSessions = ConcurrentHashMap<String, String>()

    /** 远程 Codex 一次执行的结果；失败时 [errorCode]/[errorMessage] 如实说明。 */
    internal data class SshCodexResult(
        val ok: Boolean,
        val text: String = "",
        val sessionId: String? = null,
        val resumed: Boolean = false,
        val exitCode: Int? = null,
        val timedOut: Boolean = false,
        val truncated: Boolean = false,
        val status: String? = null,
        val errorCode: String? = null,
        val errorMessage: String? = null,
        val inputTokens: Int? = null,
        val cachedTokens: Int? = null,
        val outputTokens: Int? = null,
    )

    private fun codex(context: Context, args: JSONObject): String {
        val prompt = args.optString("prompt").trim()
        if (prompt.isEmpty()) return error("INVALID_ARGUMENT", "prompt 不能为空")
        val requested = args.optString("host_id").trim()
        val store = SshHostStore(context)
        val hosts = runCatching { store.list() }.getOrElse {
            return error("SSH_STORE_FAILED", "无法读取已保存的 SSH 主机")
        }
        val host = resolveHost(hosts, requested, context)
            ?: return error(
                "SSH_HOST_NOT_FOUND",
                if (requested.isEmpty()) {
                    "未指定 host_id 且当前没有选中的远程主机，先调用 ssh_hosts 并指定 host_id"
                } else {
                    "找不到主机「$requested」，先调用 ssh_hosts 查看可用 host_id"
                },
            )
        val timeoutSeconds = clampSshCodexTimeoutSeconds(
            if (args.has("timeout_seconds")) args.optInt("timeout_seconds") else null,
        )
        val fresh = args.optBoolean("fresh_session", false)
        val result = runRemoteCodex(
            context = context,
            host = host,
            prompt = prompt,
            sessionKey = "tool:" + host.id,
            timeoutSeconds = timeoutSeconds,
            freshSession = fresh,
        )
        val (text, textTruncated) = truncateSshOutput(result.text)
        return JSONObject()
            .put("ok", result.ok)
            .put("host_id", host.id)
            .put("host_name", host.name)
            .put("connection_mode", host.connectionMode.name.lowercase())
            .put("working_directory", host.workingDirectory)
            .put("codex_status", result.status ?: JSONObject.NULL)
            .put("session_id", result.sessionId ?: JSONObject.NULL)
            .put("resumed_session", result.resumed)
            .put("exit_code", result.exitCode ?: JSONObject.NULL)
            .put("timed_out", result.timedOut)
            .put("truncated", result.truncated || textTruncated)
            .put("reply", text)
            .put("code", result.errorCode ?: JSONObject.NULL)
            .put("message", result.errorMessage ?: JSONObject.NULL)
            .toString()
    }

    private fun resolveHost(hosts: List<SshHost>, requested: String, context: Context): SshHost? =
        if (requested.isNotEmpty()) {
            hosts.firstOrNull { it.id == requested } ?: hosts.firstOrNull { it.name == requested }
        } else {
            val selected = selectedHostId(context)
            hosts.firstOrNull { it.id == selected }
        }

    /**
     * 在远程主机上真实执行 Codex（ssh exec 通道启动/复用会话，工作目录为
     * 主机保存的 workingDirectory）。连接准备阶段先探测：未装/目录不存在直接
     * 返回对应错误码，不假装执行。同一 [sessionKey] 复用上次 thread_id 续跑；
     * 续跑失败（会话已失效）时清掉记录新开一次，并在结果里标 resumed=false。
     * [shouldCancel] 为真时断开 SSH 通道并返回 CODEX_CANCELLED。
     * 阻塞调用，须在后台线程执行。
     */
    internal fun runRemoteCodex(
        context: Context,
        host: SshHost,
        prompt: String,
        sessionKey: String,
        timeoutSeconds: Int = 600,
        freshSession: Boolean = false,
        shouldCancel: () -> Boolean = { false },
    ): SshCodexResult {
        if (host.credentialPending) {
            return SshCodexResult(
                ok = false,
                errorCode = "SSH_CREDENTIAL_PENDING",
                errorMessage = "主机「${host.name}」待补凭据：请先在远程主机页编辑这台主机补填凭据，再重试",
            )
        }
        if (host.effectiveKnownFingerprint == null) {
            return SshCodexResult(
                ok = false,
                errorCode = "HOST_KEY_UNTRUSTED",
                errorMessage = "主机「${host.name}」的指纹尚未被信任。请先在远程主机页连接一次并确认指纹，再重试",
            )
        }
        val store = SshHostStore(context)
        val credential = runCatching { store.get(host.id)?.second }.getOrNull()
            ?: return SshCodexResult(
                ok = false,
                errorCode = "SSH_STORE_FAILED",
                errorMessage = "无法读取该主机的凭据",
            )
        val mapKey = host.id + "|" + sessionKey
        if (freshSession) codexSessions.remove(mapKey)
        val resumeId = codexSessions[mapKey]
        val first = runCodexOnce(host, credential, prompt, resumeId, timeoutSeconds, shouldCancel)
        if (first.ok || resumeId == null || first.timedOut ||
            first.errorCode == "CODEX_CANCELLED" ||
            first.errorCode == "CODEX_NOT_INSTALLED" ||
            first.errorCode == "CODEX_WORKDIR_MISSING"
        ) {
            if (first.ok) {
                first.sessionId?.let { codexSessions[mapKey] = it }
            }
            return first
        }
        // 续跑的会话多半已失效（远程清理/换机）：清记录新开一次，成败都如实返回。
        codexSessions.remove(mapKey)
        val retry = runCodexOnce(host, credential, prompt, null, timeoutSeconds, shouldCancel)
        if (retry.ok) {
            retry.sessionId?.let { codexSessions[mapKey] = it }
        }
        return retry
    }

    private fun runCodexOnce(
        host: SshHost,
        credential: SshCredential,
        prompt: String,
        resumeSessionId: String?,
        timeoutSeconds: Int,
        shouldCancel: () -> Boolean,
    ): SshCodexResult {
        val session = SshSession(
            host = host,
            credential = credential,
            hostKeyDecision = { false },
            onHostKeyAccepted = { _, _ -> },
        )
        return try {
            session.connectSessionOnly(
                timeoutMs = 15_000,
                prepareMode = true,
                includeStartupCommand = true,
            )
            // Codex Agent 模式连接准备已探测；非该模式的主机也允许 ssh_codex，
            // 但同样先探测，未装就如实报错，不等 codex 命令以 127 含糊失败。
            val status = session.managedStatus?.takeIf { it.startsWith("codex:") }
                ?: runCatching {
                    val probe = session.exec(sshCodexProbeCommand(host), timeoutMs = 30_000)
                    probe.stdout.lineSequence().map { it.trim() }
                        .firstOrNull { it.startsWith("codex:") }
                }.getOrNull()
                ?: "codex:probe-failed"
            when (status) {
                "codex:not-installed" -> return SshCodexResult(
                    ok = false,
                    status = status,
                    errorCode = "CODEX_NOT_INSTALLED",
                    errorMessage = "远程主机「${host.name}」未安装 Codex（未找到 codex 命令）。" +
                        "请先在远程安装 Codex CLI 并登录，再重连这台主机复检",
                )
                "codex:workdir-missing" -> return SshCodexResult(
                    ok = false,
                    status = status,
                    errorCode = "CODEX_WORKDIR_MISSING",
                    errorMessage = "远程工作目录「${host.workingDirectory}」不存在，" +
                        "请在远程创建该目录，或在主机编辑页改工作目录",
                )
                "codex:probe-failed" -> return SshCodexResult(
                    ok = false,
                    status = status,
                    errorCode = "CODEX_PROBE_FAILED",
                    errorMessage = "远程 Codex 探测失败（codex --version 无输出），" +
                        "请进终端手动运行 codex --version 检查",
                )
            }
            if (shouldCancel()) {
                return SshCodexResult(
                    ok = false,
                    status = status,
                    errorCode = "CODEX_CANCELLED",
                    errorMessage = "已取消远程 Codex 执行",
                )
            }
            // exec 阻塞收集输出；放子线程跑，主线程轮询取消并断开通道。
            var execResult: SshExecResult? = null
            var execFailure: Exception? = null
            val worker = thread(name = "ssh-codex", isDaemon = true) {
                try {
                    execResult = session.exec(
                        command = buildSshCodexCommand(prompt, resumeSessionId),
                        timeoutMs = clampSshCodexTimeoutSeconds(timeoutSeconds) * 1_000L,
                        cwd = host.workingDirectory.trim().ifEmpty { null },
                    )
                } catch (failure: Exception) {
                    execFailure = failure
                }
            }
            var cancelled = false
            while (worker.isAlive) {
                if (shouldCancel()) {
                    cancelled = true
                    runCatching { session.close() }
                    break
                }
                worker.join(200)
            }
            worker.join(3_000)
            if (cancelled) {
                return SshCodexResult(
                    ok = false,
                    status = status,
                    resumed = resumeSessionId != null,
                    errorCode = "CODEX_CANCELLED",
                    errorMessage = "已取消远程 Codex 执行（SSH 通道已断开，远程进程可能仍在收尾）",
                )
            }
            execFailure?.let { throw it }
            val result = execResult ?: return SshCodexResult(
                ok = false,
                status = status,
                errorCode = "CODEX_NO_RESULT",
                errorMessage = "远程 Codex 未返回结果",
            )
            parseCodexJsonl(result, status, resumed = resumeSessionId != null)
        } catch (failure: SshConnectException) {
            SshCodexResult(
                ok = false,
                errorCode = "SSH_" + failure.kind.name,
                errorMessage = when (failure.kind) {
                    SshConnectError.HOST_KEY_REJECTED,
                    SshConnectError.HOST_KEY_CHANGED_REJECTED,
                    SshConnectError.HOST_KEY_UNTRUSTED,
                    -> "主机指纹未被信任或已变更，已拒绝连接；请在远程主机页核对指纹"
                    SshConnectError.CREDENTIAL_PENDING ->
                        "该主机待补凭据，请先在远程主机页编辑补填密码/私钥"
                    SshConnectError.AUTH_FAILED -> "SSH 认证失败，检查该主机的凭据"
                    SshConnectError.MODE_SETUP_FAILED ->
                        "连接方式准备失败，检查这台主机的连接方式配置"
                    else -> "SSH 连接失败（${failure.kind.name}），远程 Codex 未执行"
                },
            )
        } catch (_: Exception) {
            SshCodexResult(
                ok = false,
                errorCode = "CODEX_ERROR",
                errorMessage = "远程 Codex 执行失败",
            )
        } finally {
            runCatching { session.close() }
        }
    }

    /**
     * 解析 `codex exec --json` 的 JSONL 事件：取 thread_id、最后一条
     * agent_message 正文、turn.completed 用量与 error/turn.failed 信息。
     * 解析不出正文时回退到原始输出尾部，绝不编造回复。
     */
    private fun parseCodexJsonl(
        result: SshExecResult,
        status: String,
        resumed: Boolean,
    ): SshCodexResult {
        var sessionId: String? = null
        var reply: String? = null
        var failureMessage: String? = null
        var inputTokens: Int? = null
        var cachedTokens: Int? = null
        var outputTokens: Int? = null
        result.stdout.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (!trimmed.startsWith("{")) return@forEach
            val event = runCatching { JSONObject(trimmed) }.getOrNull() ?: return@forEach
            when (event.optString("type")) {
                "thread.started" -> sessionId =
                    event.optString("thread_id").ifBlank { sessionId }
                "item.completed" -> {
                    val item = event.optJSONObject("item")
                    if (item?.optString("type") == "agent_message") {
                        item.optString("text").takeIf { it.isNotBlank() }?.let { reply = it }
                    }
                }
                "turn.completed" -> {
                    val usage = event.optJSONObject("usage")
                    if (usage != null) {
                        inputTokens = usage.optInt("input_tokens").takeIf { usage.has("input_tokens") }
                        cachedTokens = usage.optInt("cached_input_tokens")
                            .takeIf { usage.has("cached_input_tokens") }
                        outputTokens = usage.optInt("output_tokens").takeIf { usage.has("output_tokens") }
                    }
                }
                "turn.failed", "error" -> {
                    val message = event.optJSONObject("error")?.optString("message")
                        ?: event.optString("message")
                    if (!message.isNullOrBlank()) failureMessage = message
                }
            }
        }
        val ok = !result.timedOut && result.exitCode == 0 && reply != null
        val fallbackText = reply ?: result.stdout.trim().takeLast(4_000)
        return SshCodexResult(
            ok = ok,
            text = fallbackText,
            sessionId = sessionId,
            resumed = resumed,
            exitCode = result.exitCode,
            timedOut = result.timedOut,
            truncated = result.truncated,
            status = status,
            errorCode = when {
                ok -> null
                result.timedOut -> "CODEX_TIMEOUT"
                else -> "CODEX_FAILED"
            },
            errorMessage = when {
                ok -> null
                result.timedOut -> "远程 Codex 执行超时，已断开通道；远程任务可能未完成"
                else -> failureMessage
                    ?: result.stderr.trim().takeLast(1_000).ifBlank {
                        "远程 Codex 执行失败（退出码 ${result.exitCode}）"
                    }
            },
            inputTokens = inputTokens,
            cachedTokens = cachedTokens,
            outputTokens = outputTokens,
        )
    }

    private fun error(code: String, message: String): String =
        JSONObject().put("ok", false).put("code", code).put("message", message).toString()
}
