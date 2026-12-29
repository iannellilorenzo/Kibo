package com.iannox.kibo.words

import org.junit.Assert.assertEquals
import org.junit.Test

class ContactNamesTest {
    private fun words(vararg names: String) = ContactNames.wordsOf(names.asSequence()).toList()

    @Test
    fun eachWordOfANameIsOne() =
        assertEquals(listOf("Anna", "Maria", "D'Angelo", "Jean-Luc"), words("Anna Maria", "D'Angelo", "anna", "Jean-Luc"))

    @Test
    fun aNameGetsItsCapitalAndLosesTheOthersOnlyIfAllAre() =
        assertEquals(listOf("Marco", "Rossi", "McKay", "IBM"), words("marco ROSSI", "McKay", "IBM"))

    @Test
    fun whatIsNoNameIsLeftOut() =
        assertEquals(listOf("Luca", "Lavoro"), words("Luca2", "Luca (lavoro)", "+39 333", "J. A.", "\uD83D\uDE00", "", "'ndrea"))
}
