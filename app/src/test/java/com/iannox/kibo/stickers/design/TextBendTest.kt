package com.iannox.kibo.stickers.design

import com.iannox.kibo.stickers.design.TextBend.Curve
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextBendTest {
    private fun bend(curve: Curve, pct: Int, width: Float = 400f) = TextBend(curve, pct, width, height = 60f, textSize = 50f, room = 250f)

    @Test
    fun anArcIsTheSameOnBothSidesAndBendsBothWays() {
        for (pct in listOf(-100, -40, 5, 50, 100)) {
            val bend = bend(Curve.ARC, pct)
            val left = bend.at(-200f, 0f)
            val right = bend.at(200f, 0f)
            assertEquals("$pct", -left.x, right.x, 0.01f)
            assertEquals("$pct", left.y, right.y, 0.01f)
            assertEquals("$pct", -left.angle, right.angle, 0.001f)
            assertEquals("the ends go down as it bends up", pct > 0, right.y > bend.at(0f, 0f).y)
            assertEquals("the middle does not turn", 0f, bend.at(0f, 0f).angle, 0f)
        }
        assertEquals(TextBend.Place(120f, 7f, 0f), bend(Curve.ARC, 0).at(120f, 7f))
    }

    @Test
    fun atItsMostAnArcNearlyCloses() {
        val bend = bend(Curve.ARC, 100)
        val gap = hypot(bend.at(200f, 0f).x - bend.at(-200f, 0f).x, bend.at(200f, 0f).y - bend.at(-200f, 0f).y)
        assertTrue("$gap", gap in 10f..30f)
    }

    @Test
    fun aRingFollowsTheEdgesWhateverIsWritten() {
        for (width in listOf(50f, 400f, 1000f)) for (pct in listOf(100, -100)) {
            val bend = bend(Curve.RING, pct, width)
            for (x in listOf(-width / 2, 0f, width / 3)) assertEquals(220f, bend.at(x, 0f).run { hypot(this.x, y) }, 0.1f)
            assertEquals("on top or at the bottom", pct > 0, bend.at(0f, 0f).y < 0)
            assertEquals(500f, bend.box.width, 0.1f)
        }
        assertTrue(bend(Curve.RING, 100, 1000f).hasRoom)
        assertFalse("longer than the ring", bend(Curve.RING, 100, 1400f).hasRoom)
        assertFalse(bend(Curve.RING, 30).hasRoom)
        assertTrue("on the ring", bend(Curve.RING, 100).has(0f, 215f, 5f))
        assertFalse("in the middle of it", bend(Curve.RING, 100).has(0f, 0f, 5f))
    }

    @Test
    fun theBoxHoldsAllOfIt() {
        for (curve in Curve.entries) for (pct in listOf(-100, -50, 50, 100)) {
            val bend = bend(curve, pct)
            for (x in -200..200 step 10) for (y in listOf(-30f, 0f, 30f)) {
                val at = bend.at(x.toFloat(), y)
                assertTrue("$curve $pct", at.x in bend.box.left - 2..bend.box.right + 2 && at.y in bend.box.top - 2..bend.box.bottom + 2)
            }
        }
    }

    @Test
    fun aWaveGoesUpAndDownAsMuch() {
        val bend = bend(Curve.WAVE, 50)
        assertEquals(-bend.at(-100f, 0f).y, bend.at(100f, 0f).y, 0.01f)
        assertTrue(abs(bend.at(100f, 0f).y) > 20)
    }
}
