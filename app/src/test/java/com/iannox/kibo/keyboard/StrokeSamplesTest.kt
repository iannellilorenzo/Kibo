package com.iannox.kibo.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class StrokeSamplesTest {
    private val samples = StrokeSamples()

    @Test
    fun aMovingFingerIsKeptAsItIs() {
        for (i in 0..5) samples.add(i / 10f, 0.5f, 1_000L + i * 16)
        assertArrayEquals(floatArrayOf(0f, 0.1f, 0.2f, 0.3f, 0.4f, 0.5f), samples.xs, 1e-6f)
        assertEquals(samples.size, samples.ys.size)
    }

    @Test
    fun aFingerThatStoppedFillsTheTimeAndroidSaidNothing() {
        samples.add(0.1f, 0.5f, 1_000)
        samples.add(0.2f, 0.6f, 1_008)
        samples.add(0.3f, 0.7f, 1_208)
        val rested = samples.xs.count { it == 0.2f }
        assertEquals(1 + 200 / 8, rested)
        assertEquals(rested, samples.ys.count { it == 0.6f })
        assertEquals(0.3f, samples.xs.last())
    }

    @Test
    fun aVeryLongStopIsNoLongerThanTheDecoderCanTell() {
        samples.add(0.1f, 0.5f, 0)
        samples.add(0.2f, 0.5f, 8)
        samples.add(0.3f, 0.5f, 60_000)
        assertEquals(63, samples.size)
    }

    @Test
    fun theWayOutOfTheFirstKeyIsNoStop() {
        samples.add(0.1f, 0.5f, 1_000)
        samples.add(0.2f, 0.5f, 1_200)
        assertEquals(2, samples.size)
    }

    @Test
    fun theNextGlideStartsWithNoStop() {
        samples.add(0.1f, 0.5f, 1_000)
        samples.clear()
        samples.add(0.2f, 0.5f, 5_000)
        assertEquals(1, samples.size)
    }
}
