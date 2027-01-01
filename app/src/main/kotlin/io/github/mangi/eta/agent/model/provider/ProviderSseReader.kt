package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.agent.runtime.AgentRunController
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** 流式空闲上限：90 秒无任何数据（含 keepalive 注释行）判定中转/上游挂起，主动断开。 */
internal const val PROVIDER_SSE_IDLE_TIMEOUT_MS = 90_000L

/**
 * 只处理 SSE 分帧；各协议自行解释事件并在终态返回 false，不等待服务端关闭连接。
 *
 * 空闲看门狗：独立守护线程监视最后一行数据的到达时间，超过 [idleTimeoutMs] 仍无数据时
 * 关闭底层流以打断阻塞的 readLine，并以 [AgentModelFailure.idleTimeout] 抛出（可重试）。
 * 不改大 OkHttp readTimeout：正常长流靠持续数据续命，挂死的流在 90 秒内被切断重试。
 * 用户取消优先于空闲超时。
 */
internal fun readProviderSse(
    stream: InputStream,
    runController: AgentRunController,
    dispatchPartialFrameAtEof: Boolean = true,
    idleTimeoutMs: Long = PROVIDER_SSE_IDLE_TIMEOUT_MS,
    onEvent: (event: String, data: String) -> Boolean,
) {
    var event = ""
    val dataLines = mutableListOf<String>()

    fun dispatch(): Boolean {
        val name = event
        val payload = dataLines.joinToString("\n")
        event = ""
        dataLines.clear()
        if (payload.isBlank()) return true
        runController.throwIfCancelled()
        return onEvent(name, payload)
    }

    val lastActivityNanos = AtomicLong(System.nanoTime())
    val finished = AtomicBoolean(false)
    val idleTimedOut = AtomicBoolean(false)
    val watchdog = if (idleTimeoutMs > 0L) {
        Thread {
            val idleNanos = idleTimeoutMs * 1_000_000L
            val pollMs = (idleTimeoutMs / 4).coerceIn(10L, 1_000L)
            while (!finished.get()) {
                try {
                    Thread.sleep(pollMs)
                } catch (_: InterruptedException) {
                    break
                }
                if (finished.get()) break
                if (System.nanoTime() - lastActivityNanos.get() >= idleNanos) {
                    idleTimedOut.set(true)
                    // 关闭底层流打断阻塞读；OkHttp 响应流 close 会使 readLine 抛 IOException 或返回 EOF。
                    runCatching { stream.close() }
                    break
                }
            }
        }.apply {
            isDaemon = true
            name = "provider-sse-idle-watchdog"
            start()
        }
    } else {
        null
    }

    try {
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            while (true) {
                runController.throwIfCancelled()
                val line = try {
                    reader.readLine()
                } catch (failure: IOException) {
                    runController.throwIfCancelled()
                    if (idleTimedOut.get()) {
                        throw AgentModelFailure.idleTimeout((idleTimeoutMs + 999L) / 1_000L)
                    }
                    throw failure
                }
                if (line == null) {
                    runController.throwIfCancelled()
                    if (idleTimedOut.get()) {
                        throw AgentModelFailure.idleTimeout((idleTimeoutMs + 999L) / 1_000L)
                    }
                    if (dispatchPartialFrameAtEof) dispatch()
                    break
                }
                lastActivityNanos.set(System.nanoTime())
                when {
                    line.isEmpty() -> if (!dispatch()) break
                    line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                    line.startsWith("data:") -> dataLines += line.removePrefix("data:").removePrefix(" ")
                }
            }
        }
    } finally {
        finished.set(true)
        watchdog?.interrupt()
    }
}
