package com.iannox.kibo.stickers.design

import com.iannox.kibo.stickers.design.StickerClip.Order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerClipTest {
    @Test
    fun theWayBackCanHaveMomentsOfItsOwn() {
        val bothWays = StickerClip(order = Order.BOTH_WAYS)
        assertEquals(listOf("a", "b", "c", "B"), bothWays.inOrder(listOf("a", "b", "c"), listOf("A", "B", "C")))
        for (count in 1..5) assertEquals(bothWays.inOrder(List(count) { it }).size, bothWays.steps(count))
    }

    private val second = StickerClip(fromMs = 1000, lengthMs = 400)

    @Test
    fun momentsAreAStepApart() = assertEquals(listOf(1000, 1080, 1160, 1240, 1320), second.moments(5000))

    @Test
    fun twiceAsFastTakesHalfAsMany() = assertEquals(listOf(1000, 1160), second.copy(speedPct = 200, lengthMs = 320).moments(5000))

    @Test
    fun slowerTakesMore() = assertEquals(listOf(1000, 1040, 1080, 1120), second.copy(speedPct = 50, lengthMs = 160).moments(5000))

    @Test
    fun itCanGoBackward() = assertEquals(listOf(1320, 1240, 1160, 1080, 1000), second.copy(order = Order.BACKWARD).moments(5000))

    @Test
    fun bothWaysShowsTheEndsOnce() {
        val bothWays = second.copy(order = Order.BOTH_WAYS)
        assertEquals(listOf(1000, 1080, 1160, 1240, 1320, 1240, 1160, 1080), bothWays.moments(5000))
        assertEquals(listOf(1000), bothWays.copy(lengthMs = 80).moments(5000))
        assertEquals(listOf(1000, 1080), bothWays.copy(lengthMs = 160).moments(5000))
    }

    @Test
    fun itEndsWithTheSourceAndHasAtLeastOneMoment() {
        assertEquals(2, second.moments(1170).size)
        assertEquals(1, second.moments(1010).size)
    }

    @Test
    fun noStickerIsLongerThanTheLimit() {
        for (speed in listOf(25, 100, 300)) for (order in Order.entries) for (step in listOf(50, 80, 120)) {
            val clip = StickerClip(lengthMs = StickerClip.ALL_MS, speedPct = speed, order = order, stepMs = step)
            val lasts = clip.moments(1_000_000).size * step
            assertTrue("$clip lasts $lasts", lasts in 9_500..StickerClip.MAX_MS)
        }
    }

    @Test
    fun onlyAllOfItAsItGoesIsLeftAlone() {
        val all = StickerClip(lengthMs = StickerClip.ALL_MS)
        assertTrue(all.keepsAll(60_000))
        assertTrue(second.copy(fromMs = 0).keepsAll(400))
        for (changed in listOf(second, all.copy(speedPct = 150), all.copy(order = Order.BACKWARD), all.copy(lengthMs = 300))) {
            assertFalse("$changed", changed.keepsAll(400))
        }
    }

    @Test
    fun manyGoAtTheSamePace() {
        val pace = StickerClip(lengthMs = 3000, speedPct = 50, order = StickerClip.Order.BOTH_WAYS, stepMs = 50)
        assertEquals("one that does not move only lasts as long", StickerClip(lengthMs = 3000, stepMs = 50), StickerClip.paced(own = null, pace))
        val own = StickerClip(fromMs = 200, lengthMs = 5000)
        // Slower and back again, half of ten seconds is two and a half of the source.
        assertEquals(own.copy(lengthMs = 2500, speedPct = 50, order = pace.order, stepMs = 50), StickerClip.paced(own, pace))
        assertEquals(own, StickerClip.paced(own, pace = null))
        assertEquals(null, StickerClip.paced(own = null, pace = null))
    }
}
