package io.github.mangi.eta.agent.tool.chat

import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.media.PresentedFilePayload
import io.github.mangi.eta.agent.terminal.RootShellTerminalController
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.core.AgentLogger
import java.io.File
import java.io.RandomAccessFile
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AgentPresentFileToolsTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun relativeFileUsesRequestedProjectDirectoryAndKeepsASeparateCopy() = withTools { controller, presenter ->
        val project = files.newFolder("project")
        val html = "<html><svg viewBox='0 0 20 20'></svg></html>"
        val source = File(project, "report.html").apply { writeText(html) }
        val result = controller.presentFile(
            JSONObject().put("cwd", project.path).put("path", "report.html").put("title", "生成的报告"),
            presenter,
        )
        assertTrue(result.content, JSONObject(result.content).getBoolean("ok"))
        val payload = checkNotNull(PresentedFilePayload.decode(result.command))
        assertEquals("生成的报告.html", payload.displayName)
        assertEquals("text/html", payload.mimeType)
        assertTrue(source.delete())
        assertEquals(html, File(payload.filePath).readText())
    }

    @Test
    fun failuresDoNotProduceAFileCard() = withTools { controller, presenter ->
        val project = files.newFolder("project")
        val secret = File(project, ".env").apply { writeText("TOKEN=fixture") }
        val outside = files.newFile("outside.txt")
        val giant = File(project, "giant.html")
        RandomAccessFile(giant, "rw").use { it.setLength(51L * 1024 * 1024) }
        val cases = listOf(
            secret.name to "FILE_SENSITIVE_PATH",
            "../${outside.name}" to "FILE_PATH_DENIED",
            giant.name to "FILE_TOO_LARGE",
            "missing.html" to "FILE_NOT_FOUND",
        )
        for ((path, expected) in cases) {
            val result = controller.presentFile(JSONObject().put("cwd", project.path).put("path", path), presenter)
            assertEquals(expected, JSONObject(result.content).getString("code"))
            assertNull(result.command)
        }
        val unavailableLinux = controller.presentFile(
            JSONObject().put("environment", "linux").put("path", "/workspace/report.html"),
            presenter,
        )
        assertEquals("LINUX_ENVIRONMENT_NOT_READY", JSONObject(unavailableLinux.content).getString("code"))
        assertNull(unavailableLinux.command)
    }

    private fun withTools(block: (RootShellTerminalController, AgentPresentFileTools) -> Unit) {
        val logger = object : AgentLogger {
            override fun debug(message: () -> String) = Unit
            override fun info(message: String) = Unit
            override fun warn(message: String) = Unit
            override fun error(message: String, throwable: Throwable?) = Unit
        }
        BoundedRootCommandExecutor(logger, rootAvailable = { false }).use { root ->
            RootShellTerminalController(
                logger = logger,
                rootAvailable = { false },
                executionContext = TerminalExecutionContext(
                    linuxEnvironment = TerminalEnvironment.ALPINE,
                    linuxRootfsPath = files.newFolder("terminal-user", "proot", "alpine", "rootfs").path,
                    userWorkspacePath = files.root.path,
                ),
            ).use { controller ->
                block(controller, AgentPresentFileTools(RuntimeEnvironment.getApplication(), root))
            }
        }
    }
}
