package com.iannox.kibo.writing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TextScanTest {
    @Test
    fun wordBackStepsOverTheLastWordAndTheSpacesAfterIt() {
        assertEquals(4, TextScan.wordBack("ciao come"))
        assertEquals(4, TextScan.wordBack("ciao va  "))
        assertEquals(10, TextScan.wordBack("snake_case"))
    }

    @Test
    fun aPunctuationRunIsAWordOfItsOwn() {
        assertEquals(2, TextScan.wordBack("ciao!!"))
        assertEquals(2, TextScan.wordForward("!!ciao"))
    }

    @Test
    fun wordForwardStepsOverTheSpacesBeforeTheNextWord() {
        assertEquals(5, TextScan.wordForward(" ciao mondo"))
        assertEquals(0, TextScan.wordForward(""))
    }

    @Test
    fun linesEndAtNewlines() {
        assertEquals(3, TextScan.lineBack("uno\ndue"))
        assertEquals(3, TextScan.lineBack("due"))
        assertEquals(3, TextScan.lineForward("tre\nquattro"))
        assertEquals(0, TextScan.lineForward("\nquattro"))
    }

    @Test
    fun wordAroundCountsTheWordCharsOnEachSide() {
        assertEquals(2 to 2, TextScan.wordAround("di ci", "ao a"))
        assertEquals(0 to 0, TextScan.wordAround("ciao ", " mondo"))
    }

    @Test
    fun aSelectionShrinksBackToItsAnchorAWordAtATime() {
        // "aa bbbbb| cc" selecting from after "aa ": moving left reads through "bbbbb", not "aa ".
        val back = TextScan.besideFocus("aa ", "bbbbb", focusAtEnd = true, forward = false)
        assertEquals(5, TextScan.wordBack(back))
        // Selected leftward from "|aa bbbbb": moving right reads through the selection first.
        val forward = TextScan.besideFocus(" cc", "aa bbbbb", focusAtEnd = false, forward = true)
        assertEquals(2, TextScan.wordForward(forward))
    }

    @Test
    fun withoutASelectionTheTextBesideTheCursorIsRead() {
        assertEquals("aa ", TextScan.besideFocus("aa ", "", focusAtEnd = true, forward = false))
        assertEquals(" cc", TextScan.besideFocus(" cc", "", focusAtEnd = true, forward = true))
    }

    @Test
    fun aCharacterForwardTakesAWholeEmoji() {
        assertEquals(1, TextScan.characterForward("abc"))
        assertEquals(2, TextScan.characterForward("\uD83D\uDE42a"))
        assertEquals(0, TextScan.characterForward(""))
    }

    @Test
    fun thePreviousWordEndsWithItsSentence() {
        assertEquals("dell'acqua", TextScan.previousWord("Bevo Dell'Acqua fre", skip = 3))
        assertEquals("dell'acqua", TextScan.previousWord("Bevo dell\u2019acqua fre", skip = 3))
        assertEquals("", TextScan.previousWord("Fatto. Or", skip = 2))
        assertEquals("", TextScan.previousWord("Fatto\nOr", skip = 2))
        assertEquals("", TextScan.previousWord("Or", skip = 2))
        assertEquals("a quote is no part of the word", "ciao", TextScan.previousWord("'ciao a", skip = 1))
    }

    @Test
    fun aCapitalIsTheKeyboardsOnlyAtASentenceStart() {
        val starts = listOf(
            "Ma", "Fatto. Ma", "Fatto\nMa", "Fatto! \"Ma", "(Ma", "'Ma", "(Fatto.) Ma", "\u201CFatto.\u201D Ma"
        )
        for (start in starts) {
            assertEquals(start, "", TextScan.wordContext(start, skip = 2))
        }
        for (within in listOf("Ciao, Ma", "Nota: Ma", "3 Ma", "Ciao (Ma", "Ciao (bello) Ma", "Lui e lei \u2014 Ma")) {
            assertNotEquals(within, "", TextScan.wordContext(within, skip = 2))
        }
        assertEquals("con", TextScan.wordContext("Vado con Ma", skip = 2))
    }

    @Test
    fun aCharacterBackTakesAWholeEmoji() {
        assertEquals(1, TextScan.characterBack("abc"))
        assertEquals(2, TextScan.characterBack("a\uD83D\uDE42"))
        assertEquals(0, TextScan.characterBack(""))
    }

    @Test
    fun theWordAtTheEndHoldsItsApostrophesButNoOpeningQuote() {
        assertEquals("l'ho", TextScan.wordAtEnd("io l'ho"))
        assertEquals("perche'", TextScan.wordAtEnd("perche'"))
        assertEquals("ciao", TextScan.wordAtEnd("dice 'ciao"))
        assertEquals("", TextScan.wordAtEnd("ciao "))
    }
}
