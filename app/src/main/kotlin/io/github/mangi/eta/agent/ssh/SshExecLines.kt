package io.github.mangi.eta.agent.ssh

import java.io.ByteArrayOutputStream

/** 独立于终端输出预览上限解析完整行；过长的单行丢弃后仍继续接收后续结果。 */
internal class SshExecLines(
    private val onLine: (String) -> Unit,
    private val limit: Int = 2 * 1024 * 1024,
) {
    private val pending = ByteArrayOutputStream()
    private var overflow = false

    fun append(bytes: ByteArray, count: Int) {
        for (index in 0 until count) {
            val byte = bytes[index]
            if (byte == '\n'.code.toByte()) {
                finishLine()
            } else if (!overflow) {
                if (pending.size() < limit) pending.write(byte.toInt()) else {
                    overflow = true
                    pending.reset()
                }
            }
        }
    }

    fun finish() {
        if (pending.size() > 0 || overflow) finishLine()
    }

    private fun finishLine() {
        val line = if (overflow) null else pending.toString(Charsets.UTF_8.name()).trimEnd('\r')
        pending.reset()
        overflow = false
        if (line != null) onLine(line)
    }
}
