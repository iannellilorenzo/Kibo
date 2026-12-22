package com.iannox.kibo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsQueryTest {

    private fun finds(query: String, text: String) = SettingsQuery(query).matches(text)

    @Test
    fun `finds a row by the start of a word, in any case`() {
        assertTrue(finds("VIBR", "Vibration strength"))
        assertTrue(finds("stren", "Vibration strength"))
    }

    @Test
    fun `needs every word of the query, in any order`() {
        assertTrue(finds("strength  vibration", "Vibration strength"))
        assertFalse(finds("vibration color", "Vibration strength"))
    }

    @Test
    fun `finds words past punctuation and accents`() {
        assertTrue(finds("geometry", "Layout/Geometry"))
        assertTrue(finds("velocita", "Velocità (backspace)"))
    }

    @Test
    fun `does not take letters scattered over a word for a match`() {
        assertFalse(finds("vtn", "Vibration strength"))
        assertFalse(finds("undo", "Vibration strength"))
    }
}
