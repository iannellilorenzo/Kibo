package com.iannox.kibo.themes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoPlaceTest {
    private fun PhotoPlace.dragged(dx: Float, dy: Float, factor: Float = 1f, x: Float = 0f, y: Float = 0f) = moved(1000, 3000, 1000, 600, dx, dy, factor, x, y)

    /** Where a point of the keyboard is in the photo. */
    private fun PhotoPlace.under(x: Float, y: Float) = scale(1000, 3000, 1000, 600).let { scale ->
        (x - (1000 - 1000 * scale) * this.x) / scale to (y - (600 - 3000 * scale) * this.y) / scale
    }

    @Test
    fun aFingerMovesThePhotoAsMuchAsItself() {
        val moved = PhotoPlace().dragged(300f, -240f)
        assertEquals("it has no room to the sides", 0.5f, moved.x, 0f)
        assertEquals(0.6f, moved.y, 0.0001f)
        assertEquals("not past its end", 1f, PhotoPlace().dragged(0f, -5000f).y, 0f)
    }

    @Test
    fun whatIsBetweenTheFingersStaysThere() {
        val before = PhotoPlace(0.5f, 0.4f, 1.5f)
        val after = before.dragged(0f, 0f, 2f, 700f, 150f)
        assertEquals(3f, after.zoom, 0.0001f)
        assertEquals(before.under(700f, 150f).first, after.under(700f, 150f).first, 0.1f)
        assertEquals(before.under(700f, 150f).second, after.under(700f, 150f).second, 0.1f)
    }

    @Test
    fun itAlwaysFillsTheKeyboard() {
        val small = PhotoPlace(1f, 1f, 3f).dragged(0f, 0f, 0.01f, 500f, 300f)
        assertEquals(1f, small.zoom, 0f)
        assertTrue(small.x in 0f..1f && small.y in 0f..1f)
        assertTrue(PhotoPlace().dragged(0f, 0f, 1000f).zoom <= 5f)
    }

    @Test
    fun itIsReadAsItWasWritten() {
        val place = PhotoPlace(1 / 3f, 0.123456f, 2.7f)
        assertEquals(place, PhotoPlace.read(place.write().split(":")))
        assertNull(PhotoPlace.read(listOf("1", "2")))
        assertNull(PhotoPlace.read(listOf("NaN", "0", "1")))
        assertEquals(PhotoPlace(1f, 0f, 5f), PhotoPlace.read(listOf("7", "-3", "80")))
        assertEquals(PhotoPlace.at(37), PhotoPlace.at(PhotoPlace.at(37).percent))
    }
}
