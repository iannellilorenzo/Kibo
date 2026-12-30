package com.iannox.kibo.settings

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconCropTest {
    private val wide = IconCrop(400, 200)

    /** Twice as wide as the icon, it can go half a side either way, and not at all up or down. */
    @Test
    fun theIconStaysFull() {
        val moved = wide.changed(3f, 3f)
        assertEquals(0.5f, moved.x, 0.001f)
        assertEquals(0f, moved.y, 0.001f)
        assertEquals(-0.5f, moved.changed(-9f, 0f).x, 0.001f)
    }

    @Test
    fun aSmallPictureStaysInside() {
        val moved = wide.whole().changed(9f, 9f)
        assertEquals(0.125f, moved.x, 0.001f)
        assertEquals(0.3125f, moved.y, 0.001f)
    }

    /** What is under the fingers stays there as the picture grows. */
    @Test
    fun itGrowsAroundTheFingers() {
        val grown = IconCrop(200, 200).changed(0f, 0f, factor = 2f, focusX = 0.25f, focusY = -0.25f)
        assertEquals(2f, grown.zoom, 0.001f)
        assertEquals(-0.25f, grown.x, 0.001f)
        assertEquals(0.25f, grown.y, 0.001f)
    }

    /** Kept as the user left it, whatever the size of the picture. */
    @Test
    fun itIsReadAsItWasWritten() {
        val crop = wide.changed(0.3f, 0f, factor = 2f)
        assertEquals(crop, IconCrop.read(crop.write(), 400, 200))
        assertEquals(crop.copy(width = 800, height = 400), IconCrop.read(crop.write(), 800, 400))
        assertNull(IconCrop.read(JSONObject("{}"), 400, 200))
        assertNull(IconCrop.read(crop.write().put("zoom", 0), 400, 200))
        assertEquals("edited by hand", 8f, IconCrop.read(crop.write().put("zoom", 1e9), 400, 200)!!.zoom, 0.001f)
    }

    @Test
    fun theZoomHasLimitsThatLeaveRoomForTheWholePicture() {
        val strip = IconCrop(100, 2000)
        assertTrue(strip.changed(0f, 0f, factor = 0.0001f).zoom <= strip.whole().zoom)
        assertEquals(8f, strip.changed(0f, 0f, factor = 1000f).zoom, 0.001f)
    }
}
