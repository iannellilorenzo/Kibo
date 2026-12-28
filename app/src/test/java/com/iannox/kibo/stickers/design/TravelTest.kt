package com.iannox.kibo.stickers.design

import com.iannox.kibo.stickers.design.Travel.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TravelTest {
    private val start = 100f to 500f
    private val end = 900f to 500f

    private fun assertAt(expected: Pair<Float, Float>, at: Pair<Float, Float>, message: String = "") {
        assertEquals("$message x", expected.first, at.first, 0.1f)
        assertEquals("$message y", expected.second, at.second, 0.1f)
    }

    @Test
    fun whicheverWayItGoesFromOneEndToTheOther() {
        for (way in Way.entries) for (to in listOf(end, 100f to 900f, 100f to 100f, 300f to 200f, start)) for (bounces in Travel.BOUNCES) {
            val travel = Travel(0f, 0f, way, bounces = bounces)
            assertAt(start, travel.at(0f, start, to), "$way $to")
            assertAt(to, travel.at(1f, start, to), "$way $to")
        }
    }

    @Test
    fun itMayTakeLessOrComeBack() {
        val quick = Travel(0f, 0f, takesPct = 50)
        assertAt(end, quick.at(0.5f, start, end))
        assertAt(end, quick.at(0.8f, start, end))
        val back = Travel(0f, 0f, returns = true)
        assertAt(end, back.at(0.5f, start, end))
        assertAt(start, back.at(1f, start, end))
    }

    @Test
    fun aCurveBendsUpFromEitherSide() {
        val curved = Travel(0f, 0f, Way.CURVED)
        assertTrue(curved.at(0.5f, start, end).second < 400)
        assertTrue(curved.at(0.5f, end, start).second < 400)
        assertTrue(curved.copy(bendPct = -50).at(0.5f, start, end).second > 600)
    }

    @Test
    fun whatFallsNeverGoesThroughTheGroundAndHitsItEachTime() {
        val top = 500f to 0f
        val ground = 600f to 1000f
        val heights = (0..1000).map { 1000 - Travel(0f, 0f, Way.BOUNCING, bounces = 3).at(it / 1000f, top, ground).second }
        assertTrue(heights.all { it >= -0.1f })
        val tops = (1 until 1000).filter { heights[it] > heights[it - 1] && heights[it] >= heights[it + 1] }.map { heights[it] }
        assertEquals("each lower than the one before", 3, tops.size)
        assertEquals(tops.sortedDescending(), tops)
    }
}
