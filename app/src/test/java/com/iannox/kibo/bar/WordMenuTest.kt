package com.iannox.kibo.bar

import org.junit.Assert.assertEquals
import org.junit.Test

class WordMenuTest {
    private fun top(wordTop: Int, wordBottom: Int, above: Boolean = false, roomBottom: Int = 1000) =
        WordMenu.topOf(wordTop, wordBottom, height = 300, roomTop = 50, roomBottom = roomBottom, above = above)

    @Test
    fun itOpensBelowTheWord() = assertEquals(240, top(200, 240))

    @Test
    fun itOpensAboveAWordAtTheEndOfTheScreen() = assertEquals(500, top(800, 840))

    @Test
    fun itOpensOverASuggestion() = assertEquals(400, top(700, 740, above = true))

    @Test
    fun itOpensBelowASuggestionAtTheTopOfTheScreen() = assertEquals(140, top(100, 140, above = true))

    @Test
    fun itNeverLeavesTheScreen() {
        assertEquals(50, top(200, 240, roomBottom = 400))
        assertEquals(50, top(200, 240, above = true, roomBottom = 400))
    }
}
