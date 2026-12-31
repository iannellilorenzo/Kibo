package com.iannox.kibo.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlurTest {
    private val wide = 9
    private val black = 0xFF000000.toInt()

    @Test
    fun onePlainColorStaysAsItIs() {
        val plain = IntArray(wide * 5) { 0xFF12C8FF.toInt() }
        assertArrayEquals(plain, plain.copyOf().also { blur(it, wide, reach = 3) })
    }

    @Test
    fun aDotSpreadsTheSameEachWay() {
        val pixels = IntArray(wide * wide) { black }
        pixels[4 * wide + 4] = 0xFFFF0000.toInt()
        blur(pixels, wide, reach = 1)
        fun red(x: Int, y: Int) = pixels[y * wide + x] shr 16 and 0xFF
        for ((x, y) in listOf(3 to 4, 4 to 3, 5 to 4, 4 to 5)) {
            assertEquals(red(3, 4), red(x, y))
            assertTrue(red(x, y) in 1 until red(4, 4))
        }
        assertEquals("nothing but red", black, pixels[4 * wide + 4] and 0xFF00FFFF.toInt())
    }

    @Test
    fun aReachLongerThanThePictureIsFine() {
        val pixels = IntArray(wide * 2) { if (it < wide) black else 0xFFFFFFFF.toInt() }
        blur(pixels, wide, reach = 40)
        assertTrue(pixels.all { it ushr 24 == 0xFF })
    }
}
