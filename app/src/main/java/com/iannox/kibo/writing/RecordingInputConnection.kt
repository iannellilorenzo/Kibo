package com.iannox.kibo.writing

import android.os.Bundle
import android.text.TextUtils
import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputContentInfo

/**
 * The editor's connection with every edit reported to [history] first. Where [startsOver], the app
 * takes the connection away at the first change: what a batch deletes and writes reaches it as one,
 * or a word would be deleted and its correction lost.
 */
class RecordingInputConnection(
    private val target: InputConnection,
    private val history: EditHistory,
    private val startsOver: () -> Boolean = { false }
) : InputConnectionWrapper(target, false) {

    private class Held(val cursor: Int) {
        var before = 0
        var after = 0
        var text: CharSequence? = null
    }

    private var held: Held? = null
    private var batchDepth = 0

    private fun release() {
        val edit = held ?: return
        held = null
        val text = edit.text
        if (text == null) {
            if (edit.before + edit.after > 0) target.deleteSurroundingText(edit.before, edit.after)
            return
        }
        if (edit.before + edit.after > 0) target.setSelection((edit.cursor - edit.before).coerceAtLeast(0), edit.cursor + edit.after)
        target.commitText(text, 1)
    }

    fun wraps(connection: InputConnection) = connection === target

    override fun beginBatchEdit(): Boolean {
        history.beginBatch(target)
        if (batchDepth++ == 0 && startsOver()) held = TextSelection.of(target, history.selection)?.cursor?.let(::Held)
        return super.beginBatchEdit()
    }

    override fun endBatchEdit(): Boolean {
        if (--batchDepth == 0) release()
        val result = super.endBatchEdit()
        history.endBatch()
        return result
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        history.onCommit(target, text ?: "", newCursorPosition)
        val edit = held
        if (edit != null && text != null && newCursorPosition == 1) {
            edit.text = edit.text?.let { TextUtils.concat(it, text) } ?: text
            return true
        }
        release()
        return super.commitText(text, newCursorPosition)
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        history.onDelete(target, beforeLength, afterLength)
        val edit = held
        if (edit != null && edit.text == null) {
            edit.before += beforeLength
            edit.after += afterLength
            return true
        }
        release()
        return super.deleteSurroundingText(beforeLength, afterLength)
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        // Given across when the first end is the one to move.
        history.onSetSelection(minOf(start, end), maxOf(start, end))
        release()
        return super.setSelection(start, end)
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        release()
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (event.action == KeyEvent.ACTION_DOWN) history.onSelectionUnknown()
        } else if (event.action == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(event.keyCode)) {
            // Enter in a multi-line field is a new line, with Shift too; what other keys do is the editor's to tell.
            val plain = event.hasNoModifiers() || event.keyCode == KeyEvent.KEYCODE_ENTER && event.hasModifiers(KeyEvent.META_SHIFT_ON)
            when (event.keyCode.takeIf { plain }) {
                KeyEvent.KEYCODE_ENTER -> history.onCommit(target, "\n", 1)
                KeyEvent.KEYCODE_FORWARD_DEL -> history.onForwardDelete(target)
                else -> history.unknownEdit()
            }
        }
        return super.sendKeyEvent(event)
    }

    override fun performContextMenuAction(id: Int): Boolean {
        when (id) {
            android.R.id.copy -> Unit
            android.R.id.selectAll -> history.onSelectionUnknown()
            android.R.id.paste -> history.onPaste(target)
            else -> history.unknownEdit()
        }
        return super.performContextMenuAction(id)
    }

    override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
        history.unknownEdit()
        return super.commitContent(inputContentInfo, flags, opts)
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        history.unknownEdit()
        return super.setComposingText(text, newCursorPosition)
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        history.unknownEdit()
        return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
    }
}
