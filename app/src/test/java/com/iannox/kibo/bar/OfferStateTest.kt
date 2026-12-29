package com.iannox.kibo.bar

import android.view.View
import com.iannox.kibo.FakeContext
import com.iannox.kibo.clipboard.ClipFolder
import com.iannox.kibo.clipboard.ClipFolders
import com.iannox.kibo.clipboard.ClipOffer
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.ClipboardSettings
import com.iannox.kibo.writing.FancyText
import com.iannox.kibo.writing.TextFormat
import com.iannox.kibo.writing.TextLines
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfferStateTest {
    private val context = FakeContext(File("build/tmp/offers"))
    private val state = OfferState(context)
    private val login = View(context)
    private fun copied(text: String) = ClipOffer.Copied(text, System.currentTimeMillis())

    @Test
    fun wordsTakeOverFromAnotherAppsOffersOnceThereAreAny() {
        state.setInline(listOf(login))
        assertTrue(state.replaceWords(hasWords = true))
        state.passOn()
        assertFalse(state.replaceWords(hasWords = true))
        assertTrue("nothing better to show", state.replaceWords(hasWords = false))
        state.setInline(listOf(login))
        assertTrue("offered anew", state.replaceWords(hasWords = true))
    }

    @Test
    fun aCopiedTextWrittenPastWaitsForTheNextField() {
        assertTrue(state.setCopied(copied("some words")))
        assertEquals(listOf(BarOffer.Copied("some words")), state.all())
        assertTrue(state.passOn())
        assertFalse(state.hasAny)
        assertFalse("nothing left to take away", state.passOn())
        assertTrue(state.startField())
        assertTrue(state.hasAny)
        assertFalse(state.startField())
    }

    @Test
    fun aHeldCopiedTextAsksWhereToPinIt() {
        val folder = ClipFolders.save(context, ClipFolder(ClipFolders.NONE, "work", 0))
        state.setCopied(copied("some words"))
        state.hold("some words")
        val asked = listOf(BarOffer.PinNot, BarOffer.Pin("some words"), BarOffer.PinIn(folder, "some words"), BarOffer.PinInNew("some words"))
        assertEquals(asked, state.all())
        ClipboardHistory.keep(context, "some words", folder.id)
        assertEquals("not where it is already", listOf(asked.first(), asked.last()), state.all())
        assertTrue(state.startField())
        assertEquals(listOf(BarOffer.Copied("some words")), state.all())
        state.hold("some words")
        assertTrue("written on without an answer", state.passOn())
        assertFalse(state.hasAny)
    }

    @Test
    fun whereToPinTheSelectionIsAskedOnlyWhileItLasts() {
        state.setForSelection(marks = false, letters = false, emptyList(), pins = true)
        assertEquals(listOf(BarOffer.PinSelected), state.all())
        state.hold("some words")
        assertTrue(BarOffer.Pin("some words") in state.all())
        assertTrue("other words are", state.setForSelection(marks = false, letters = false, emptyList(), pins = true))
        assertEquals(listOf(BarOffer.PinSelected), state.all())
        state.hold("other words")
        assertTrue(state.setForSelection(marks = false, letters = false, emptyList(), pins = false))
        assertFalse(state.hasAny)
    }

    @Test
    fun whatItWasLikelyCopiedForComesBeforeAllOfIt() {
        val text = "Scrivi a mario@example.com"
        state.setCopied(copied(text))
        assertEquals(listOf(BarOffer.Copied("mario@example.com"), BarOffer.Copied(text)), state.all())
        ClipboardSettings.CLIPBOARD_PIECES.set(context, false)
        state.setCopied(copied(text))
        assertEquals(listOf(BarOffer.Copied(text)), state.all())
    }

    @Test
    fun aLostTextGoesAwayForGoodOnceSomethingIsWritten() {
        assertTrue(state.setLost("draft"))
        assertFalse(state.setLost("draft"))
        assertEquals(listOf(BarOffer.Lost("draft")), state.all())
        state.passOn()
        state.startField()
        assertFalse(state.hasAny)
    }

    @Test
    fun theManyLettersComeAfterWhatIsToBePasted() {
        val lines = listOf(TextLines.Action.entries.first())
        assertTrue(state.setForSelection(marks = true, letters = true, lines, pins = true))
        assertFalse(state.setForSelection(marks = true, letters = true, lines, pins = true))
        state.setCopied(copied("some words"))
        assertEquals(
            TextFormat.Style.entries.map(BarOffer::Mark) + lines.map(BarOffer::Lines) + BarOffer.Copied("some words") + BarOffer.PinSelected +
                FancyText.Style.entries.map(BarOffer::Letters),
            state.all()
        )
    }
}
