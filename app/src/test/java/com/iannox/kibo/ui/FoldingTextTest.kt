package com.iannox.kibo.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FoldingTextTest {
    private fun cut(text: String, start: Int, end: Int) = text.substring(0, wordEnd(text, start, end))

    @Test
    fun aTextIsCutBetweenWords() {
        assertEquals("Shows the last", cut("Shows the last copied text", 0, 17))
        assertEquals("Shows the last", cut("Shows the last copied text", 0, 14))
    }

    @Test
    fun noMarkIsLeftBeforeTheDots() {
        assertEquals("One tap", cut("One tap, and it is there", 0, 10))
        assertEquals("One tap (or two)", cut("One tap (or two), and it is there", 0, 19))
    }

    @Test
    fun aWordLongerThanTheLineIsCut() {
        assertEquals("On\nabcdef", cut("On\nabcdefghij", 3, 9))
    }

    @Test
    fun allOfItMayFit() {
        assertEquals("Short", cut("Short", 0, 5))
    }
}
