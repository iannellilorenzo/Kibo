package com.iannox.kibo.clipboard

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipDragTest {
    @Test
    fun aClipGoesWhereItsMiddleIsNearestAndTheOthersMakeRoom() {
        val places = listOf(50f to 50f, 150f to 50f, 50f to 200f, 150f to 200f)
        assertEquals(0, ClipDrag.nearest(60f, 90f, places))
        assertEquals(3, ClipDrag.nearest(400f, 900f, places))
        assertEquals(listOf("b", "c", "a", "d"), ClipDrag.moved(listOf("a", "b", "c", "d"), from = 0, to = 2))
        assertEquals(listOf("d", "a", "b", "c"), ClipDrag.moved(listOf("a", "b", "c", "d"), from = 3, to = 0))
    }
}
