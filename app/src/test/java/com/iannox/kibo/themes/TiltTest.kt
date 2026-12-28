package com.iannox.kibo.themes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TiltTest {
    private fun Tilt.hold(x: Float, y: Float, readings: Int) = apply { repeat(readings) { feed(x, y) } }

    @Test
    fun howeverItIsHeldIsStraight() {
        val tilt = Tilt().hold(0.1f, 0.7f, 50)
        assertEquals(0f, tilt.x, 0f)
        assertEquals(0f, tilt.y, 0f)
    }

    @Test
    fun itLeansWithThePhoneAndNeverTooFar() {
        val tilt = Tilt().hold(0f, 0.7f, 50).hold(0.2f, 0.7f, 15)
        assertTrue("${tilt.x}", tilt.x > 0.3f)
        assertEquals(0f, tilt.y, 0.001f)
        assertTrue(tilt.hold(-1f, 0.7f, 30).x in -1f..-0.8f)
    }

    @Test
    fun aNewWayToHoldItBecomesStraight() = assertEquals(0f, Tilt().hold(0f, 0.7f, 50).hold(0.3f, 0.2f, 900).x, 0.02f)
}
