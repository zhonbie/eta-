package io.github.mangi.eta.agent.ssh

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshRemoteLogicTest {
    private fun host(
        mode: SshConnectionMode = SshConnectionMode.STARTUP_COMMAND,
        command: String = "./run.sh --port 8080",
        workDir: String = "/srv/app",
    ) = SshHost(
        id = "abc12345-6789",
        name = "server",
        host = "example.com",
        port = 22,
        username = "root",
        authType = SshAuthType.PASSWORD,
        connectionMode = mode,
        startupCommand = command,
        workingDirectory = workDir,
    )

    @Test
    fun execOutputTruncationAndTimeoutClamp() {
        val (short, shortTruncated) = truncateSshOutput("hello")
        assertEquals("hello", short)
        assertFalse(shortTruncated)
        val (long, longTruncated) = truncateSshOutput("x".repeat(20_000))
        assertEquals(SSH_EXEC_OUTPUT_LIMIT, long.length)
        assertTrue(longTruncated)
        assertEquals(60, clampSshExecTimeoutSeconds(null))
        assertEquals(1, clampSshExecTimeoutSeconds(0))
        assertEquals(180, clampSshExecTimeoutSeconds(9999))
        assertEquals(30, clampSshExecTimeoutSeconds(30))
    }

    @Test
    fun execCommandQuotesCwd() {
        assertEquals("ls -la", buildSshExecCommand("ls -la", null))
        assertEquals("ls -la", buildSshExecCommand("ls -la", "  "))
        assertEquals(
            "cd -- '/srv/my app' && exec sh -c 'ls'",
            buildSshExecCommand("ls", "/srv/my app"),
        )
    }

    @Test
    fun forwardValidation() {
        assertNull(validateSshForward(18080, "127.0.0.1", 8080))
        assertEquals(
            SshHostInputError.FORWARD_PORT_INVALID,
            validateSshForward(80, "127.0.0.1", 8080),
        )
        assertEquals(
            SshHostInputError.FORWARD_PORT_INVALID,
            validateSshForward(18080, "127.0.0.1", 0),
        )
        assertEquals(
            SshHostInputError.FORWARD_HOST_INVALID,
            validateSshForward(18080, "bad host!", 8080),
        )
    }

    @Test
    fun certificateShapeAndBlob() {
        val blob = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4))
        val cert = "ssh-ed25519-cert-v01@openssh.com $blob user@host"
        assertTrue(looksLikeCertificate(cert))
        assertEquals(4, decodeCertificateBlob(cert)?.size)
        assertFalse(looksLikeCertificate("ssh-ed25519 $blob"))
        assertFalse(looksLikeCertificate("ssh-ed25519-cert-v01@openssh.com !!!not-base64!!!"))
        assertFalse(looksLikeCertificate(""))
    }

    @Test
    fun validationCoversNoneCertificateAndExistingForward() {
        fun validate(
            auth: SshAuthType,
            certificate: String = "",
            mode: SshConnectionMode = SshConnectionMode.TERMINAL_ONLY,
            localPort: Int = 0,
            remotePort: Int = 0,
        ) = validateSshHostInput(
            name = "server",
            host = "example.com",
            portText = "22",
            username = "root",
            authType = auth,
            password = "",
            privateKey = if (auth == SshAuthType.CERTIFICATE) {
                "-----BEGIN OPENSSH PRIVATE KEY-----\nabc\n-----END OPENSSH PRIVATE KEY-----"
            } else {
                ""
            },
            hasStoredCredential = false,
            certificate = certificate,
            connectionMode = mode,
            localForwardPort = localPort,
            remoteForwardPort = remotePort,
        )
        // 免凭据不需要任何秘密。
        assertNull(validate(SshAuthType.NONE))
        // 证书缺失/格式错分别报错。
        assertEquals(
            SshHostInputError.CERTIFICATE_BLANK,
            validate(SshAuthType.CERTIFICATE),
        )
        assertEquals(
            SshHostInputError.CERTIFICATE_INVALID,
            validate(SshAuthType.CERTIFICATE, certificate = "not-a-cert"),
        )
        val blob = Base64.getEncoder().encodeToString(byteArrayOf(9, 9, 9))
        assertNull(
            validate(
                SshAuthType.CERTIFICATE,
                certificate = "ssh-rsa-cert-v01@openssh.com $blob",
            ),
        )
        // 已有实例必须配置转发端口。
        assertEquals(
            SshHostInputError.FORWARD_PORT_INVALID,
            validate(SshAuthType.NONE, mode = SshConnectionMode.EXISTING_SESSION),
        )
        assertNull(
            validate(
                SshAuthType.NONE,
                mode = SshConnectionMode.EXISTING_SESSION,
                localPort = 18080,
                remotePort = 8080,
            ),
        )
    }

    @Test
    fun managedEnsureCommandIsIdempotentShape() {
        val ensure = sshManagedEnsureCommand(host())!!
        // tmux 复用优先、pid+nohup 兜底，状态行可解析。
        assertTrue(ensure.contains("tmux has-session"))
        assertTrue(ensure.contains("running:tmux:"))
        assertTrue(ensure.contains("nohup sh -c"))
        assertTrue(ensure.contains(".baize-ssh"))
        assertTrue(ensure.contains("cd -- '/srv/app'"))
        // 没填启动命令时不假装启动。
        assertNull(sshManagedEnsureCommand(host(command = "  ")))
        val stop = sshManagedStopCommand(host())
        assertTrue(stop.contains("tmux kill-session"))
        assertEquals("baize-abc123456789", sshManagedSessionName("abc12345-6789"))
    }

    @Test
    fun sftpPathsAndLatencyFormat() {
        assertEquals("/srv/app.log", sftpJoinPath("/srv", "app.log"))
        assertEquals("/app.log", sftpJoinPath("/", "app.log"))
        assertEquals("/srv", sftpParentPath("/srv/app.log"))
        assertEquals("/", sftpParentPath("/srv"))
        assertEquals("/", sftpParentPath("/"))
        assertEquals("TCP 12ms · SSH 340ms · 合计 352ms", formatSshLatency(12, 340))
    }
}
