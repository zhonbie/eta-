package io.github.mangi.eta.agent.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshHostTest {
    @Test
    fun fingerprintUsesOpenSshSha256Format() {
        // 空 blob 的 SHA-256 是已知值，指纹应与 ssh-keygen 的 SHA256: 格式一致（无填充）。
        assertEquals(
            "SHA256:47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU",
            sshSha256Fingerprint(ByteArray(0)),
        )
    }

    @Test
    fun hostKeyTypeParsesWireFormat() {
        val type = "ssh-ed25519".toByteArray(Charsets.US_ASCII)
        val blob = byteArrayOf(0, 0, 0, type.size.toByte()) + type + ByteArray(32)
        assertEquals("ssh-ed25519", sshHostKeyType(blob))
        assertNull(sshHostKeyType(ByteArray(2)))
        assertNull(sshHostKeyType(byteArrayOf(0, 0, 1, 0)))
    }

    @Test
    fun validationRejectsBadTargetsAndAcceptsGoodOnes() {
        fun validate(
            host: String = "example.com",
            port: String = "22",
            username: String = "root",
            password: String = "secret",
            hasStored: Boolean = false,
        ) = validateSshHostInput(
            name = "server",
            host = host,
            portText = port,
            username = username,
            authType = SshAuthType.PASSWORD,
            password = password,
            privateKey = "",
            hasStoredCredential = hasStored,
        )

        assertNull(validate())
        assertEquals(SshHostInputError.HOST_INVALID, validate(host = "ssh://example.com"))
        assertEquals(SshHostInputError.HOST_INVALID, validate(host = "root@example.com"))
        assertEquals(SshHostInputError.PORT_INVALID, validate(port = "0"))
        assertEquals(SshHostInputError.PORT_INVALID, validate(port = "70000"))
        assertEquals(SshHostInputError.USERNAME_INVALID, validate(username = "ro ot"))
        assertEquals(SshHostInputError.PASSWORD_BLANK, validate(password = ""))
        // 编辑已有主机时密码留空表示保留已存凭据。
        assertNull(validate(password = "", hasStored = true))
    }

    @Test
    fun privateKeyShapeCheck() {
        assertTrue(
            looksLikePrivateKey(
                "-----BEGIN OPENSSH PRIVATE KEY-----\nabc\n-----END OPENSSH PRIVATE KEY-----",
            ),
        )
        assertTrue(!looksLikePrivateKey("not a key"))
    }

    @Test
    fun connectErrorClassificationNeverEchoesMessage() {
        assertEquals(
            SshConnectError.AUTH_FAILED,
            classifySshConnectError("Auth fail for user root", null),
        )
        assertEquals(
            SshConnectError.HOST_KEY_CHANGED_REJECTED,
            classifySshConnectError(
                "whatever",
                SshHostKeyPrompt("ssh-ed25519", "SHA256:new", "SHA256:old"),
            ),
        )
        assertEquals(SshConnectError.GENERIC, classifySshConnectError(null, null))
    }

    @Test
    fun credentialToStringIsRedacted() {
        val credential = SshCredential(password = "hunter2", privateKey = "key-material")
        assertTrue("hunter2" !in credential.toString())
        assertTrue("key-material" !in credential.toString())
    }

    @Test
    fun startupInputCoversModesAndQuoting() {
        fun host(
            mode: SshConnectionMode,
            command: String = "",
            workDir: String = "",
        ) = SshHost(
            id = "1",
            name = "server",
            host = "example.com",
            port = 22,
            username = "root",
            authType = SshAuthType.PASSWORD,
            connectionMode = mode,
            startupCommand = command,
            workingDirectory = workDir,
        )

        // 仅终端且没填工作目录：连接后不发送任何自动输入。
        assertNull(sshStartupInput(host(SshConnectionMode.TERMINAL_ONLY)))
        // 工作目录带空格/单引号时必须整体引用，不能拼出多余命令。
        assertEquals(
            "cd -- '/srv/my app'\n",
            sshStartupInput(host(SshConnectionMode.TERMINAL_ONLY, workDir = "/srv/my app")),
        )
        assertEquals(
            "cd -- '/srv/it'\\''s'\n",
            sshStartupInput(host(SshConnectionMode.TERMINAL_ONLY, workDir = "/srv/it's")),
        )
        // 启动命令模式：先 cd 再原样执行用户命令。
        assertEquals(
            "cd -- '/srv'\n./run.sh --flag\n",
            sshStartupInput(
                host(SshConnectionMode.STARTUP_COMMAND, command = "./run.sh --flag", workDir = "/srv"),
            ),
        )
        // 已有会话：接入 tmux 会话，名字清洗后为空回退默认名。
        val attach = sshStartupInput(host(SshConnectionMode.EXISTING_SESSION, command = "my session!"))
        assertTrue(attach!!.contains("tmux new-session -A -s 'mysession'"))
        assertEquals("baize", sshTmuxSessionName("  !!!  "))
    }
}
