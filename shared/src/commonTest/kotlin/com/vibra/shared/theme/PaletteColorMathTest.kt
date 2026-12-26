package com.vibra.shared.theme

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaletteColorMathTest {

    @Test
    fun returnsNullForEmptyPixels() {
        assertNull(PaletteColorMath.computePaletteFromPixels(intArrayOf()))
    }

    @Test
    fun extractsVibrantAccentAndDarkBackground() {
        val pixels = IntArray(100) { i ->
            if (i < 50) 0xFF7C5CFF.toInt() else 0xFF202030.toInt()
        }
        val palette = PaletteColorMath.computePaletteFromPixels(pixels)
        assertNotNull(palette)
        val bgR = ((palette.darkBackgroundArgb ushr 16) and 0xFF).toInt()
        val bgG = ((palette.darkBackgroundArgb ushr 8) and 0xFF).toInt()
        val bgB = (palette.darkBackgroundArgb and 0xFF).toInt()
        assertTrue(bgR <= 40 && bgG <= 40 && bgB <= 45, "Expected dark background, got ($bgR,$bgG,$bgB)")
    }
}
