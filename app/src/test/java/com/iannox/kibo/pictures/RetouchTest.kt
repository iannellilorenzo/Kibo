package com.iannox.kibo.pictures

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RetouchTest {
    private val crop = Retouch.Crop(100f, 200f, 500f, 800f)

    private fun dragged(x: Float, y: Float, dx: Float, dy: Float) = crop.dragged(crop.gripAt(x, y, 20f)!!, dx, dy, 1000, 2000)

    @Test
    fun aFingerDragsWhatItIsOn() {
        assertEquals("a corner", Retouch.Crop(130f, 240f, 500f, 800f), dragged(95f, 210f, 30f, 40f))
        assertEquals("a side", Retouch.Crop(100f, 200f, 470f, 800f), dragged(505f, 400f, -30f, 40f))
        assertEquals("all of it", Retouch.Crop(130f, 240f, 530f, 840f), dragged(300f, 400f, 30f, 40f))
        assertNull(crop.gripAt(50f, 400f, 20f))
    }

    @Test
    fun whatStaysIsInsideThePictureAndCanBeSeen() {
        assertEquals(Retouch.Crop(0f, 0f, 400f, 600f), dragged(300f, 400f, -900f, -900f))
        assertEquals(Retouch.Crop(100f, 200f, 1000f, 2000f), dragged(500f, 800f, 5000f, 5000f))
        assertEquals(Retouch.Crop(460f, 760f, 500f, 800f), dragged(100f, 200f, 5000f, 5000f))
    }

    @Test
    fun aNarrowOneCanStillBeMadeWider() {
        val narrow = Retouch.Crop(100f, 100f, 130f, 900f)
        assertTrue(narrow.gripAt(128f, 500f, 20f)!!.right)
        assertTrue(narrow.gripAt(102f, 500f, 20f)!!.left)
    }
}
