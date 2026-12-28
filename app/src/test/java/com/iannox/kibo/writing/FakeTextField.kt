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

/**
 * A text field behind an [InputConnection], for code that edits around the cursor. Written as
 * "ab|cd" with the cursor at the pipe, or "a[bc]d" with a selection.
 */
class FakeTextField(initial: String = "|") : InputConnection {
    private val text = StringBuilder()
    private var selStart = 0
    private var selEnd = 0

    init {
        val bracket = initial.indexOf('[')
        if (bracket >= 0) {
            val close = initial.indexOf(']')
            text.append(initial.removeRange(close, close + 1).removeRange(bracket, bracket + 1))
            selStart = bracket
            selEnd = close - 1
        } else {
            val pipe = initial.indexOf('|')
            text.append(initial.removeRange(pipe, pipe + 1))
            selStart = pipe
            selEnd = pipe
        }
    }

    override fun toString(): String =
        if (selStart == selEnd) StringBuilder(text).insert(selStart, '|').toString()
        else StringBuilder(text).insert(selEnd, ']').insert(selStart, '[').toString()

    // newCursorPosition > 0 counts from the end of the new text, <= 0 from its start.
    override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
        this.text.replace(selStart, selEnd, text.toString())
        val cursor = if (newCursorPosition > 0) selStart + text.length + newCursorPosition - 1 else selStart + newCursorPosition
        selStart = cursor
        selEnd = cursor
        return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        text.delete(selEnd, (selEnd + afterLength).coerceAtMost(text.length))
        val from = (selStart - beforeLength).coerceAtLeast(0)
        text.delete(from, selStart)
        selEnd -= selStart - from
        selStart = from
        return true
    }

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = text.substring((selStart - n).coerceAtLeast(0), selStart)
    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = text.substring(selEnd, (selEnd + n).coerceAtMost(text.length))
    override fun getSelectedText(flags: Int): CharSequence = text.substring(selStart, selEnd)
    override fun setSelection(start: Int, end: Int): Boolean {
        selStart = start
        selEnd = end
        return true
    }
    override fun beginBatchEdit() = true
    override fun endBatchEdit() = true
    override fun getCursorCapsMode(reqModes: Int) = 0
    /** Some editors give none: only the tests that need it ask for it. */
    var extracts = false

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? =
        if (!extracts) null else ExtractedText().also {
            it.text = text.toString()
            it.selectionStart = selStart
            it.selectionEnd = selEnd
        }
    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) = false
    override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = false
    override fun setComposingRegion(start: Int, end: Int) = false
    override fun finishComposingText() = true
    override fun commitCompletion(text: CompletionInfo?) = false
    override fun commitCorrection(correctionInfo: CorrectionInfo?) = false
    val actions = ArrayList<Int>()
    override fun performEditorAction(editorAction: Int) = actions.add(editorAction)
    override fun performContextMenuAction(id: Int) = false
    var keysSent = 0
    override fun sendKeyEvent(event: KeyEvent?): Boolean {
        keysSent++
        return true
    }
    override fun clearMetaKeyStates(states: Int) = false
    override fun reportFullscreenMode(enabled: Boolean) = false
    override fun performPrivateCommand(action: String?, data: Bundle?) = false
    override fun requestCursorUpdates(cursorUpdateMode: Int) = false
    override fun getHandler(): Handler? = null
    override fun closeConnection() = Unit
    override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?) = false
}
