package com.iannox.kibo.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SampleBufferTest {

    @Test
    fun growsPastItsInitialCapacity() {
        val buffer = SampleBuffer(2)
        repeat(5) { buffer.add(it.toFloat()) }
        assertEquals(5, buffer.size)
        assertArrayEquals(floatArrayOf(0f, 1f, 2f, 3f, 4f), buffer.toFloatArray(), 0f)
    }

    @Test
    fun clearKeepsNothingVisible() {
        val buffer = SampleBuffer(4)
        buffer.add(1f)
        buffer.clear()
        buffer.add(2f)
        assertArrayEquals(floatArrayOf(2f), buffer.toFloatArray(), 0f)
    }

    @Test
    fun copyIsDetachedFromLaterSamples() {
        val buffer = SampleBuffer(4)
        buffer.add(1f)
        val copy = buffer.toFloatArray()
        buffer.add(2f)
        assertArrayEquals(floatArrayOf(1f), copy, 0f)
    }

    @Test(expected = IndexOutOfBoundsException::class)
    fun readsOnlyWhatWasAdded() {
        val buffer = SampleBuffer(4)
        buffer.add(1f)
        buffer[1]
    }
}
