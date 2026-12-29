package com.iannox.kibo.keyboard

import com.iannox.kibo.words.Languages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutsTest {

    private val QWERTY = "qwertyuiop"

    @Test
    fun defaultsFollowGboardPerLanguage() {
        assertEquals(listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), KeyboardLayouts.defaultLetterRows("ES"))
        assertEquals(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), KeyboardLayouts.defaultLetterRows("IT"))
        assertEquals(KeyboardLayouts.defaultLetterRows("IT"), KeyboardLayouts.defaultLetterRows("EN"))
        assertEquals(listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"), KeyboardLayouts.defaultLetterRows("DE"))
        assertEquals(listOf("azertyuiop", "qsdfghjklm", "wxcvbn'"), KeyboardLayouts.defaultLetterRows("FR"))
        for (lang in Languages.SUPPORTED) {
            val rows = KeyboardLayouts.defaultLetterRows(lang)
            assertEquals(lang, rows, KeyboardLayouts.decodeRows(KeyboardLayouts.encodeRows(rows)))
        }
    }

    @Test
    fun storedRowsRoundTripAndBrokenOnesAreRejected() {
        val es = KeyboardLayouts.defaultLetterRows("ES")
        assertEquals(es, KeyboardLayouts.decodeRows(KeyboardLayouts.encodeRows(es)))
        assertNull(KeyboardLayouts.decodeRows(null))
        assertNull(KeyboardLayouts.decodeRows("qwertyuiop\nasdfghjkl"))
        assertNull(KeyboardLayouts.decodeRows("qwertyuiop\nasdfghjkl\nzxcvbnq"))
        assertNull(KeyboardLayouts.decodeRows("qwertyuiop\nasdfghjkl\nzxcvbn1"))
        assertNull(KeyboardLayouts.decodeRows("qwertyuiop\nasdfghjkl\nzxcvbn''"))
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
    fun longPressPutsTheLanguageAccentsFirstThenTheTopRowDigit() {
        assertEquals("èéêëęėē3", KeyboardLayouts.letterAlternates('e'.code, "IT", upper = false, topRow = QWERTY))
        assertEquals("éèëêęėē3", KeyboardLayouts.letterAlternates('e'.code, "ES", upper = false, topRow = QWERTY))
        assertEquals("éèêëē3", KeyboardLayouts.letterAlternates('e'.code, "EN", upper = false, topRow = QWERTY))
        assertEquals("ÒÓÔÖÕŒØŌº9", KeyboardLayouts.letterAlternates('o'.code, "IT", upper = true, topRow = QWERTY))
        // AZERTY: the digit follows the key's place, so "a" gets 1 and "q" none.
        assertEquals("àâæáäãåāª1", KeyboardLayouts.letterAlternates('a'.code, "FR", upper = false, topRow = "azertyuiop"))
        assertEquals('1', KeyboardLayouts.letterHint('a'.code, "FR", upper = false, topRow = "azertyuiop"))
        assertEquals('à', KeyboardLayouts.letterHint('a'.code, "IT", upper = false, topRow = QWERTY))
        assertNull(KeyboardLayouts.letterHint('\''.code, "FR", upper = false, topRow = "'zertyuiop"))
        assertEquals("", KeyboardLayouts.letterAlternates('q'.code, "FR", upper = false, topRow = "azertyuiop"))
    }

    @Test
    fun accentsOf_startsFromThoseOfTheLanguages() {
        val e = KeyboardLayouts.accentsOf('e')
        assertEquals("é", e.first())
        assertTrue(e.containsAll(listOf("è", "ë", "ě", "ĕ")))
        assertEquals(e.size, e.toSet().size)
        assertTrue("ß" in KeyboardLayouts.accentsOf('s'))
        assertFalse("ñ" in KeyboardLayouts.accentsOf('ñ'))
        assertEquals(emptyList<String>(), KeyboardLayouts.accentsOf('q'))
    }

    @Test
    fun letterHint_followsChoiceOnlyWhileOffered() {
        assertEquals('é', KeyboardLayouts.letterHint('e'.code, "IT", upper = false, topRow = QWERTY, choice = 'é'))
        assertEquals('É', KeyboardLayouts.letterHint('e'.code, "IT", upper = true, topRow = QWERTY, choice = 'é'))
        // A choice the language or layout no longer offers falls back to the default.
        assertEquals('3', KeyboardLayouts.letterHint('e'.code, "EN", upper = false, topRow = QWERTY, choice = 'ę'))
        assertEquals('1', KeyboardLayouts.letterHint('a'.code, "FR", upper = false, topRow = "azertyuiop", choice = '7'))
    }

    @Test
    fun lettersMissingFromALanguageFallBackToTheDefaults() {
        assertEquals("ç", KeyboardLayouts.letterAlternates('c'.code, "IT", upper = false, topRow = QWERTY))
        assertEquals("", KeyboardLayouts.letterAlternates('k'.code, "IT", upper = false, topRow = QWERTY))
        assertNull(KeyboardLayouts.letterAlternates('.'.code, "IT", upper = false, topRow = QWERTY))
        assertNull(KeyboardLayouts.letterAlternates('ñ'.code, "ES", upper = false, topRow = QWERTY))
    }

    @Test
    fun addressFieldsGetTheirOwnKeys() {
        val text = android.text.InputType.TYPE_CLASS_TEXT
        assertEquals(FieldKind.URL, FieldKind.of(text or android.text.InputType.TYPE_TEXT_VARIATION_URI))
        assertEquals(FieldKind.EMAIL, FieldKind.of(text or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertEquals(FieldKind.TEXT, FieldKind.of(text or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES))
        assertEquals(FieldKind.TEXT, FieldKind.of(android.text.InputType.TYPE_CLASS_NUMBER))

        val url = KeyboardLayouts.periodAlternates(FieldKind.URL, "IT")!!
        assertEquals(listOf(".com", ".it", ".net", ".org", ".info"), url.take(5))
        assertEquals(".com", KeyboardLayouts.periodAlternates(FieldKind.EMAIL, "DE")?.first())
        assertEquals(".de", KeyboardLayouts.periodAlternates(FieldKind.EMAIL, "DE")?.get(1))
        assertNull(KeyboardLayouts.periodAlternates(FieldKind.TEXT, "IT"))
        assertEquals('/', KeyboardLayouts.commaKey(FieldKind.URL))
        assertEquals('@', KeyboardLayouts.commaKey(FieldKind.EMAIL))
        assertEquals(',', KeyboardLayouts.commaKey(FieldKind.TEXT))
    }

    @Test
    fun spaceBarShowsTheLanguageInItsOwnName() {
        assertEquals("Italiano", KeyboardLayouts.spaceLabel("IT"))
        assertEquals("Español", KeyboardLayouts.spaceLabel("ES"))
        assertEquals("English", KeyboardLayouts.spaceLabel("EN"))
        assertEquals("Deutsch", KeyboardLayouts.spaceLabel("DE"))
        assertEquals("Français", KeyboardLayouts.spaceLabel("FR"))
        assertEquals("English", KeyboardLayouts.spaceLabel(listOf("EN")))
        assertEquals("EN · IT", KeyboardLayouts.spaceLabel(listOf("EN", "IT")))
        assertEquals("EN · Incognito", KeyboardLayouts.spaceLabel(listOf("EN"), "Incognito"))
    }
}
