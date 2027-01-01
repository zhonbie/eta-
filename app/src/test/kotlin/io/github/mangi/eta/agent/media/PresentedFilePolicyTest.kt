package io.github.mangi.eta.agent.media

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PresentedFilePolicyTest {
    @Test
    fun sensitivePathsAreDenied() {
        val pkg = "com.nanan.eta"
        assertNotNull(PresentedFilePolicy.denialCode("/data/data/com.other.app/files/a.txt", pkg))
        assertNotNull(PresentedFilePolicy.denialCode("/storage/emulated/0/Download/.env", pkg))
        assertNotNull(PresentedFilePolicy.denialCode("/storage/emulated/0/.ssh/id_rsa", pkg))
        assertNotNull(PresentedFilePolicy.denialCode("/proc/self/environ", pkg))
        assertNotNull(PresentedFilePolicy.denialCode("/storage/emulated/0/Download/signing.jks", pkg))
        assertNull(PresentedFilePolicy.denialCode("/storage/emulated/0/Download/report.html", pkg))
        assertNull(PresentedFilePolicy.denialCode("/data/data/$pkg/files/workspace/a.html", pkg))
    }

    @Test
    fun relativePathCannotEscapeWorkspace() {
        val workspace = File("/tmp/baize-workspace")
        assertNotNull(PresentedFilePolicy.resolveInWorkspace(workspace, "out/report.html"))
        assertNull(PresentedFilePolicy.resolveInWorkspace(workspace, "../secret.txt"))
        assertNull(PresentedFilePolicy.resolveInWorkspace(workspace, "a/../../secret.txt"))
    }

    @Test
    fun kindAndMimeFollowExtension() {
        assertEquals(PresentedFilePayload.KIND_HTML, PresentedFilePolicy.kindFor("a.html", "text/html"))
        assertEquals("text/html", PresentedFilePolicy.mimeFor("a.html"))
        assertEquals(PresentedFilePayload.KIND_PDF, PresentedFilePolicy.kindFor("a.pdf", "application/pdf"))
        assertEquals("报告.html", PresentedFilePolicy.sanitizeDisplayName("/x/y/报告.html", "file"))
    }

    @Test
    fun payloadRoundTripsThroughCommandChannel() {
        val payload = PresentedFilePayload(
            filePath = "/data/data/com.nanan.eta/files/presented_files/x/报告.html",
            displayName = "报告.html",
            mimeType = "text/html",
            kind = PresentedFilePayload.KIND_HTML,
            bytes = 1234,
        )
        assertEquals(payload, PresentedFilePayload.decode(payload.encode()))
        assertNull(PresentedFilePayload.decode("ls -la"))
    }
}
