package com.iannox.kibo

import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CursorEditorTest {
    private var followed: TextSelection? = null
    private val editor = CursorEditor({ followed }) {}
    private val long = "ab ".repeat(1000)

    /** Hands over only the text from [from] on, as editors do with a long one. */
    private class Part(private val field: FakeTextField, private val from: Int) : InputConnection by field {
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText =
            field.getExtractedText(request, flags)!!.apply {
                text = text.substring(from)
                startOffset = from
                selectionStart -= from
                selectionEnd -= from
            }
    }

    @Test
    fun aShortFieldThatDoesNotTellItsCursorIsReadFromItsStart() {
        followed = TextSelection(0, 0)
        val field = FakeTextField("one two|")
        assertTrue(editor.moveBy(field, -1))
        assertEquals("one tw|o", field.toString())
        assertTrue(editor.moveByWord(field, forward = false))
        assertEquals("one |two", field.toString())
    }

    @Test
    fun farIntoALongTextTheCursorIsWhereItWasFollowedTo() {
        followed = TextSelection(3000, 3000)
        val field = FakeTextField("$long|")
        assertTrue(editor.moveBy(field, -1))
        assertEquals("${long.dropLast(1)}| ", field.toString())
        followed = TextSelection(2999, 2999)
        assertTrue(editor.selectWord(field))
        assertEquals("${long.dropLast(3)}[ab] ", field.toString())
    }

    @Test
    fun withNoTellingWhereTheCursorIsItStaysThere() {
        val field = FakeTextField("$long|")
        assertFalse(editor.moveBy(field, -1))
        assertFalse(editor.moveByWord(field, forward = false))
        assertFalse(editor.selectWord(field))
        assertEquals("$long|", field.toString())
    }

    @Test
    fun aPartOfTheTextCountsFromWhereItStarts() {
        val field = FakeTextField("one two three|").apply { extracts = true }
        val part = Part(field, from = 8)
        assertTrue(editor.moveByWord(part, forward = false))
        assertEquals("one two |three", field.toString())
        assertTrue("past where the part starts", editor.moveBy(part, -1))
        assertEquals("one two| three", field.toString())
    }

    @Test
    fun aLongParagraphIsCrossedWhole() {
        val field = FakeTextField("first\n$long|\nlast").apply { extracts = true }
        assertTrue(editor.moveToLineEdge(field, toEnd = false))
        assertEquals("first\n|$long\nlast", field.toString())
        assertTrue(editor.moveToLineEdge(field, toEnd = true))
        assertEquals("first\n$long|\nlast", field.toString())
        assertFalse("already there", editor.moveToLineEdge(field, toEnd = true))
    }

    @Test
    fun aPartlySelectedWordIsSelectedWhole() {
        val field = FakeTextField("say he[ll]o now")
        assertTrue(editor.selectWord(field))
        assertEquals("say [hello] now", field.toString())
    }

    @Test
    fun selectingDragsTheEndAwayFromWhereItStarted() {
        val field = FakeTextField("one two|").apply { extracts = true }
        editor.toggleSelecting(field)
        editor.moveBy(field, -2)
        assertEquals("one t[wo]", field.toString())
        editor.moveBy(field, 1)
        assertEquals("one tw[o]", field.toString())
        editor.toggleSelecting(field)
        assertEquals("one two|", field.toString())
    }

    @Test
    fun decoratedTextStaysSelectedAndTheSelectionGoesOn() {
        val field = FakeTextField("one two|").apply { extracts = true }
        editor.toggleSelecting(field)
        editor.moveByWord(field, forward = false)
        assertTrue(editor.decorate(field, FancyText.Style.BOLD))
        assertEquals("one [𝘁𝘄𝗼]", field.toString())
        editor.moveByWord(field, forward = false)
        assertEquals("[one 𝘁𝘄𝗼]", field.toString())
    }

    @Test
    fun aSelectionGoesOnFromTheMarksPutAroundIt() {
        val field = FakeTextField("one two|").apply { extracts = true }
        val marks = TextFormat.Marks("*", "_", "~")
        editor.toggleSelecting(field)
        editor.moveByWord(field, forward = false)
        assertTrue(editor.format(field, marks, TextFormat.Style.BOLD))
        val bold = field.toString()
        editor.moveByWord(field, forward = false)
        assertEquals("$bold then a word left", "[one *two*]", field.toString())
    }
}
