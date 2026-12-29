package com.iannox.kibo.ui

import com.iannox.kibo.ui.NearGrid.Companion.rowsNear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NearGridTest {
    @Test
    fun aScreenBeforeAndAfterIsReady() {
        assertEquals(0..6, rowsNear(scrollPx = 0, sightPx = 300, rowPx = 100, count = 75))
        assertEquals(7..16, rowsNear(scrollPx = 1050, sightPx = 300, rowPx = 100, count = 75))
    }

    @Test
    fun rowsEndWithTheList() {
        assertEquals(69..74, rowsNear(scrollPx = 7200, sightPx = 300, rowPx = 100, count = 75))
        assertEquals(0..1, rowsNear(scrollPx = 0, sightPx = 300, rowPx = 100, count = 2))
        assertTrue(rowsNear(scrollPx = 0, sightPx = 300, rowPx = 100, count = 0).isEmpty())
    }

    @Test
    fun everyRowInSightIsNear() {
        for (scroll in 0..7200) {
            val near = rowsNear(scroll, 300, 100, 75)
            for (row in scroll / 100..((scroll + 299) / 100).coerceAtMost(74)) assertTrue("$row at $scroll", row in near)
        }
    }
}
