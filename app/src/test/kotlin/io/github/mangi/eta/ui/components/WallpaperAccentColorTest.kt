package io.github.mangi.eta.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperAccentColorTest {
    private fun argb(red: Int, green: Int, blue: Int): Int =
        (0xFF shl 24) or (red shl 16) or (green shl 8) or blue

    @Test
    fun saturatedDominantColorWinsOverGrayBackground() {
        val pixels = IntArray(100) { index ->
            if (index < 60) argb(200, 40, 40) else argb(128, 128, 128)
        }

        val seed = dominantAccentArgb(pixels)

        assertEquals(argb(200, 40, 40), seed)
    }

    @Test
    fun grayscaleImageFallsBackToAverageColor() {
        val pixels = IntArray(10) { argb(100, 100, 100) }

        assertEquals(argb(100, 100, 100), dominantAccentArgb(pixels))
    }

    @Test
    fun veryDarkSeedIsBrightened() {
        val pixels = IntArray(10) { argb(30, 10, 10) }

        val seed = dominantAccentArgb(pixels)!!

        assertTrue(((seed ushr 16) and 0xFF) >= 100)
    }

    @Test
    fun emptyOrTransparentPixelsReturnNull() {
        assertNull(dominantAccentArgb(IntArray(0)))
        assertNull(dominantAccentArgb(IntArray(4) { 0 }))
    }
}
