package com.iannox.kibo.writing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCorrectionsTest {
    private val shown = mutableListOf<AutoCorrections.Record?>()
    private val corrections = AutoCorrections { shown += it }

    /** "teh" typed and corrected to "the" at [start], with the editor's echo of that edit. */
    private fun corrected(field: FakeTextField, start: Int, separator: String = " ") {
        corrections.add("teh", "the", "", separator, start)
        val cursor = start + 3 + separator.length
        assertTrue(corrections.onSelectionChanged(field, start + 3, start + 3, cursor, cursor))
    }

    private fun moveCursor(field: FakeTextField, from: Int, to: Int): Boolean {
        field.setSelection(to, to)
        return corrections.onSelectionChanged(field, from, from, to, to)
    }

    @Test
    fun backspaceRightAfterACorrectionPutsTheTypedWordBack() {
        val field = FakeTextField("the |")
        corrected(field, 0)
        assertEquals("teh", corrections.revertLast(field, keepSeparator = false)?.original)
        assertEquals("teh|", field.toString())
    }

    @Test
    fun textTypedAfterPunctuationKeepsTheSeparator() {
        val field = FakeTextField("the.|")
        corrected(field, 0, separator = ".")
        assertEquals(".", corrections.last?.separator)
        corrections.revertLast(field, keepSeparator = true)
        assertEquals("teh.|", field.toString())
    }

    @Test
    fun onlyTheCorrectionJustBeforeTheCursorCanBeReverted() {
        val field = FakeTextField("the |")
        corrected(field, 0)
        field.commitText("a", 1)
        corrections.onSelectionChanged(field, 4, 4, 5, 5)
        assertNull(corrections.revertLast(field, keepSeparator = false))
        assertEquals("the a|", field.toString())
    }

    @Test
    fun theCursorLandingOnACorrectionOffersTheOriginal() {
        val field = FakeTextField("the cat|")
        corrected(field, 0)
        assertFalse(moveCursor(field, 7, 2))
        assertEquals("teh", corrections.active?.original)
        assertSame(corrections.active, shown.last())

        assertTrue(moveCursor(field, 2, 6))
        assertNull(corrections.active)
        assertNull(shown.last())
    }

    @Test
    fun aCorrectionMovesWithTheTextTypedBeforeIt() {
        val field = FakeTextField("ok the |")
        corrected(field, 3)
        assertTrue(moveCursor(field, 7, 0))
        field.commitText("a", 1)
        corrections.onSelectionChanged(field, 0, 0, 1, 1)
        assertFalse(moveCursor(field, 1, 7))
        assertEquals(4, corrections.active?.start)
    }

    @Test
    fun aJumpFromBeforeACorrectionLeavesItWhereItIs() {
        val field = FakeTextField("ok the |")
        corrected(field, 3)
        assertTrue(moveCursor(field, 7, 0))
        assertFalse(moveCursor(field, 0, 5))
        assertEquals(3, corrections.active?.start)
    }

    @Test
    fun movingThroughACorrectedWordKeepsOfferingIt() {
        val field = FakeTextField("the cat|")
        corrected(field, 0)
        moveCursor(field, 7, 2)
        assertFalse(moveCursor(field, 2, 1))
        assertEquals("teh", corrections.active?.original)
    }

    @Test
    fun aWordEditedSinceItsCorrectionIsNoLongerOffered() {
        val field = FakeTextField("thxe |")
        corrections.add("teh", "the", "", " ", 0)
        corrections.onSelectionChanged(field, 3, 3, 5, 5)
        assertTrue(moveCursor(field, 5, 1))
        assertNull(corrections.active)
    }

    @Test
    fun theOriginalGoesBackWithASoftSpaceBeforeTheNextWord() {
        val field = FakeTextField("the cat|")
        corrected(field, 0)
        moveCursor(field, 7, 2)
        assertEquals(true, corrections.replaceActive(field, "teh", editorCursor = null))
        assertEquals("teh |cat", field.toString())
        assertNull(corrections.active)
        assertTrue(moveCursor(field, 4, 1))
    }

    @Test
    fun theOriginalGoesBackWithoutASpaceBeforePunctuation() {
        val field = FakeTextField("the, ok|")
        corrections.add("teh", "the", "", ",", 0)
        corrections.onSelectionChanged(field, 3, 3, 4, 4)
        moveCursor(field, 7, 3)
        assertEquals(false, corrections.replaceActive(field, "teh", editorCursor = null))
        assertEquals("teh|, ok", field.toString())
    }

    @Test
    fun nothingIsReplacedOnceTheCursorHasLeftTheCorrection() {
        val field = FakeTextField("the cat|")
        corrected(field, 0)
        moveCursor(field, 7, 2)
        assertNull(corrections.replaceActive(field, "teh", editorCursor = 6))
        assertEquals("th|e cat", field.toString())
    }

    @Test
    fun nothingIsReplacedInAWordJustTypedInto() {
        val field = FakeTextField("the cat|")
        corrected(field, 0)
        moveCursor(field, 7, 1)
        field.commitText("x", 1)
        assertNull(corrections.replaceActive(field, "teh", editorCursor = 2))
        assertEquals("tx|he cat", field.toString())
    }

    @Test
    fun aDismissedCorrectionIsNotOfferedAgain() {
        val field = FakeTextField("the cat|")
        corrected(field, 0)
        moveCursor(field, 7, 2)
        corrections.turnDown()
        assertNull(shown.last())
        moveCursor(field, 2, 6)
        assertTrue(moveCursor(field, 6, 2))
    }

    @Test
    fun correctionsAfterANewOneMoveWithIt() {
        val field = FakeTextField("ok the |")
        corrected(field, 3)
        moveCursor(field, 7, 0)
        // "teh" typed at the start, then corrected.
        for (i in 0..2) {
            field.commitText("teh"[i].toString(), 1)
            corrections.onSelectionChanged(field, i, i, i + 1, i + 1)
        }
        field.deleteSurroundingText(3, 0)
        field.commitText("the ", 1)
        corrected(field, 0)
        assertFalse(moveCursor(field, 4, 9))
        assertEquals(7, corrections.active?.start)
    }

    @Test
    fun aTapRightAfterACorrectionIsNotTakenForItsEcho() {
        val field = FakeTextField("the |")
        corrections.add("teh", "the", "", " ", 0)
        assertFalse(moveCursor(field, 3, 1))
        assertEquals("teh", corrections.active?.original)
    }

    @Test
    fun aCorrectionDeletedWithItsTextIsForgotten() {
        val field = FakeTextField("ok the |")
        corrected(field, 3)
        field.deleteSurroundingText(7, 0)
        corrections.onSelectionChanged(field, 7, 7, 0, 0)
        "ok the".forEachIndexed { i, c ->
            field.commitText(c.toString(), 1)
            corrections.onSelectionChanged(field, i, i, i + 1, i + 1, typed = true)
        }
        assertNull(corrections.active)
    }

    @Test
    fun aFieldOpenedAgainOffersWhatIsStillThere() {
        val field = FakeTextField("the cat|")
        corrected(field, 0)
        field.setSelection(1, 1)
        corrections.reopen(field, 1)
        assertEquals("teh", corrections.active?.original)

        corrections.leave()
        corrections.reopen(FakeTextField("|"), 0)
        corrections.reopen(FakeTextField("t|he"), 1)
        assertNull("another text by now", corrections.active)
    }

    @Test
    fun aCorrectionNoLongerFollowedIsFoundInTheText() {
        val marked = AutoCorrections.Record("teh", "the", "", "", 0, 3)
        val found = AutoCorrections({ _, at -> marked.takeIf { at in 0..3 } }) { shown += it }
        val field = FakeTextField("the cat|")
        assertTrue("a key took the cursor there", found.onSelectionChanged(field, 4, 4, 3, 3, typed = true))
        field.setSelection(1, 1)
        assertFalse(found.onSelectionChanged(field, 7, 7, 1, 1))
        assertSame(marked, shown.last())
        found.turnDown()
        field.setSelection(6, 6)
        found.onSelectionChanged(field, 1, 1, 6, 6)
        field.setSelection(2, 2)
        assertTrue("turned down, though still marked", found.onSelectionChanged(field, 6, 6, 2, 2))
    }

    @Test
    fun onlyASpellingChangeIsACorrection() {
        assertTrue(AutoCorrections.changes("cjao", "ciao"))
        assertFalse(AutoCorrections.changes("Ciao", "ciao"))
        assertTrue(AutoCorrections.changes("i'm", "I'm"))
        assertFalse(AutoCorrections.changes("I'm", "I'm"))
        assertFalse(AutoCorrections.changes("l\u2019ho", "l'ho"))
        assertFalse(AutoCorrections.changes("cjao", null))
    }

    @Test
    fun aFinalApostropheIsOnlyCorrectedIntoTheAccentItStandsFor() {
        assertTrue(AutoCorrections.changes("perche'", "perché"))
        assertTrue(AutoCorrections.changes("E'", "È"))
        assertFalse(AutoCorrections.changes("po'", "po"))
        assertFalse(AutoCorrections.changes("dell'", "dello"))
        assertFalse(AutoCorrections.changes("quell'", "quella"))
    }

    @Test
    fun whatReplacesAnUndoneCorrectionTellsWhetherItWasWrong() {
        val casa = AutoCorrections.Record("casq", "casa", "", " ", 0, 4)
        assertTrue(casa.wasWrong("casq"))
        assertTrue(casa.wasWrong("Cash"))
        assertFalse("the undo was the slip", casa.wasWrong("Casa"))
        assertFalse("another word was started", casa.wasWrong("treno"))
        assertFalse(casa.wasWrong(""))
    }
}
