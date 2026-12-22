package com.iannox.kibo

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
}
