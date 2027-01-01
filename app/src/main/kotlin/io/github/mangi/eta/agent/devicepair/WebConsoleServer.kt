package io.github.mangi.eta.agent.devicepair

import android.content.Context
import io.github.mangi.eta.agent.hive.HiveManager
import io.github.mangi.eta.agent.ssh.SshHostStore
import io.github.mangi.eta.ui.screens.ssh.SshConnectionManager
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 网页版远程控制台（最小真实版，clean-room 自研）：
 *
 * - 本地 Web 服务只绑局域网地址（site-local IPv4），不绑 0.0.0.0、
 *   不做公网暴露；找不到局域网地址就拒绝启动并说明；
 * - 令牌鉴权：已配对设备的令牌（Cookie 或 Authorization: Bearer），
 *   每次请求都校验，撤销设备后立刻 401；也可在配对页输入一次性配对码
 *   完成配对并拿到设备令牌 Cookie；
 * - 只读状态页：SSH 主机与真实连接状态、蜂巢任务、已登录设备；
 *   不提供任何执行/修改接口；
 * - 开关控制启停（[start]/[stop]），进程内单例，令牌不进日志。
 *
 * 注意：局域网 HTTP 是明文，只应在可信 Wi-Fi 下短时开启，用完关闭。
 */
internal object WebConsoleServer {
    const val PORT = 18765
    private const val COOKIE_NAME = "baize_device_token"

    data class ConsoleState(
        val running: Boolean = false,
        val url: String = "",
        val error: String = "",
    )

    private val _state = MutableStateFlow(ConsoleState())
    val state: StateFlow<ConsoleState> = _state.asStateFlow()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var appContext: Context? = null

    /** 启动控制台。已在运行则直接返回当前状态。 */
    @Synchronized
    fun start(context: Context): ConsoleState {
        if (serverSocket != null) return _state.value
        val app = context.applicationContext
        appContext = app
        PairedDeviceManager.initialize(app)
        HiveManager.initialize(app)
        SshConnectionManager.initialize(app)
        val lanAddress = findLanAddress()
        if (lanAddress == null) {
            val failed = ConsoleState(
                running = false,
                error = "未找到局域网地址，请先连接 Wi-Fi 再开启",
            )
            _state.value = failed
            return failed
        }
        val socket = try {
            ServerSocket(PORT, 16, lanAddress)
        } catch (_: Exception) {
            val failed = ConsoleState(
                running = false,
                error = "端口 $PORT 被占用，无法启动控制台",
            )
            _state.value = failed
            return failed
        }
        serverSocket = socket
        val running = ConsoleState(
            running = true,
            url = "http://" + lanAddress.hostAddress + ":" + PORT + "/",
        )
        _state.value = running
        Thread({ acceptLoop(socket) }, "baize-web-console").apply {
            isDaemon = true
            start()
        }
        return running
    }

