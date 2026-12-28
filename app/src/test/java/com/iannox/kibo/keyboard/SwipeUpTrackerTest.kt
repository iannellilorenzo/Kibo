package com.iannox.kibo.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeUpTrackerTest {
    private val keyW = 100
    private val keyH = 150

    private fun armedAt(x: Float = 50f, y: Float = 500f) = SwipeUpTracker().apply { arm(0, 3, x, y, 1_000L) }

    @Test
    fun quickStraightRiseCompletes() {
        assertTrue(armedAt().completesAt(55f, 380f, 1_200L, keyW, keyH))
    }

    @Test
    fun tooSlowIsAGlide() {
        assertFalse(armedAt().completesAt(50f, 380f, 1_000L + SwipeUpTracker.MAX_MS + 1, keyW, keyH))
    }

    @Test
    fun riseMustLandWithinTheRowsAbove() {
        val swipe = armedAt()
        assertFalse(swipe.completesAt(50f, 420f, 1_100L, keyW, keyH))
        assertFalse(swipe.completesAt(50f, 100f, 1_100L, keyW, keyH))
    }

    @Test
    fun aWobbleMidSwipeRulesItOutEvenIfTheLiftIsStraight() {
        val swipe = armedAt()
        swipe.track(90f)
        assertFalse(swipe.completesAt(50f, 380f, 1_200L, keyW, keyH))
    }

    @Test
    fun liftAsideRulesItOut() {
        assertFalse(armedAt().completesAt(90f, 380f, 1_200L, keyW, keyH))
    }
}
