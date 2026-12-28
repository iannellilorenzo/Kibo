package com.iannox.kibo.settings

import com.iannox.kibo.ui.snapToStep
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsSlidersTest {

    @Test
    fun aTypedValueGoesToTheNearestStep() {
        assertEquals(60, snapToStep(60, min = 50, max = 100, step = 5))
        assertEquals(60, snapToStep(62, min = 50, max = 100, step = 5))
        assertEquals(65, snapToStep(63, min = 50, max = 100, step = 5))
        assertEquals(63, snapToStep(63, min = 50, max = 100, step = 1))
    }

    @Test
    fun stepsAreCountedFromTheLowestValue() {
        assertEquals(13, snapToStep(12, min = 3, max = 23, step = 10))
        assertEquals(-5, snapToStep(-6, min = -15, max = 15, step = 5))
    }

    @Test
    fun aValueOutOfRangeGoesToTheEnd() {
        assertEquals(50, snapToStep(-7, min = 50, max = 100, step = 5))
        assertEquals(100, snapToStep(Int.MAX_VALUE, min = 50, max = 100, step = 5))
        assertEquals(11, snapToStep(11, min = 0, max = 11, step = 3))
    }
}
