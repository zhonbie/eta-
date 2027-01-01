package io.github.mangi.eta.agent.ssh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SshRemotePromptContextTest {
    private fun host(
        mode: SshConnectionMode = SshConnectionMode.STARTUP_COMMAND,
        workDir: String = "/srv/app",
    ) = SshHost(
        id = "host-123",
        name = "server",
        host = "example.com",
        port = 22,
        username = "root",
        authType = SshAuthType.PASSWORD,
        connectionMode = mode,
        workingDirectory = workDir,
    )

    @Test
    fun fullAccessNamesHostAndPinsHostId() {
        val text = buildSshRemoteSystemContext(host(), fullAccess = true)
        assertTrue(text.contains("server"))
        assertTrue(text.contains("root@example.com:22"))
        assertTrue(text.contains("托管实例"))
        assertTrue(text.contains("/srv/app"))
        assertTrue(text.contains("host_id=\"host-123\""))
        assertTrue(text.contains("180 秒"))
        assertTrue(text.contains("HOST_KEY_UNTRUSTED"))
        assertTrue(text.contains("不要冒充远程"))
    }

    @Test
    fun nonFullAccessAsksToSwitchTier() {
        val text = buildSshRemoteSystemContext(host(), fullAccess = false)
        assertTrue(text.contains("当前权限档位不可用"))
        assertTrue(text.contains("完全访问"))
        // 变体不指导模型调用当前档位下不存在的工具。
        assertFalse(text.contains("显式传 host_id"))
    }

    @Test
    fun blankWorkDirAndModesAreStable() {
        val text = buildSshRemoteSystemContext(
            host(mode = SshConnectionMode.EXISTING_SESSION, workDir = "  "),
            fullAccess = true,
        )
        assertTrue(text.contains("已有实例"))
        assertTrue(text.contains("未设置"))
        // 同一主机两次生成逐字节相同，不含瞬时状态。
        assertTrue(text == buildSshRemoteSystemContext(
            host(mode = SshConnectionMode.EXISTING_SESSION, workDir = "  "),
            fullAccess = true,
        ))
    }

    @Test
    fun codexAgentModeDirectsToSshCodex() {
        val text = buildSshRemoteSystemContext(
            host(mode = SshConnectionMode.CODEX_AGENT),
            fullAccess = true,
        )
        assertTrue(text.contains("Codex Agent"))
        assertTrue(text.contains("ssh_codex"))
        assertTrue(text.contains("CODEX_NOT_INSTALLED"))
        assertTrue(text.contains("host_id=\"host-123\""))
    }
}
