package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection
import com.iannox.kibo.KrustBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextCaseTest {

    private fun cases(text: String, presses: Int) = generateSequence(text, TextCase::next).drop(1).take(presses).toList()

    @Test
    fun threePressesGoAround() {
        assertEquals(listOf("Ciao", "CIAO", "ciao"), cases("ciao", 3))
        assertEquals(listOf("Città Di Mare", "CITTÀ DI MARE", "città di mare"), cases("città di mare", 3))
        assertEquals(listOf("I", "i"), cases("i", 2))
    }

    @Test
    fun mixedCaseStartsFromLowercase() = assertEquals(listOf("ciao marco", "Ciao Marco"), cases("ciao Marco", 2))

    @Test
    fun anApostropheStartsNoWord() {
        assertEquals("L'ho Detto", TextCase.next("l'ho detto"))
        assertEquals("Don’t", TextCase.next("don’t"))
        assertEquals("'Ciao'", TextCase.next("'ciao'"))
    }

    @Test
    fun theLengthNeverChanges() = assertEquals(listOf("Straße", "STRAßE", "straße"), cases("straße", 3))

    @Test
    fun textWithoutLettersIsLeftAlone() {
        assertNull(TextCase.next(""))
        assertNull(TextCase.next("12:30 🍕"))
    }

    @Test
    fun shiftPutsAWordInItsOwnCaseAndTakesItBack() {
        fun cases(word: String) = listOf(KrustBridge.SHIFT_ONCE, KrustBridge.SHIFT_CAPS, KrustBridge.SHIFT_OFF)
            .map { TextCase.forShift(word, it) }
        assertEquals(listOf("Ciao", "CIAO", null), cases("ciao"))
        assertEquals(listOf("ciao", "CIAO", "ciao"), cases("Ciao"))
        assertEquals(listOf("Ciao", "ciao", "ciao"), cases("CIAO"))
        assertEquals(listOf("Ciao", "CIAO", "ciao"), cases("cIAO"))
        assertEquals(listOf("L'ho", "L'HO", null), cases("l'ho"))
        assertEquals(listOf("A", "A", null), cases("a"))
        assertEquals(listOf(null, null, null), cases(""))
    }

    @Test
    fun theSelectionStaysOnTheText() {
        val text = FakeTextField("dico [ciao a te] ora").apply { extracts = true }
        val editor = CursorEditor {}
        assertTrue(editor.changeCase(text))
        assertEquals("dico [Ciao A Te] ora", text.toString())
        assertTrue(editor.changeCase(text))
        assertEquals("dico [CIAO A TE] ora", text.toString())
    }

    @Test
    fun withNothingSelectedNothingHappens() {
        val text = FakeTextField("ciao|").apply { extracts = true }
        assertFalse(CursorEditor {}.changeCase(text))
        assertEquals("ciao|", text.toString())
    }

    /** [RecordingInputConnection] as far as the case needs it: Android's own wrapper does nothing here. */
    private class Recording(private val text: FakeTextField, private val history: EditHistory) : InputConnection by text {
        override fun beginBatchEdit() = true.also { history.beginBatch(text) }
        override fun endBatchEdit() = true.also { history.endBatch() }
        override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
            history.onCommit(this.text, text, newCursorPosition)
            return this.text.commitText(text, newCursorPosition)
        }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            history.onDelete(text, beforeLength, afterLength)
            return text.deleteSurroundingText(beforeLength, afterLength)
        }
        override fun setSelection(start: Int, end: Int): Boolean {
            history.onSetSelection(start, end)
            return text.setSelection(start, end)
        }
    }

    @Test
    fun undoGivesTheOldCaseBack() {
        val text = FakeTextField("[iPhone di Marco]").apply { extracts = true }
        val history = EditHistory().apply { reset(0, 15) }
        val recording = Recording(text, history)
        CursorEditor {}.changeCase(recording)
        CursorEditor {}.changeCase(recording)
        assertEquals("[Iphone Di Marco]", text.toString())
        assertTrue(history.undo(recording))
        assertEquals("iphone di marco|", text.toString())
        assertTrue(history.undo(recording))
        assertEquals("iPhone di Marco|", text.toString())
        assertTrue(history.redo(recording))
        assertEquals("iphone di marco|", text.toString())
    }
}
