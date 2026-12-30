package com.iannox.kibo.writing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlidedWordTest {
    private val glided = GlidedWord()

    private fun glide(text: String, word: String, prevWord: String = "") =
        FakeTextField(text).also { glided.write(it, word, prevWord) }

    @Test
    fun aGlidedWordBringsTheSpaceTheTextLacks() {
        assertEquals("ciao come|", glide("ciao|", "come").toString())
        assertEquals("ciao, come|", glide("ciao,|", "come").toString())
        assertEquals("ciao come|", glide("ciao |", "come").toString())
        assertEquals("(come|", glide("(|", "come").toString())
        assertEquals("come|", glide("|", "come").toString())
    }

    @Test
    fun aQuoteIsPartedFromTheWordOnlyIfItCloses() {
        assertEquals("\"come|", glide("\"|", "come").toString())
        assertEquals("ciao \"come|\"", glide("ciao \"|\"", "come").toString())
        assertEquals("disse:\"come|", glide("disse:\"|", "come").toString())
        assertEquals("(\"come|", glide("(\"|", "come").toString())
        assertEquals("\"ciao\" come|", glide("\"ciao\"|", "come").toString())
        assertEquals("\"Ciao!\" come|", glide("\"Ciao!\"|", "come").toString())
    }

    @Test
    fun theNextKeyTakesTheWordOnce() {
        val field = glide("ciao|", "come", prevWord = "ciao")
        val taken = glided.take(field)
        assertEquals("come", taken?.word)
        assertEquals("ciao", taken?.prevWord)
        assertNull(glided.take(field))
    }

    @Test
    fun aWordNoLongerAtTheCursorIsNotTheGlidedOne() {
        val field = glide("|", "come")
        field.commitText("s", 1)
        assertFalse(glided.isAtCursor(field))
        assertNull(glided.take(field))
    }

    @Test
    fun swappingKeepsTheNewWordWaiting() {
        val field = glide("ciao|", "come", prevWord = "ciao")
        assertEquals("come", glided.swap(field, "cose")?.word)
        assertEquals("ciao cose|", field.toString())
        assertTrue(glided.isAtCursor(field))
        val taken = glided.take(field)
        assertEquals("cose", taken?.word)
        assertEquals("ciao", taken?.prevWord)
    }

    @Test
    fun nothingIsSwappedOnceCleared() {
        val field = glide("|", "come")
        glided.clear()
        assertNull(glided.swap(field, "cose"))
        assertEquals("come|", field.toString())
        assertFalse(glided.ends("come"))
    }

    @Test
    fun theBarKeepsTheAlternativesWhileTheWordEndsTheText() {
        glide("ciao|", "come")
        assertTrue(glided.ends("ciao come"))
        assertFalse(glided.ends("ciao come "))
    }
}
