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
    fun itEntersInTheTimeItIsGiven() {
        // Four seconds long.
        assertEquals(listOf(0.1f, 0.5f, 1f), Timing(entrance = Entrance.TRACE, entranceMs = 900).at(0, 4, 9))
        val slow = Timing(entrance = Entrance.TRACE, entranceMs = 10_000)
        assertEquals("all there for the last quarter", listOf(false, true), slow.at(29, 30).map { it == 1f })
        assertEquals("or as long as it takes to leave", listOf(false, true, false), slow.copy(leavesToo = true).at(18, 20, 22).map { it == 1f })
    }

    @Test
    fun anotherEntranceTakesItsTimeUnlessTheUserPickedOne() {
        assertEquals(Entrance.TRACE.usualMs, Timing(entrance = Entrance.FADE).entering(Entrance.TRACE).entranceMs)
        assertEquals(1200, Timing(entrance = Entrance.FADE, entranceMs = 1200).entering(Entrance.TRACE).entranceMs)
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
