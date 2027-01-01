package io.github.mangi.eta.agent.ssh

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.Security
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals(SshConnectError.GENERIC, classifySshConnectError(null as String?, null))
        // 协商失败文案含 host key 字样也不能误报成指纹问题。
        assertEquals(
            SshConnectError.ALGORITHM_NEGOTIATION,
            classifySshConnectError("Algorithm negotiation fail: no matching host key type found", null),
        )
        assertEquals(
            SshConnectError.DNS_FAILED,
            classifySshConnectError("session.connect: java.net.UnknownHostException: x", null),
        )
        assertEquals(
            SshConnectError.CONNECTION_REFUSED,
            classifySshConnectError("session.connect: java.net.ConnectException: Connection refused", null),
        )
        assertEquals(
            SshConnectError.TIMEOUT,
            classifySshConnectError("session.connect: java.net.SocketTimeoutException: connect timed out", null),
        )
        assertEquals(
            SshConnectError.NETWORK_UNREACHABLE,
            classifySshConnectError("No route to host", null),
        )
        assertEquals(
            SshConnectError.CONNECTION_CLOSED,
            classifySshConnectError("connection is closed by foreign host", null),
        )
        // cause 链类型优先于外层文案。
        assertEquals(
            SshConnectError.DNS_FAILED,
            classifySshConnectThrowable(RuntimeException("wrap", UnknownHostException("x")), null),
        )
        assertEquals(
            SshConnectError.CONNECTION_REFUSED,
            classifySshConnectThrowable(RuntimeException("wrap", ConnectException("refused")), null),
        )
        assertEquals(
            SshConnectError.TIMEOUT,
            classifySshConnectThrowable(RuntimeException("wrap", SocketTimeoutException("t")), null),
        )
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
        // 托管实例：启动命令经 exec 确保运行，shell 只 cd，不再塞命令。
        assertEquals(
            "cd -- '/srv'\n",
            sshStartupInput(
                host(SshConnectionMode.STARTUP_COMMAND, command = "./run.sh --flag", workDir = "/srv"),
            ),
        )
        assertNull(
            sshStartupInput(host(SshConnectionMode.STARTUP_COMMAND, command = "./run.sh")),
        )
        // 已有实例：只建隧道，shell 只 cd。
        assertNull(
            sshStartupInput(host(SshConnectionMode.EXISTING_SESSION, command = "my session!")),
        )
        assertEquals("baize", sshTmuxSessionName("  !!!  "))
    }

    @Test
    fun pasteParsingSplitsCommonForms() {
        parseSshTargetInput("ssh://root@example.com:25966").let { parsed ->
            assertEquals("example.com", parsed?.host)
            assertEquals("root", parsed?.username)
            assertEquals(25966, parsed?.port)
            assertEquals("example.com", parsed?.suggestedName)
        }
        parseSshTargetInput("ssh://example.com/").let { parsed ->
            assertEquals("example.com", parsed?.host)
            assertNull(parsed?.username)
            assertNull(parsed?.port)
        }
        parseSshTargetInput("root@example.com").let { parsed ->
            assertEquals("example.com", parsed?.host)
            assertEquals("root", parsed?.username)
            assertNull(parsed?.port)
        }
        parseSshTargetInput("root@example.com:2222").let { parsed ->
            assertEquals(2222, parsed?.port)
        }
        parseSshTargetInput("example.com:2222").let { parsed ->
            assertEquals("example.com", parsed?.host)
            assertNull(parsed?.username)
            assertEquals(2222, parsed?.port)
        }
        parseSshTargetInput("ssh -p 25966 root@example.com").let { parsed ->
            assertEquals("example.com", parsed?.host)
            assertEquals("root", parsed?.username)
            assertEquals(25966, parsed?.port)
        }
        parseSshTargetInput("ssh -l admin -p25966 example.com").let { parsed ->
            assertEquals("admin", parsed?.username)
            assertEquals(25966, parsed?.port)
        }
        parseSshTargetInput("ssh -i ~/.ssh/id_ed25519 -o StrictHostKeyChecking=ask root@10.0.0.1").let { parsed ->
            assertEquals("10.0.0.1", parsed?.host)
            assertEquals("root", parsed?.username)
        }
        parseSshTargetInput("root@[2001:db8::1]:2222").let { parsed ->
            assertEquals("2001:db8::1", parsed?.host)
            assertEquals(2222, parsed?.port)
        }
        parseSshTargetInput("2001:db8::1").let { parsed ->
            assertEquals("2001:db8::1", parsed?.host)
            assertNull(parsed?.port)
        }
        // 纯主机名只回 host，不覆盖已填用户名/端口。
        parseSshTargetInput("example.com").let { parsed ->
            assertEquals("example.com", parsed?.host)
            assertNull(parsed?.username)
            assertNull(parsed?.port)
        }
    }

    @Test
    fun pasteParsingRejectsWholeStringMisFills() {
        // 带密码的 URI、带路径、远程命令、未知选项、坏端口都拒绝，绝不整串当主机名。
        assertNull(parseSshTargetInput("ssh://root:secret@example.com:22"))
        assertNull(parseSshTargetInput("ssh://root@example.com/some/path"))
        assertNull(parseSshTargetInput("https://example.com"))
        assertNull(parseSshTargetInput("ssh root@example.com ls -la"))
        assertNull(parseSshTargetInput("ssh --unknown-option root@example.com"))
        assertNull(parseSshTargetInput("root@example.com:99999"))
        assertNull(parseSshTargetInput("root@example.com:abc"))
        assertNull(parseSshTargetInput("root@@example.com"))
        assertNull(parseSshTargetInput("not a host"))
        assertNull(parseSshTargetInput(""))
        // 校验层同样拒绝未拆分的整串与单冒号 host:port。
        assertFalse(isValidSshHostName("root@example.com"))
        assertFalse(isValidSshHostName("example.com:22"))
        assertFalse(isValidSshHostName("ssh://example.com"))
        assertTrue(isValidSshHostName("example.com"))
        assertTrue(isValidSshHostName("2001:db8::1"))
        assertFalse(isValidSshHostName("999.1.1.1"))
    }

    @Test
    fun fingerprintBindingInvalidatesOnTargetChange() {
        val tested = SshTestedFingerprint("Example.COM.", 2222, "ssh-ed25519", "SHA256:x")
        assertTrue(tested.matches("example.com", 2222))
        assertFalse(tested.matches("example.com", 22))
        assertFalse(tested.matches("other.example.com", 2222))

        fun hostWithBound(boundHost: String?, boundPort: Int?) = SshHost(
            id = "1",
            name = "server",
            host = "example.com",
            port = 2222,
            username = "root",
            authType = SshAuthType.PASSWORD,
            knownHostKeyType = "ssh-ed25519",
            knownHostFingerprint = "SHA256:x",
            knownHostBoundHost = boundHost,
            knownHostBoundPort = boundPort,
        )
        assertEquals("SHA256:x", hostWithBound("example.com", 2222).effectiveKnownFingerprint)
        // 改端口/地址后旧指纹与旧类型都作废，必须重新确认、重新协商类型。
        assertNull(hostWithBound("example.com", 22).effectiveKnownFingerprint)
        assertNull(hostWithBound("other.example.com", 2222).effectiveKnownHostKeyType)
    }

    @Test
    fun autoReconnectPolicyCapsImmediateExitLoop() {
        val policy = SshAutoReconnectPolicy()
        var now = 0L
        // 连上立刻退出循环：成功不清零，最多自动重连 3 次后停下。
        repeat(3) {
            policy.onConnected(now)
            now += 1_000L
            assertTrue(policy.onSessionClosed(now))
            now += 3_000L
        }
        policy.onConnected(now)
        now += 1_000L
        assertFalse(policy.onSessionClosed(now))
        assertEquals(3, policy.attempts)
        // 手动重连清零后可再自动重连。
        policy.reset()
        policy.onConnected(now)
        assertTrue(policy.onSessionClosed(now + 1_000L))
    }

    @Test
    fun autoReconnectPolicyStableConnectionAndFailures() {
        val policy = SshAutoReconnectPolicy()
        // 稳定满 60 秒后断线：新窗口，计数从头。
        policy.onConnected(0L)
        assertTrue(policy.onSessionClosed(1_000L))
        policy.onConnected(4_000L)
        assertTrue(policy.onSessionClosed(4_000L + 61_000L))
        assertEquals(1, policy.attempts)
        // 自动重连尝试连续连接失败同样受总上限。
        assertTrue(policy.onAutoConnectFailure(70_000L))
        assertFalse(policy.onAutoConnectFailure(73_000L))
    }

    @Test
    fun startupCommandNotRepeatedOnAutoReconnect() {
        val host = SshHost(
            id = "1",
            name = "server",
            host = "example.com",
            port = 22,
            username = "root",
            authType = SshAuthType.PASSWORD,
            connectionMode = SshConnectionMode.STARTUP_COMMAND,
            startupCommand = "./run.sh",
            workingDirectory = "/srv",
        )
        // 托管启动经 exec 幂等确保，shell 输入两种情况都只有 cd。
        assertEquals("cd -- '/srv'\n", sshStartupInput(host))
        assertEquals(
            "cd -- '/srv'\n",
            sshStartupInput(host, includeStartupCommand = false),
        )
    }

    @Test
    fun bouncyCastleProviderRegistersBundledImplementation() {
        registerSshBouncyCastleProvider()
        // 幂等：重复注册不抛错、不重复添加。
        registerSshBouncyCastleProvider()
        val provider = Security.getProvider("BC")
        assertEquals(
            "org.bouncycastle.jce.provider.BouncyCastleProvider",
            provider?.javaClass?.name,
        )
        // ed25519 与 chacha20-poly1305 所需的 JCA 算法应可从随包 BC 取得。
        assertTrue(
            java.security.KeyPairGenerator.getInstance("Ed25519", "BC") != null,
        )
        assertTrue(
            javax.crypto.Cipher.getInstance("ChaCha20-Poly1305", "BC") != null,
        )
    }

    @Test
    fun mergeSshHostRecordsInsertsPendingAndPreservesLocalSecrets() {
        val existing = listOf(
            SshHostRecord(
                id = "host-same",
                name = "旧名",
                host = "example.com",
                port = 22,
                username = "root",
                authType = SshAuthType.PASSWORD.name,
                password = "fixture-local-secret",
                knownHostKeyType = "ssh-ed25519",
                knownHostFingerprint = "SHA256:fixture",
                knownHostBoundHost = "example.com",
                knownHostBoundPort = 22,
                updatedAt = 1L,
            ),
            SshHostRecord(
                id = "host-moved",
                name = "本机主机",
                host = "local.example.com",
                port = 22,
                username = "root",
                authType = SshAuthType.PASSWORD.name,
                password = "fixture-local-secret-2",
                updatedAt = 1L,
            ),
        )
        val imported = listOf(
            // id 不存在：空凭据、无指纹落入，待补。
            SshHost(
                id = "host-new", name = "新机", host = "new.example.com", port = 2222,
                username = "ops", authType = SshAuthType.PRIVATE_KEY, updatedAt = 5L,
            ),
            // id 存在且目标相同：更新元数据，保留本机凭据与指纹。
            SshHost(
                id = "host-same", name = "新名", host = "EXAMPLE.com.", port = 22,
                username = "root", authType = SshAuthType.PASSWORD,
                workingDirectory = "/srv",
            ),
            // id 存在但目标不同：跳过，本机记录原样不动。
            SshHost(
                id = "host-moved", name = "别处主机", host = "other.example.com", port = 22,
                username = "root", authType = SshAuthType.PASSWORD,
            ),
        )
        val (records, result) = mergeSshHostRecords(existing, imported, now = 99L)
        assertEquals(1, result.insertedCount)
        assertEquals(1, result.updatedCount)
        assertEquals(1, result.skippedCount)
        assertEquals(setOf("host-same", "host-moved", "host-new"), result.hostIds)

        val inserted = records.single { it.id == "host-new" }
        assertNull(inserted.password)
        assertNull(inserted.privateKey)
        assertNull(inserted.knownHostFingerprint)
        assertTrue(inserted.toHost().credentialPending)

        val updated = records.single { it.id == "host-same" }
        assertEquals("新名", updated.name)
        assertEquals("/srv", updated.workingDirectory)
        assertEquals("fixture-local-secret", updated.password)
        assertEquals("SHA256:fixture", updated.knownHostFingerprint)
        assertFalse(updated.toHost().credentialPending)
        assertEquals(99L, updated.updatedAt)

        val skipped = records.single { it.id == "host-moved" }
        assertEquals("本机主机", skipped.name)
        assertEquals("local.example.com", skipped.host)
        assertEquals("fixture-local-secret-2", skipped.password)
    }

    @Test
    fun credentialCompletenessMatchesAuthType() {
        assertTrue(SshCredential(password = "x").isCompleteFor(SshAuthType.PASSWORD))
        assertFalse(SshCredential().isCompleteFor(SshAuthType.PASSWORD))
        assertTrue(SshCredential(privateKey = "key").isCompleteFor(SshAuthType.PRIVATE_KEY))
        assertFalse(SshCredential(password = "x").isCompleteFor(SshAuthType.PRIVATE_KEY))
        assertFalse(SshCredential(privateKey = "key").isCompleteFor(SshAuthType.CERTIFICATE))
        assertTrue(
            SshCredential(privateKey = "key", certificate = "cert")
                .isCompleteFor(SshAuthType.CERTIFICATE),
        )
        assertTrue(SshCredential().isCompleteFor(SshAuthType.NONE))
    }

    @Test
    fun codexProbeAndExecCommandsAreHonestAndQuoted() {
        val host = SshHost(
            id = "h1",
            name = "server",
            host = "example.com",
            port = 22,
            username = "root",
            authType = SshAuthType.PASSWORD,
            connectionMode = SshConnectionMode.CODEX_AGENT,
            workingDirectory = "/srv/my app",
        )
        val probe = sshCodexProbeCommand(host)
        assertTrue(probe.contains("command -v codex"))
        assertTrue(probe.contains("codex:not-installed"))
        assertTrue(probe.contains("codex:workdir-missing"))
        assertTrue(probe.contains("'/srv/my app'"))

        val fresh = buildSshCodexCommand("修一下 '登录' 问题", resumeSessionId = null)
        assertTrue(fresh.contains("codex exec --json"))
        assertTrue(fresh.contains("--sandbox workspace-write"))
        assertTrue(fresh.contains("'修一下 '\\''登录'\\'' 问题'"))

        val resumed = buildSshCodexCommand("继续", resumeSessionId = "thread-123")
        assertTrue(resumed.contains("codex exec resume --json 'thread-123' -"))

        assertEquals("Codex Agent 已就绪（codex-cli 1.0）", sshCodexStatusLabel("codex:ready:codex-cli 1.0"))
        assertTrue(sshCodexStatusLabel("codex:not-installed").contains("未安装"))
        assertEquals(600, clampSshCodexTimeoutSeconds(null))
        assertEquals(1_800, clampSshCodexTimeoutSeconds(99_999))
    }
}
