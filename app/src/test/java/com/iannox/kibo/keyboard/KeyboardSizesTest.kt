package com.iannox.kibo.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSizesTest {

    private val phone = KeyboardSizes(widthDp = 360f, heightDp = 780f, splitAllowed = true)
    private val sideways = KeyboardSizes(widthDp = 780f, heightDp = 360f, splitAllowed = true)

    private fun rows(count: Int, scale: Float = 1f) = FloatArray(count) { scale }

    @Test
    fun onlyAWideWindowOnItsSideIsSplit() {
        assertTrue(sideways.isSplit)
        assertFalse(phone.isSplit)
        assertFalse(KeyboardSizes(780f, 360f, splitAllowed = false).isSplit)
        assertTrue(KeyboardSizes(560f, 320f, splitAllowed = true).isSplit)
        assertFalse(KeyboardSizes(559f, 320f, splitAllowed = true).isSplit)
        assertFalse(KeyboardSizes(800f, 1280f, splitAllowed = true).isSplit)
    }

    @Test
    fun theGapGrowsWithTheWindowWithinLimits() {
        assertEquals(0f, phone.splitGap, 0f)
        assertEquals(1.3f, KeyboardSizes(560f, 320f, splitAllowed = true).splitGap, 0f)
        assertEquals(300f / 140f, sideways.splitGap, 0.001f)
        assertEquals(3.2f, KeyboardSizes(1280f, 800f, splitAllowed = true).splitGap, 0f)
    }

    @Test
    fun toolsTakeAsManyRowsAsTheyNeed() {
        assertEquals(1, phone.toolbarRows(0))
        assertEquals(1, phone.toolbarRows(8))
        assertEquals(2, phone.toolbarRows(9))
        assertEquals("beside one hand", 2, phone.toolbarRows(8, acrossDp = 288f))
        assertEquals(1, KeyboardSizes(359f, 780f, splitAllowed = true).toolbarRows(8))
        assertEquals(2, KeyboardSizes(120f, 200f, splitAllowed = true).toolbarRows(8))
    }

    @Test
    fun keysAreAsHighAsAskedWhereTheyFit() {
        assertEquals(50, phone.keyHeightDp(50, rows(5), toolbarRows = 1))
        assertEquals(74, phone.keyHeightDp(100, rows(5), toolbarRows = 1, wordsDp = 40))
    }

    @Test
    fun keysShrinkRatherThanTakeMostOfTheWindow() {
        // 780 * 0.52 = 405.6 dp for all of it.
        assertEquals(81, phone.keyHeightDp(100, rows(5), toolbarRows = 0))
        assertEquals(74, phone.keyHeightDp(100, rows(5), toolbarRows = 1))
        assertEquals(67, phone.keyHeightDp(100, rows(5, scale = 1.2f), toolbarRows = 0))
    }

    @Test
    fun keysAreLowerOnTheirSideButNeverTooLowToHit() {
        assertEquals(42, sideways.keyHeightDp(50, rows(4), toolbarRows = 1))
        assertEquals(34, sideways.keyHeightDp(36, rows(4), toolbarRows = 1))
        assertEquals(34, sideways.keyHeightDp(50, rows(4), toolbarRows = 1, wordsDp = 40))
        assertEquals(31, KeyboardSizes(640f, 200f, splitAllowed = true).keyHeightDp(50, rows(5), toolbarRows = 2))
    }
}
