package com.iannox.kibo

import com.iannox.kibo.StickerLayer.Entrance
import com.iannox.kibo.StickerLayer.Moment
import com.iannox.kibo.StickerLayer.Timing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerLayerTest {
    private fun Timing.at(vararg steps: Int, of: Int = 40) = steps.map { shownAt(Moment(it, of, stepMs = 100)) }

    @Test
    fun itIsThereAllTheTimeUnlessAsked() = assertEquals(listOf(1f, 1f, 1f), Timing().at(0, 20, 39))

    @Test
    fun itComesAndGoes() = assertEquals(listOf(0f, 1f, 1f, 0f), Timing(fromPct = 25, lengthPct = 50).at(9, 10, 29, 30))

    @Test
    fun itNeverStaysPastTheEnd() = assertEquals(listOf(0f, 1f), Timing(fromPct = 50, lengthPct = 100).at(19, 39))

    @Test
    fun itEntersInAMomentAndMayLeaveTheSameWay() {
        val timing = Timing(fromPct = 25, lengthPct = 50, entrance = Entrance.FADE)
        assertEquals(listOf(0f, 0.2f, 0.8f, 1f, 1f), timing.at(9, 10, 13, 14, 29))
        assertEquals(listOf(0.2f, 1f, 1f, 0.2f, 0f), timing.copy(leavesToo = true).at(10, 14, 25, 29, 30))
    }

    @Test
    fun whatMovesStartsAsItComesOn() =
        assertEquals(listOf(0, 1900), listOf(10, 29).map { Timing(fromPct = 25, lengthPct = 50).agedAt(Moment(it, 40, stepMs = 100)) })

    @Test
    fun howeverShortItIsSeen() {
        for (steps in 1..30) for (from in 0..95 step 5) for (length in 5..100 step 5) for (entrance in Entrance.entries) {
            val timing = Timing(from, length, entrance, leavesToo = true)
            assertTrue("$steps $timing", timing.at(*IntArray(steps) { it }, of = steps).any { it > 0 })
        }
    }
}
