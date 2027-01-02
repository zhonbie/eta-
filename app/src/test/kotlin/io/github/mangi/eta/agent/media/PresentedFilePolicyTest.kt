package io.github.mangi.eta.agent.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun deliveryNamePreservesFormatAndFitsAndroidFileNameLimits() {
        assertEquals("报告.html", PresentedFilePolicy.deliveryName("report.html", "/x/y/报告"))
        assertEquals("报告.html", PresentedFilePolicy.deliveryName("report.html", "报告.HTML"))
        assertEquals("report.html", PresentedFilePolicy.deliveryName("report.html", ".."))
        assertEquals("preview.pdf.html", PresentedFilePolicy.deliveryName("report.html", "preview.pdf"))
        val longName = PresentedFilePolicy.deliveryName("report.html", "白泽🌟".repeat(120))
        assertTrue(longName.toByteArray(Charsets.UTF_8).size <= 200)
        assertTrue(longName.endsWith(".html"))
    }

    @Test
    fun kindAndMimeFollowExtension() {
        assertEquals(PresentedFilePayload.KIND_HTML, PresentedFilePolicy.kindFor("a.html", "text/html"))
        assertEquals("text/html", PresentedFilePolicy.mimeFor("a.html"))
        assertEquals(PresentedFilePayload.KIND_PDF, PresentedFilePolicy.kindFor("a.pdf", "application/pdf"))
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