    /** 停止控制台：关闭监听，已建立的连接处理完即断。 */
    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = ConsoleState(running = false)
    }

    private fun findLanAddress(): InetAddress? {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }
            .getOrNull() ?: return null
        for (networkInterface in interfaces) {
            if (!networkInterface.isUp || networkInterface.isLoopback) continue
            for (address in networkInterface.inetAddresses) {
                if (address is Inet4Address && address.isSiteLocalAddress) {
                    return address
                }
            }
        }
        return null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: Exception) {
                break
            }
            Thread({ handleClient(client) }, "baize-web-console-client").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            runCatching {
                socket.soTimeout = 10_000
                val reader = BufferedReader(
                    InputStreamReader(socket.getInputStream(), Charsets.UTF_8),
                )
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawPath = parts[1]
                val path = rawPath.substringBefore('?')
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] =
                            line.substring(colon + 1).trim()
                    }
                }
                val contentLength = headers["content-length"]?.toIntOrNull()
                    ?.coerceIn(0, 16_384) ?: 0
                val body = if (contentLength > 0) {
                    val buffer = CharArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val count = reader.read(buffer, read, contentLength - read)
                        if (count < 0) break
                        read += count
                    }
                    String(buffer, 0, read)
                } else {
                    ""
                }
                val response = route(method, path, headers, body)
                socket.getOutputStream().write(response.toByteArray(Charsets.UTF_8))
                socket.getOutputStream().flush()
            }
        }
    }

    private fun route(
        method: String,
        path: String,
        headers: Map<String, String>,
        body: String,
    ): String = when {
        method == "GET" && path == "/pair" -> html(200, pairPage(""))
        method == "POST" && path == "/pair" -> handlePair(body)
        method == "GET" && path == "/login" -> html(200, loginPage(""))
        method == "POST" && path == "/login" -> handleLogin(body)
        method == "POST" && path == "/logout" -> redirect(
            "/login",
            "Set-Cookie: $COOKIE_NAME=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict",
        )
        method == "GET" && (path == "/" || path == "/status") -> {
            val device = authenticate(headers)
            if (device == null) {
                html(401, loginPage("需要已配对设备的令牌。先配对，或输入设备令牌登录。"))
            } else {
                html(200, statusPage(device))
            }
        }
        else -> html(404, simplePage("未找到", "这个地址不存在。"))
    }

    private fun authenticate(headers: Map<String, String>): PairedDevice? {
        val bearer = headers["authorization"]
            ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
            ?.substring(7)?.trim()
        val cookieToken = headers["cookie"]?.split(';')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("$COOKIE_NAME=") }
            ?.substringAfter('=')
        val token = bearer?.takeIf { it.isNotEmpty() } ?: cookieToken ?: return null
        return PairedDeviceManager.authenticateToken(token)
    }

    private fun handlePair(body: String): String {
        val form = parseForm(body)
        val code = form["code"].orEmpty()
        val name = form["name"].orEmpty().ifBlank { "网页设备" }
        return when (val result = PairedDeviceManager.redeemPairingCode(code, name)) {
            is PairedDeviceManager.RedeemResult.Success -> redirect(
                "/",
                "Set-Cookie: $COOKIE_NAME=" + result.token +
                    "; Path=/; Max-Age=2592000; HttpOnly; SameSite=Strict",
            )
            PairedDeviceManager.RedeemResult.InvalidOrExpired ->
                html(401, pairPage("配对码无效、已过期或已用过。请在手机上重新生成。"))
        }
    }

    private fun handleLogin(body: String): String {
        val token = parseForm(body)["token"].orEmpty()
        val device = PairedDeviceManager.authenticateToken(token)
        return if (device == null) {
            html(401, loginPage("令牌无效，或这台设备已被撤销。"))
        } else {
            redirect(
                "/",
                "Set-Cookie: $COOKIE_NAME=" + token.trim() +
                    "; Path=/; Max-Age=2592000; HttpOnly; SameSite=Strict",
            )
        }
    }

    private fun parseForm(body: String): Map<String, String> =
        body.split('&').filter { it.isNotEmpty() }.associate { pair ->
            val key = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            URLDecoder.decode(key, "UTF-8") to URLDecoder.decode(value, "UTF-8")
        }

    private fun statusPage(device: PairedDevice): String {
        val context = appContext
        val hosts = context?.let {
            runCatching { SshHostStore(it).list() }.getOrDefault(emptyList())
        }.orEmpty()
        val states = SshConnectionManager.states.value
        val tasks = HiveManager.tasks.value.asReversed().take(20)
        val devices = PairedDeviceManager.devices.value
        val format = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        fun time(ms: Long): String = if (ms <= 0L) "—" else format.format(Date(ms))

        val hostRows = if (hosts.isEmpty()) {
            "<li>还没有 SSH 主机</li>"
        } else {
            hosts.joinToString("") { host ->
                val status = states[host.id]?.status?.name ?: "DISCONNECTED"
                "<li><b>" + escape(host.name) + "</b> · " + escape(host.target) +
                    " · " + escape(status) +
                    (if (host.credentialPending) " · 待补凭据" else "") + "</li>"
            }
        }
        val taskRows = if (tasks.isEmpty()) {
            "<li>还没有蜂巢任务</li>"
        } else {
            tasks.joinToString("") { task ->
                "<li><b>" + escape(task.title) + "</b> · " + task.status.name +
                    " · 进度 " + task.finishedCount + "/" + task.subtasks.size +
                    " · 完成 " + task.doneCount + " · 失败 " + task.failedCount +
                    " · " + time(task.createdAt) + "</li>"
            }
        }
        val deviceRows = devices.joinToString("") { item ->
            "<li><b>" + escape(item.name) + "</b> · " +
                (if (item.revoked) "已撤销" else "已登录") +
                " · 最近活跃 " + time(item.lastSeenAt) + "</li>"
        }.ifEmpty { "<li>还没有已配对设备</li>" }

        return page(
            "白泽远程控制台",
            """
            <p>当前设备：<b>${escape(device.name)}</b>（只读状态页）</p>
            <h2>SSH 主机</h2><ul>$hostRows</ul>
            <h2>蜂巢任务</h2><ul>$taskRows</ul>
            <h2>已登录设备</h2><ul>$deviceRows</ul>
            <form method="post" action="/logout"><button type="submit">退出登录</button></form>
            """.trimIndent(),
        )
    }

    private fun pairPage(message: String): String = page(
        "配对设备",
        """
        ${if (message.isEmpty()) "" else "<p class=\"err\">" + escape(message) + "</p>"}
        <p>在手机「已登录设备」页生成一次性配对码（10 分钟有效），填到这里完成配对。</p>
        <form method="post" action="/pair">
          <label>设备名<input name="name" maxlength="40" placeholder="例如：我的电脑"></label>
          <label>配对码<input name="code" autocomplete="one-time-code" placeholder="BZ-XXXX-XXXX-XXXX"></label>
          <button type="submit">配对并登录</button>
        </form>
        <p><a href="/login">已有设备令牌？去登录</a></p>
        """.trimIndent(),
    )

    private fun loginPage(message: String): String = page(
        "登录控制台",
        """
        ${if (message.isEmpty()) "" else "<p class=\"err\">" + escape(message) + "</p>"}
        <form method="post" action="/login">
          <label>设备令牌<input name="token" type="password" autocomplete="off"></label>
          <button type="submit">登录</button>
        </form>
        <p><a href="/pair">没有令牌？用配对码配对</a></p>
        """.trimIndent(),
    )

    private fun simplePage(title: String, text: String): String =
        page(title, "<p>" + escape(text) + "</p>")

    private fun page(title: String, bodyHtml: String): String =
        "<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>" + escape(title) + "</title><style>" +
            "body{font-family:sans-serif;margin:24px;line-height:1.6;color:#222}" +
            "h1{font-size:22px}h2{font-size:17px;margin-top:28px}" +
            "label{display:block;margin:12px 0}input{display:block;width:100%;max-width:420px;" +
            "padding:10px;margin-top:4px;font-size:16px;box-sizing:border-box}" +
            "button{padding:10px 22px;font-size:16px;margin-top:8px}" +
            ".err{color:#b3261e}li{margin:6px 0;word-break:break-all}" +
            "</style></head><body><h1>" + escape(title) + "</h1>" + bodyHtml +
            "</body></html>"

    private fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun html(status: Int, bodyHtml: String): String {
        val bytes = bodyHtml.toByteArray(Charsets.UTF_8)
        return "HTTP/1.1 $status " + reason(status) + "\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: " + bytes.size + "\r\n" +
            "Cache-Control: no-store\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "Connection: close\r\n\r\n" + bodyHtml
    }

    private fun redirect(location: String, extraHeader: String): String =
        "HTTP/1.1 303 See Other\r\n" +
            "Location: $location\r\n" +
            extraHeader + "\r\n" +
            "Cache-Control: no-store\r\n" +
            "Content-Length: 0\r\n" +
            "Connection: close\r\n\r\n"

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        401 -> "Unauthorized"
        404 -> "Not Found"
        else -> "OK"
    }
}
