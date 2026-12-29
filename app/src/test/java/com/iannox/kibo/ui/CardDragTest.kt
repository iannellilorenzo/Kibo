package com.iannox.kibo.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CardDragTest {
    @Test
    fun aCardGoesWhereItsMiddleIsNearestAndTheOthersMakeRoom() {
        val places = listOf(50f to 50f, 150f to 50f, 50f to 200f, 150f to 200f)
        assertEquals(0, CardDrag.nearest(60f, 90f, places))
        assertEquals(3, CardDrag.nearest(400f, 900f, places))
        assertEquals(listOf("b", "c", "a", "d"), CardDrag.moved(listOf("a", "b", "c", "d"), from = 0, to = 2))
        assertEquals(listOf("d", "a", "b", "c"), CardDrag.moved(listOf("a", "b", "c", "d"), from = 3, to = 0))
    }
}
