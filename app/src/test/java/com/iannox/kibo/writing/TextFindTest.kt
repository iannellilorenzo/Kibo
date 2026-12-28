package com.iannox.kibo.writing

import com.iannox.kibo.writing.TextFind.Options
import org.junit.Assert.assertEquals
import org.junit.Test

class TextFindTest {
    private val text = "Tea, tea and teapots: TEA"

    private fun replaced(replacement: String, options: Options = Options()): String {
        val places = TextFind.places(text, "tea", options)
        return text.take(places.first()) + TextFind.replaced(text, places, 3, replacement, options) + text.drop(places.last() + 3)
    }

    @Test
    fun everyPlaceIsFoundOnce() {
        assertEquals(listOf(0, 5, 13, 22), TextFind.places(text, "tea", Options()))
        assertEquals(listOf(5, 13), TextFind.places(text, "tea", Options(exact = true)))
        assertEquals(listOf(0, 5, 22), TextFind.places(text, "tea", Options(whole = true)))
        assertEquals(listOf(0, 2), TextFind.places("aaaaa", "aa", Options()))
        assertEquals(emptyList<Int>(), TextFind.places(text, "", Options()))
        assertEquals("past one that is part of a word", listOf(5), TextFind.places("teas tea", "tea", Options(whole = true)))
    }

    @Test
    fun theReplacementTakesTheCapitals() {
        assertEquals("Milk, milk and milkpots: MILK", replaced("milk"))
        assertEquals("Tea, milk and milkpots: TEA", text.take(5) + TextFind.replaced(text, listOf(5, 13), 3, "milk", Options(exact = true)) + text.drop(16))
        assertEquals("iPad, iPad and iPadpots: iPad", replaced("iPad"))
        assertEquals(",  and pots: ", replaced(""))
    }
}
