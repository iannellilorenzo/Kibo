package com.iannox.kibo.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DragReorderTest {
    private fun speed(y: Float) = DragReorder.edgeSpeed(y, height = 1000f, edge = 100f)

    @Test
    fun thePageScrollsFasterTheCloserTheFingerIsToItsEdge() {
        assertEquals(0f, speed(500f), 0f)
        assertEquals(0f, speed(100f), 0f)
        assertEquals(-0.5f, speed(50f), 0.001f)
        assertEquals(0.5f, speed(950f), 0.001f)
    }

    @Test
    fun aFingerPastTheEdgeScrollsAtFullSpeed() {
        assertEquals(-1f, speed(-300f), 0f)
        assertEquals(1f, speed(1300f), 0f)
    }
}
