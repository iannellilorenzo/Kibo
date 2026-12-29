package com.iannox.kibo.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoSlideTest {
    private val slide = UndoSlide(stepPx = 10f, slopPx = 8f, edgePx = 20f)

    private fun steps(x: Float) = if (slide.follows(x, 0f)) slide.takeSteps() else 0

    @Test
    fun leftGoesBackAndRightComesForward() {
        slide.start(100f, 0f)
        assertEquals("still a tap", 0, steps(93f))
        assertFalse(slide.isActive)
        assertEquals(2, steps(75f))
        assertEquals("less than a step more", 0, steps(71f))
        assertEquals(1, steps(70f))
        assertEquals(-1, steps(80f))
        assertEquals(-3, steps(110f))
    }

    @Test
    fun aFingerThatMovesAwayUpwardsDoesNotSlide() {
        slide.start(100f, 100f)
        assertFalse(slide.follows(88f, 60f))
        assertTrue(slide.follows(50f, 60f))
    }

    @Test
    fun atTheEndOfTheScreenItGoesOn() {
        slide.start(30f, 0f)
        assertEquals(0, slide.stepAtEdge(1000))
        steps(15f)
        assertEquals(1, slide.stepAtEdge(1000))
        steps(400f)
        assertEquals(0, slide.stepAtEdge(1000))
        steps(990f)
        assertEquals(-1, slide.stepAtEdge(1000))
    }

    @Test
    fun aButtonAtTheEdgeOnlyGoesOnTowardsIt() {
        slide.start(5f, 0f)
        steps(16f)
        assertTrue(slide.isActive)
        assertEquals(0, slide.stepAtEdge(1000))
    }

    @Test
    fun onceOverNothingFollows() {
        assertFalse(slide.follows(500f, 0f))
        slide.start(100f, 0f)
        steps(50f)
        slide.end()
        assertFalse(slide.follows(0f, 0f))
        assertEquals(0, slide.stepAtEdge(1000))
    }
}
