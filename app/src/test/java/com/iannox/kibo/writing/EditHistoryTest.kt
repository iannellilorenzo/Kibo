package com.iannox.kibo.writing

import android.os.Bundle
import android.os.Handler
import android.view.KeyEvent
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditHistoryTest {

    /** A text field that reports every edit to the history first, as RecordingInputConnection does. */
    private class FakeEditor(val history: EditHistory) : InputConnection {
        val text = StringBuilder()
        var cursor = 0
        private var depth = 0
        var reports = true

        init {
            history.reset(0, 0)
        }

        private fun changed() {
            if (depth == 0 && reports) history.onSelectionUpdate(cursor, cursor)
        }

        fun type(chars: String) = chars.forEach { commitText(it.toString(), 1) }

        fun pasteByApp(pasted: String, told: Boolean) {
            if (told) history.expectPaste(pasted)
            history.onPaste(this)
            text.insert(cursor, pasted)
            cursor += pasted.length
            changed()
        }

        override fun beginBatchEdit(): Boolean {
            history.beginBatch(this)
            depth++
            return true
        }

        override fun endBatchEdit(): Boolean {
            depth--
            history.endBatch()
            changed()
            return true
        }

        override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
            history.onCommit(this, text, newCursorPosition)
            this.text.insert(cursor, text)
            cursor += text.length
            changed()
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            history.onDelete(this, beforeLength, afterLength)
            val from = (cursor - beforeLength).coerceAtLeast(0)
            text.delete(from, cursor)
            cursor = from
            changed()
            return true
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = text.substring((cursor - n).coerceAtLeast(0), cursor)
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = text.substring(cursor, (cursor + n).coerceAtMost(text.length))
        override fun getSelectedText(flags: Int): CharSequence = ""
        override fun getCursorCapsMode(reqModes: Int) = 0
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? = null
        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) = false
        override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = false
        override fun setComposingRegion(start: Int, end: Int) = false
        override fun finishComposingText() = true
        override fun commitCompletion(text: CompletionInfo?) = false
        override fun commitCorrection(correctionInfo: CorrectionInfo?) = false
        override fun setSelection(start: Int, end: Int) = false
        override fun performEditorAction(editorAction: Int) = false
        override fun performContextMenuAction(id: Int) = false
        override fun sendKeyEvent(event: KeyEvent?) = false
        override fun clearMetaKeyStates(states: Int) = false
        override fun reportFullscreenMode(enabled: Boolean) = false
        override fun performPrivateCommand(action: String?, data: Bundle?) = false
        override fun requestCursorUpdates(cursorUpdateMode: Int) = false
        override fun getHandler(): Handler? = null
        override fun closeConnection() = Unit
        override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?) = false
    }

    private fun editor() = FakeEditor(EditHistory())

    @Test
    fun undoTakesBackOneWordAtATimeAndRedoPutsItBack() {
        val ed = editor()
        ed.type("ciao come")
        assertTrue(ed.history.undo(ed))
        assertEquals("ciao ", ed.text.toString())
        assertTrue(ed.history.undo(ed))
        assertEquals("", ed.text.toString())
        assertFalse(ed.history.undo(ed))
        assertTrue(ed.history.redo(ed))
        assertEquals("ciao ", ed.text.toString())
    }

    private fun FakeEditor.goTo(step: EditHistory.Step?) {
        while (history.moveTowards(this, step)) Unit
    }

    @Test
    fun theTextGoesBackToAnyStepAndOnAgain() {
        val ed = editor()
        ed.type("uno due tre")
        val (one, two, three) = ed.history.steps.done
        assertEquals(listOf("uno ", "due ", "tre"), listOf(one, two, three).map { it.inserted })
        ed.goTo(one)
        assertEquals("uno ", ed.text.toString())
        assertEquals("the next one to redo is last", listOf(three, two), ed.history.steps.undone)
        ed.goTo(three)
        assertEquals("uno due tre", ed.text.toString())
        ed.goTo(null)
        assertEquals("", ed.text.toString())
        ed.goTo(two)
        assertEquals("uno due ", ed.text.toString())
    }

    @Test
    fun aStepThatIsGoneLeadsNowhere() {
        val ed = editor()
        ed.type("uno due")
        val last = ed.history.steps.done.last()
        ed.history.undo(ed)
        ed.type("tre")
        ed.goTo(last)
        assertEquals("uno tre", ed.text.toString())
    }

    @Test
    fun manyStepsAreTakenBeforeTheAppReportsAny() {
        val ed = editor()
        ed.type("a ".repeat(60))
        val first = ed.history.steps.done.first()
        ed.reports = false
        ed.goTo(first)
        ed.reports = true
        ed.type("b")
        assertEquals("a b", ed.text.toString())
        assertTrue(ed.history.undo(ed))
        assertTrue("those before are still known", ed.history.undo(ed))
        assertEquals("", ed.text.toString())
    }

    @Test
    fun aPasteIsUndoneByItself() {
        val ed = editor()
        ed.type("ciao")
        ed.pasteByApp("ciao", told = true)
        assertTrue(ed.history.undo(ed))
        assertEquals("ciao", ed.text.toString())
        assertTrue(ed.history.undo(ed))
        assertEquals("", ed.text.toString())
    }

    @Test
    fun aPasteNobodyToldOfOrDifferentIsLeftToTheApp() {
        val ed = editor()
        ed.type("ciao")
        ed.pasteByApp(" a", told = false)
        assertFalse(ed.history.undo(ed))
        ed.type("ciao")
        ed.history.expectPaste("a\nb")
        ed.pasteByApp("a b", told = false)
        assertFalse(ed.history.undo(ed))
        assertEquals("ciao aciaoa b", ed.text.toString())
    }

    @Test
    fun undoingACorrectionBringsBackWhatWasTyped() {
        val ed = editor()
        ed.type("cjao")
        ed.beginBatchEdit()
        ed.deleteSurroundingText(4, 0)
        ed.commitText("ciao", 1)
        ed.commitText(" ", 1)
        ed.endBatchEdit()
        assertTrue(ed.history.undo(ed))
        assertEquals("cjao", ed.text.toString())
        assertTrue(ed.history.undo(ed))
        assertEquals("", ed.text.toString())
    }

    @Test
    fun backspaceWhileTypingStaysInTheWord() {
        val ed = editor()
        ed.type("ciaox")
        ed.deleteSurroundingText(1, 0)
        ed.type(" ")
        assertTrue(ed.history.undo(ed))
        assertEquals("", ed.text.toString())
    }

    @Test
    fun theDeleteKeyCanBeUndone() {
        val ed = editor()
        ed.type("ciao")
        ed.cursor = 1
        ed.history.onSelectionUpdate(1, 1)
        ed.history.onForwardDelete(ed)
        ed.text.delete(1, 2)
        assertTrue(ed.history.undo(ed))
        assertEquals("ciao", ed.text.toString())
    }

    @Test
    fun deletingAtTheEndOfTheTextIsNoStep() {
        val ed = editor()
        ed.type("ciao")
        ed.history.onForwardDelete(ed)
        assertTrue(ed.history.undo(ed))
        assertEquals("", ed.text.toString())
    }

    @Test
    fun aChangeTheHistoryCannotExplainClearsIt() {
        val ed = editor()
        ed.type("ciao")
        // The app rewrote its text: the cursor lands where no edit here leads.
        ed.text.insert(0, "Re: ")
        ed.cursor += 4
        ed.history.onSelectionUpdate(ed.cursor, ed.cursor)
        assertFalse(ed.history.undo(ed))
        assertEquals("Re: ciao", ed.text.toString())
    }

    @Test
    fun aTextIsOursUntilTheAppChangesItEvenOnceNothingIsLeft() {
        val ed = editor()
        assertFalse(ed.history.isTextOurs)
        ed.type("hi")
        repeat(2) { ed.deleteSurroundingText(1, 0) }
        assertTrue("deleted", ed.history.isTextOurs)
        ed.type("hi")
        assertTrue(ed.history.undo(ed))
        assertTrue("undone", ed.history.isTextOurs)
        ed.type("hi")
        ed.history.onSelectionUpdate(0, 0)
        assertFalse("sent", ed.history.isTextOurs)
    }

    /** Takes one change of its text, then is gone, as the connection of a field that starts over. */
    private class OneChange(private val field: FakeTextField) : InputConnection by field {
        private var gone = false
        private fun change(edit: () -> Boolean) = !gone && edit().also { gone = true }
        override fun commitText(text: CharSequence, newCursorPosition: Int) = change { field.commitText(text, newCursorPosition) }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) =
            change { field.deleteSurroundingText(beforeLength, afterLength) }
    }

    @Test
    fun theSelectionIsFollowedThroughEditsAndReports() {
        val history = EditHistory()
        val editor = FakeEditor(history)
        editor.type("hello")
        assertEquals(TextSelection(5, 5), history.selection)
        history.onSelectionUpdate(2, 2)
        assertEquals(TextSelection(2, 2), history.selection)
        history.onSelectionUpdate(0, 5)
        assertEquals(TextSelection(0, 5), history.selection)
        history.reset(-1, -1)
        assertEquals(null, history.selection)
    }

    @Test
    fun aFieldStartedOverWithItsTextCanStillBeUndone() {
        val history = EditHistory()
        val editor = FakeEditor(history)
        editor.type("hello ")
        history.resume(6, 6)
        assertTrue(history.undo(editor))
        history.resume(2, 2)
        assertFalse("the cursor is elsewhere", history.undo(editor))
    }

    @Test
    fun whatWasDoneToATextNeverGoesIntoAnotherOneInTheSameField() {
        fun afterDeleting(shown: String): FakeEditor {
            val editor = editor()
            editor.text.append("hello you")
            editor.cursor = 9
            editor.history.reset(9, 9)
            repeat(3) { editor.deleteSurroundingText(1, 0) }
            editor.text.clear().append(shown)
            editor.history.resume(6, 6)
            return editor
        }
        val same = afterDeleting("hello ")
        assertTrue(same.history.undo(same))
        val other = afterDeleting("thanks")
        assertFalse(other.history.undo(other))
        assertEquals("thanks", other.text.toString())
    }

    @Test
    fun whatWasTakenBackNeverComesBackInAnotherText() {
        val editor = editor()
        editor.type("hello you")
        assertTrue(editor.history.undo(editor))
        editor.text.clear().append("thanks")
        editor.history.resume(6, 6)
        assertFalse(editor.history.redo(editor))
        assertEquals("thanks", editor.text.toString())
    }

    @Test
    fun aFieldThatStartsOverGetsAReplacementAsOneChange() {
        val field = FakeTextField("say teh|")
        val connection = RecordingInputConnection(OneChange(field), EditHistory()) { true }
        connection.beginBatchEdit()
        connection.deleteSurroundingText(3, 0)
        connection.commitText("the ", 1)
        connection.endBatchEdit()
        assertEquals("say the |", field.toString())
    }

    @Test
    fun aDeletionPutBackLeavesNoTrace() {
        val history = EditHistory()
        val editor = FakeEditor(history)
        editor.type("one two")
        editor.deleteSurroundingText(1, 0)
        history.putBackDeletion(editor)
        assertEquals("one two", editor.text.toString())
        history.putBackDeletion(editor)
        assertEquals("only once", "one two", editor.text.toString())
        assertTrue(history.undo(editor))
        assertEquals("one ", editor.text.toString())
        assertTrue(history.redo(editor))

        // Of several, only the last: the others were meant.
        editor.deleteSurroundingText(1, 0)
        editor.deleteSurroundingText(1, 0)
        history.putBackDeletion(editor)
        assertEquals("one tw", editor.text.toString())
        assertTrue(history.undo(editor))
        assertEquals("one two", editor.text.toString())
    }
}
