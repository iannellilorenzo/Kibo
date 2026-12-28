package com.iannox.kibo.writing

import com.iannox.kibo.KiboPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AutoPairsTest {
    private val pairs = AutoPairs()
    private val all = KiboPrefs.AUTO_PAIRS

    /** Types [chars] the way the service does: past a closer, else as a new pair, else alone. */
    private fun FakeTextField.type(chars: String, enabled: List<String> = all): FakeTextField {
        for (c in chars) {
            val text = c.toString()
            if (pairs.stepOver(this, text) || !pairs.open(this, text, enabled)) commitText(text, 1)
            pairs.onSelectionChanged(this)
        }
        return this
    }

    private fun FakeTextField.backspace(): FakeTextField {
        if (!pairs.deletePair(this)) deleteSurroundingText(1, 0)
        pairs.onSelectionChanged(this)
        return this
    }

    @Test
    fun aBracketClosesAndItsCloserStepsOut() {
        assertEquals("(|)", FakeTextField().type("(").toString())
        assertEquals("(ciao)|", FakeTextField().type("(ciao)").toString())
    }

    @Test
    fun aSecondQuoteStepsOutOfThePairInsteadOfOpeningAnother() {
        assertEquals("\"|\"", FakeTextField().type("\"").toString())
        assertEquals("\"\"|", FakeTextField().type("\"\"").toString())
        assertEquals("\"ciao\"|", FakeTextField().type("\"ciao\"").toString())
        assertEquals("``|", FakeTextField().type("``").toString())
    }

    @Test
    fun nestedPairsCloseInnermostFirst() {
        assertEquals("([x])|", FakeTextField().type("([x])").toString())
    }

    @Test
    fun backspaceRightAfterTheOpenerTakesBoth() {
        assertEquals("ciao |", FakeTextField("ciao |").type("(").backspace().toString())
        assertEquals("|", FakeTextField().type("\"").backspace().toString())
    }

    @Test
    fun backspaceOnAnOpenerTheUserClosedThemselvesTakesOnlyIt() {
        assertEquals("|)", FakeTextField("(|)").backspace().toString())
    }

    @Test
    fun nothingOpensRightBeforeAWord() {
        assertEquals("(|ciao", FakeTextField("|ciao").type("(").toString())
    }

    @Test
    fun aQuoteRightAfterAWordClosesRatherThanOpens() {
        assertEquals("ciao\"|", FakeTextField("ciao|").type("\"").toString())
    }

    @Test
    fun anOpenerWrapsTheSelection() {
        assertEquals("di (ciao)| a", FakeTextField("di [ciao] a").type("(").toString())
    }

    @Test
    fun aCloserTheUserTypedIsNotSteppedOver() {
        assertEquals("(x)|)", FakeTextField("(x|)").type(")").toString())
    }

    @Test
    fun movingTheCursorAwayForgetsTheCloser() {
        val field = FakeTextField().type("(ab")
        field.setSelection(1, 1)
        pairs.onSelectionChanged(field)
        field.setSelection(3, 3)
        assertFalse(pairs.stepOver(field, ")"))
    }

    @Test
    fun aDisabledPairTypesAlone() {
        assertEquals("\"|", FakeTextField().type("\"", enabled = listOf("()")).toString())
    }
}
