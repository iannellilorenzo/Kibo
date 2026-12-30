package com.iannox.kibo.writing

import com.iannox.kibo.writing.TextFind.Options
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextFindTest {
    private val text = "Tea, tea and teapots: TEA"
    private val regex = Options(regex = true)

    private fun starts(text: String, words: String, options: Options = Options()) =
        TextFind.places(text, words, options)?.map { it.start }

    private fun replaced(text: String, words: String, replacement: String, options: Options = Options()): String {
        val places = TextFind.places(text, words, options)!!
        return text.take(places.first().start) + TextFind.replaced(text, places, replacement, options) + text.drop(places.last().end)
    }

    @Test
    fun everyPlaceIsFoundOnce() {
        assertEquals(listOf(0, 5, 13, 22), starts(text, "tea"))
        assertEquals(listOf(5, 13), starts(text, "tea", Options(exact = true)))
        assertEquals(listOf(0, 5, 22), starts(text, "tea", Options(whole = true)))
        assertEquals(listOf(0, 2), starts("aaaaa", "aa"))
        assertEquals(emptyList<Int>(), starts(text, ""))
        assertEquals("past one that is part of a word", listOf(5), starts("teas tea", "tea", Options(whole = true)))
    }

    @Test
    fun theReplacementTakesTheCapitals() {
        assertEquals("Milk, milk and milkpots: MILK", replaced(text, "tea", "milk"))
        assertEquals("Tea, milk and milkpots: TEA", replaced(text, "tea", "milk", Options(exact = true)))
        assertEquals("iPad, iPad and iPadpots: iPad", replaced(text, "tea", "iPad"))
        assertEquals(",  and pots: ", replaced(text, "tea", ""))
    }

    @Test
    fun aPatternFindsWhatItDescribes() {
        assertEquals(listOf(0, 5, 22), starts(text, "tea\\b", regex))
        assertEquals(listOf(5), starts(text, "tea\\b", regex.copy(exact = true)))
        assertEquals(listOf(TextFind.Place(3, 5, listOf("12", "2"))), TextFind.places("no 12, a3b", "\\d(\\d)?", regex.copy(whole = true)))
        assertEquals("each line has its start", listOf(0, 4), starts("one\ntwo", "^\\w", regex))
        assertEquals("nothing is no place", listOf(1), starts("axb", "x*", regex))
        assertEquals("the longer of two words", listOf(0, 5, 13, 22), starts(text, "tea|teapots", regex.copy(whole = true)))
        assertEquals("a dot is a dot without it", listOf(1), starts("a.b", "."))
    }

    @Test
    fun aPatternPutsBackWhatItTook() {
        assertEquals("2025/12/31", replaced("31-12-2025", "(\\d+)-(\\d+)-(\\d+)", "$3/$2/$1", regex))
        assertEquals("a\nb\tc", replaced("a, b; c", ", (b); ", "\\n$1\\t", regex))
        assertEquals("no such group, and signs as they are", "$2 $ \\x", replaced("a", "(a)", "$2 \\$ \\x", regex))
        assertEquals("the capitals are the pattern's own business", "bob Al", replaced("Al bob", "(\\w+) (\\w+)", "$2 $1", regex))
        assertEquals("a group left out is nothing", "-", replaced("a", "a(b)?", "$1-", regex))
    }

    @Test
    fun aPatternHalfWrittenFindsNothing() {
        for (half in listOf("(", "[a", "a{2", "*", "\\")) assertNull(half, starts("aa", half, regex))
    }

    @Test
    fun aSearchWithoutEndIsLeftToItself() {
        val end = CountDownLatch(1)
        assertNull(TextFind.inTime { end.await() })
        assertEquals("others go on beside it", listOf(0), starts("a", "a", regex))
        end.countDown()
    }
}
