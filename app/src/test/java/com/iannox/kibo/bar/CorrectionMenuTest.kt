package com.iannox.kibo.bar

import org.junit.Assert.assertEquals
import org.junit.Test

class CorrectionMenuTest {
    private fun top(lineTop: Int, lineBottom: Int) = CorrectionMenu.topOf(lineTop, lineBottom, height = 300, roomTop = 50, roomBottom = 1000)

    @Test
    fun itOpensBelowTheWord() = assertEquals(240, top(200, 240))

    @Test
    fun itOpensAboveAWordAtTheEndOfTheScreen() = assertEquals(500, top(800, 840))

    @Test
    fun itNeverLeavesTheScreen() =
        assertEquals(50, CorrectionMenu.topOf(lineTop = 200, lineBottom = 240, height = 300, roomTop = 50, roomBottom = 400))
}
