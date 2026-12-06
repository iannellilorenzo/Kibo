package com.iannox.kibo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardLayoutsTest {

    private val qwerty = KiboPrefs.DEFAULT_LETTER_CHARS

    @Test
    fun spanishAddsEnyeToTheMiddleRow() {
        assertEquals(listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), KeyboardLayouts.letterRows("ES", qwerty))
        assertEquals(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), KeyboardLayouts.letterRows("IT", qwerty))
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
