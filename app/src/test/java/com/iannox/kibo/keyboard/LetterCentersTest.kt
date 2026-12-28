package com.iannox.kibo.keyboard

import com.iannox.kibo.KrustBridge
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LetterCentersTest {

    private val bounds = floatArrayOf(
        0f, 100f, 20f, 140f,
        20f, 100f, 60f, 140f,
        60f, 160f, 80f, 260f
    )

    @Test
    fun lettersAreFoundAmongTheOtherKeys() {
        val letters = LetterCenters.of(intArrayOf('Q'.code, KrustBridge.KEY_SHIFT, 'è'.code), bounds, 100, 200)!!
        assertEquals("qè", letters.chars)
        assertArrayEquals(floatArrayOf(0.1f, 0.7f), letters.xs, 0.0001f)
        // The last key's centre lies below the keyboard.
        assertArrayEquals(floatArrayOf(0.6f, 1f), letters.ys, 0.0001f)
    }

    @Test
    fun thereAreNoneWithoutLettersOrASize() {
        assertNull(LetterCenters.of(intArrayOf('1'.code, ','.code, ' '.code), bounds, 100, 200))
        assertNull(LetterCenters.of(intArrayOf('q'.code), bounds, 0, 200))
        assertNull(LetterCenters.of(intArrayOf('q'.code), bounds, 100, 0))
    }
}
