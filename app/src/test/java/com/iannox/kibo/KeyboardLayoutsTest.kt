package com.iannox.kibo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardLayoutsTest {

    @Test
    fun defaultsFollowGboardPerLanguage() {
        assertEquals(listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), KeyboardLayouts.defaultLetterRows("ES"))
        assertEquals(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), KeyboardLayouts.defaultLetterRows("IT"))
        assertEquals(KeyboardLayouts.defaultLetterRows("IT"), KeyboardLayouts.defaultLetterRows("EN"))
    }

    @Test
    fun storedRowsRoundTripAndBrokenOnesAreRejected() {
        val es = KeyboardLayouts.defaultLetterRows("ES")
        assertEquals(es, KeyboardLayouts.decodeRows(KeyboardLayouts.encodeRows(es)))
        assertNull(KeyboardLayouts.decodeRows(null))
        assertNull(KeyboardLayouts.decodeRows("qwertyuiop\nasdfghjkl"))
        assertNull(KeyboardLayouts.decodeRows("qwertyuiop\nasdfghjkl\nzxcvbnq"))
        assertNull(KeyboardLayouts.decodeRows("qwertyuiop\nasdfghjkl\nzxcvbn1"))
        assertNull(KeyboardLayouts.decodeRows("Qwertyuiop\nasdfghjkl\nzxcvbnm"))
    }

    @Test
    fun swappingKeepsEveryLetterAndEveryRowLength() {
        val qwerty = KeyboardLayouts.defaultLetterRows("IT")
        val azerty = KeyboardLayouts.swapLetter(KeyboardLayouts.swapLetter(qwerty, 0, 'A'), 1, 'z')
        assertEquals(listOf("azertyuiop", "qsdfghjkl", "wxcvbnm"), azerty)
        assertEquals(listOf("ñwertyuiop", "asdfghjklq", "zxcvbnm"),
            KeyboardLayouts.swapLetter(KeyboardLayouts.defaultLetterRows("ES"), 0, 'ñ'))
        assertEquals(qwerty, KeyboardLayouts.swapLetter(qwerty, 0, '1'))
        assertEquals(qwerty, KeyboardLayouts.swapLetter(qwerty, 99, 'a'))
    }

    @Test
    fun longPressPutsTheTopRowDigitFirstThenLanguageAccents() {
        assertEquals("3èéêëęėē", KeyboardLayouts.letterAlternates('e'.code, "IT", upper = false))
        assertEquals("3éèëêęėē", KeyboardLayouts.letterAlternates('e'.code, "ES", upper = false))
        assertEquals("3èéêëē", KeyboardLayouts.letterAlternates('e'.code, "EN", upper = false))
        assertEquals("9ÒÓÔÖÕŒØŌº", KeyboardLayouts.letterAlternates('o'.code, "IT", upper = true))
    }

    @Test
    fun lettersMissingFromALanguageFallBackToTheDefaults() {
        assertEquals("ç", KeyboardLayouts.letterAlternates('c'.code, "IT", upper = false))
        assertEquals("", KeyboardLayouts.letterAlternates('k'.code, "IT", upper = false))
        assertNull(KeyboardLayouts.letterAlternates('.'.code, "IT", upper = false))
        assertNull(KeyboardLayouts.letterAlternates('ñ'.code, "ES", upper = false))
    }

    @Test
    fun spaceBarShowsTheLanguageInItsOwnName() {
        assertEquals("Italiano", KeyboardLayouts.spaceLabel("IT"))
        assertEquals("Español", KeyboardLayouts.spaceLabel("ES"))
        assertEquals("English", KeyboardLayouts.spaceLabel("EN"))
    }
}
