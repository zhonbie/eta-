package io.github.mangi.eta.agent.devicepair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PairedDevicesTest {
    @Test
    fun pairingCodeFormatAndNormalization() {
        val code = newPairingCodePlaintext()
        assertTrue(code.startsWith("BZ-"))
        assertEquals(17, code.length)
        assertEquals(
            normalizePairingCode(code),
            normalizePairingCode(code.lowercase().replace("-", " ")),
        )
    }

    @Test
    fun secretHashIsStableAndNotPlaintext() {
        val hash = pairingSecretHash("BZ-ABCD-EFGH-JKMN")
        assertEquals(hash, pairingSecretHash("BZ-ABCD-EFGH-JKMN"))
        assertNotEquals(hash, pairingSecretHash("BZ-ABCD-EFGH-JKMP"))
        assertFalse(hash.contains("ABCD"))
        assertTrue(pairingHashEquals(hash, hash))
        assertFalse(pairingHashEquals(hash, pairingSecretHash("other")))
        assertFalse(pairingHashEquals("", ""))
    }

    @Test
    fun pairingCodeExpiry() {
        assertTrue(pairingCodeExpired(0L, 1_000L))
        assertTrue(pairingCodeExpired(1_000L, 1_000L))
        assertFalse(pairingCodeExpired(2_000L, 1_000L))
    }

    @Test
    fun deviceTokenIsRandomAndLong() {
        val first = newDeviceTokenPlaintext()
        val second = newDeviceTokenPlaintext()
        assertNotEquals(first, second)
        assertTrue(first.length >= 40)
    }
}
