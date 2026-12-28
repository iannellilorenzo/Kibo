package com.iannox.kibo.settings

import java.util.Locale
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsQueryTest {

    private fun finds(query: String, text: String) = SettingsQuery(query).matches(text)

    @Test
    fun aRowIsFoundByTheStartOfAWordInAnyCase() {
        assertTrue(finds("VIBR", "Vibration strength"))
        assertTrue(finds("stren", "Vibration strength"))
    }

    @Test
    fun everyWordOfTheQueryMustMatchInAnyOrder() {
        assertTrue(finds("strength  vibration", "Vibration strength"))
        assertFalse(finds("vibration color", "Vibration strength"))
    }

    @Test
    fun punctuationAndAccentsDoNotHideAWord() {
        assertTrue(finds("geometry", "Layout/Geometry"))
        assertTrue(finds("velocita", "Velocità (backspace)"))
    }

    @Test
    fun lettersScatteredOverAWordAreNoMatch() {
        assertFalse(finds("vtn", "Vibration strength"))
        assertFalse(finds("undo", "Vibration strength"))
    }

    @Test
    fun aLanguageShownAsACodeIsFoundByItsNames() {
        val button = withLanguageNames("DE", Locale.ITALIAN)
        assertTrue(finds("deutsch", button))
        assertTrue(finds("tedesco", button))
        assertTrue(finds("de", button))
        assertFalse(finds("tedesco", withLanguageNames("Vibration", Locale.ITALIAN)))
    }
}
