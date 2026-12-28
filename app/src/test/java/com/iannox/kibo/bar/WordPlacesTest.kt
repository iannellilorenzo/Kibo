package com.iannox.kibo.bar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordPlacesTest {
    @Test
    fun theTopMatchIsInTheMiddle() {
        assertEquals(listOf("second", "top", "third"), WordPlaces.of(listOf("top", "second", "third", "fourth")).words)
        assertEquals(listOf("", "top", ""), WordPlaces.of(listOf("top")).words)
    }

    @Test
    fun singleWordsShareTheBarEvenlyHoweverLong() {
        val places = WordPlaces.of(listOf("precipitevolissimevolmente", "a", "b"))
        assertEquals(listOf(1f, 1f, 1f), places.weights)
        assertFalse(places.isSmaller)
    }

    @Test
    fun aDateTakesTheRoomItNeeds() {
        val places = WordPlaces.of(listOf("venerdì 1 gennaio", "1/1", "1 gen"))
        assertTrue(places.weights[1] > places.weights[0])
        assertFalse(places.isSmaller)
        assertTrue(WordPlaces.of(listOf("venerdì 1 gennaio 2027", "1 gennaio 2027", "01/01/2027")).isSmaller)
    }
}
