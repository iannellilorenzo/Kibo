package com.iannox.kibo

import android.os.Bundle
import android.text.TextUtils
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputContentInfo

/**
 * Undo and redo of what Kibo wrote, in every app. The editor's own undo is no help there: Chrome
 * and WebViews ignore the undo context-menu action, and apps that rewrite their text lose their
 * history. Edits are kept with document offsets, so anything this side cannot account for (a
 * paste, a tap moving the cursor, the app changing its own text) clears the history rather than
 * let an undo write into the wrong place.
 */
class EditHistory {

    private class Edit(val start: Int, val removed: String, val inserted: String) {
        // A step of its own (a correction, a pick): typing after it starts a new step.
        var sealed = false
        val end: Int get() = start + inserted.length
    }

    private val undoSteps = ArrayDeque<Edit>()
    private val redoSteps = ArrayDeque<Edit>()

    // Selections Kibo's edits lead to, not yet reported back by onUpdateSelection.
    private val expected = ArrayDeque<Long>()
    private var lastConfirmed = -1L
    private var selStart = -1
    private var selEnd = -1
    private var adoptNextSelection = false
    private var applying = false

    // A batch is recorded as one step. Inside it Chrome answers reads with the text from before
    // the batch, so the text around the cursor is read once at its start and edited along.
    private var batchDepth = 0
    private var batchText: StringBuilder? = null
    private var batchTextStart = 0
    private val batchEdits = ArrayList<Edit>()

    fun reset(start: Int, end: Int) {
        clearSteps()
        expected.clear()
        lastConfirmed = -1L
        adoptNextSelection = false
        batchDepth = 0
        batchText = null
        batchEdits.clear()
        selStart = start
        selEnd = end
    }

    /** Where Kibo's own edits and the app's reports leave the cursor, for apps that do not tell when asked. */
    val cursor: Int? get() = selEnd.takeIf { it >= 0 && it == selStart }

    /** The app started the field over with its text, so what was done to it can still be undone. */
    fun resume(start: Int, end: Int) = if (start < 0) reset(start, end) else onSelectionUpdate(start, end)

    fun onSelectionUpdate(start: Int, end: Int) {
        val packed = pack(start, end)
        val at = expected.indexOf(packed)
        if (at >= 0) {
            repeat(at + 1) { expected.removeFirst() }
            lastConfirmed = packed
            return
        }
        // Editors may report the same selection twice.
        if (packed == lastConfirmed || (expected.isEmpty() && start == selStart && end == selEnd)) return
        if (!adoptNextSelection) clearSteps()
        adoptNextSelection = false
        expected.clear()
        lastConfirmed = packed
        selStart = start
        selEnd = end
    }

    fun beginBatch(target: InputConnection) {
        if (batchDepth++ > 0) return
        batchEdits.clear()
        batchText = null
        if (selStart < 0) return
        val before = target.getTextBeforeCursor(WINDOW, 0)?.toString() ?: return
        val selected = if (selEnd > selStart) target.getSelectedText(0)?.toString() ?: return else ""
        val after = target.getTextAfterCursor(WINDOW, 0)?.toString() ?: return
        batchText = StringBuilder(before).append(selected).append(after)
        batchTextStart = selStart - before.length
    }

    fun endBatch() {
        if (batchDepth == 0 || --batchDepth > 0) return
        batchText = null
        for (edit in batchEdits) push(edit, sealed = true)
        batchEdits.clear()
        expectSelection()
    }

    fun onCommit(target: InputConnection, text: CharSequence, newCursorPosition: Int) {
        if (selStart < 0) return unknownEdit()
        val removed = if (selEnd > selStart) read(target, selStart, selEnd) ?: return unknownEdit() else ""
        val start = selStart
        record(Edit(start, removed, text.toString()))
        val cursor = if (newCursorPosition > 0) start + text.length + newCursorPosition - 1 else start + newCursorPosition
        selStart = cursor
        selEnd = cursor
        if (batchDepth == 0) expectSelection()
    }

    fun onDelete(target: InputConnection, beforeLength: Int, afterLength: Int) {
        if (selStart < 0) return unknownEdit()
        val after = if (afterLength > 0) read(target, selEnd, selEnd + afterLength) ?: return unknownEdit() else ""
        val from = (selStart - beforeLength).coerceAtLeast(0)
        val before = if (from < selStart) read(target, from, selStart) ?: return unknownEdit() else ""
        if (after.isNotEmpty()) record(Edit(selEnd, after, ""))
        if (before.isNotEmpty()) record(Edit(selStart - before.length, before, ""))
        selStart -= before.length
        selEnd -= before.length
        if (batchDepth == 0) expectSelection()
    }

    /** The Delete key was pressed: it takes the selection or the character after the cursor. */
    fun onForwardDelete(target: InputConnection) {
        if (selStart != selEnd) return unknownEdit()
        // Long enough for the longest emoji sequences, as Backspace reads.
        val after = target.getTextAfterCursor(32, 0)?.toString() ?: return unknownEdit()
        if (after.isNotEmpty()) onDelete(target, 0, TextScan.characterForward(after))
    }

    fun onSetSelection(start: Int, end: Int) {
        selStart = start
        selEnd = end
        if (batchDepth == 0) expectSelection()
    }

    /** The selection changed in a way only the editor knows ("select all"): take its next report. */
    fun onSelectionUnknown() {
        adoptNextSelection = true
        selStart = -1
        selEnd = -1
    }

    /** The text changed in a way only the editor knows: the offsets kept no longer hold. */
    fun unknownEdit() {
        clearSteps()
        batchText = null
        onSelectionUnknown()
    }

    /** Takes back the last step; false when there is none or the text no longer matches it. */
    fun undo(ic: InputConnection): Boolean {
        val edit = undoSteps.lastOrNull() ?: return false
        if (!replaceBeforeCursor(ic, edit.end, edit.inserted, edit.removed)) return false
        undoSteps.removeLast()
        redoSteps.addLast(edit)
        return true
    }

    fun redo(ic: InputConnection): Boolean {
        val edit = redoSteps.lastOrNull() ?: return false
        if (!replaceBeforeCursor(ic, edit.start + edit.removed.length, edit.removed, edit.inserted)) return false
        redoSteps.removeLast()
        undoSteps.addLast(edit.also { it.sealed = true })
        return true
    }

    /** Swaps [current], which must end at the cursor at [end] or be what is selected, for [replacement]. */
    private fun replaceBeforeCursor(ic: InputConnection, end: Int, current: String, replacement: String): Boolean {
        // Text Shift put in another case is still selected.
        val selected = selStart < selEnd && selStart == end - current.length && selEnd == end
        val found = if (selected) ic.getSelectedText(0) else ic.getTextBeforeCursor(current.length, 0)
        if ((!selected && (selStart != selEnd || selStart != end)) || (current.isNotEmpty() && found?.toString() != current)) {
            clearSteps()
            return false
        }
        applying = true
        try {
            ic.beginBatchEdit()
            if (!selected && current.isNotEmpty()) ic.deleteSurroundingText(current.length, 0)
            if (selected || replacement.isNotEmpty()) ic.commitText(replacement, 1)
            ic.endBatchEdit()
        } finally {
            applying = false
        }
        return true
    }

    private fun read(target: InputConnection, start: Int, end: Int): String? {
        val buffer = batchText
        if (batchDepth > 0) {
            if (buffer == null) return null
            val from = start - batchTextStart
            val to = end - batchTextStart
            // Deleting before the start of the text deletes what there is.
            return if (from >= 0 && to <= buffer.length) buffer.substring(from, to) else null
        }
        return when {
            end <= selStart -> target.getTextBeforeCursor(selStart - start, 0)?.toString()?.takeLast(end - start)
            start >= selEnd -> target.getTextAfterCursor(end - selEnd, 0)?.toString()?.take(end - start)
            else -> target.getSelectedText(0)?.toString()
        }
    }

    private fun record(edit: Edit) {
        batchText?.let { buffer ->
            val from = edit.start - batchTextStart
            if (from >= 0 && from + edit.removed.length <= buffer.length) {
                buffer.replace(from, from + edit.removed.length, edit.inserted)
            } else {
                batchText = null
            }
        }
        if (applying) return
        redoSteps.clear()
        if (batchDepth > 0) {
            val merged = batchEdits.lastOrNull()?.let { merged(it, edit) }
            if (merged != null) batchEdits[batchEdits.size - 1] = merged else batchEdits.add(edit)
            return
        }
        push(edit, sealed = false)
    }

    private fun push(edit: Edit, sealed: Boolean) {
        val last = undoSteps.lastOrNull()
        if (!sealed && last != null && !last.sealed && continues(last, edit)) {
            val merged = merged(last, edit)
            if (merged != null) {
                undoSteps.removeLast()
                if (merged.removed != merged.inserted) undoSteps.addLast(merged)
                return
            }
        }
        if (edit.removed == edit.inserted) return
        edit.sealed = sealed
        undoSteps.addLast(edit)
        while (undoSteps.size > MAX_STEPS) undoSteps.removeFirst()
    }

    /** Typing extends a step until a new word starts; Backspace extends one too. */
    private fun continues(last: Edit, edit: Edit): Boolean = when {
        edit.removed.isEmpty() && last.removed.isEmpty() ->
            edit.start == last.end &&
                !(last.inserted.lastOrNull()?.isWhitespace() == true && edit.inserted.firstOrNull()?.isWhitespace() == false)
        edit.inserted.isEmpty() ->
            edit.start + edit.removed.length == last.end &&
                (last.inserted.isEmpty() || (last.removed.isEmpty() && edit.start >= last.start))
        else -> false
    }

    /**
     * [a] then [b] as one edit, when [b] touches what [a] left. Offsets of [b] are in the text
     * after [a]; the union of both ranges is rebuilt as it read before [a] and after [b].
     */
    private fun merged(a: Edit, b: Edit): Edit? {
        val bEnd = b.start + b.removed.length
        if (bEnd < a.start || b.start > a.end) return null
        val from = minOf(a.start, b.start)
        val to = maxOf(a.end, bEnd)
        val current = buildString(to - from) {
            for (pos in from until to) {
                append(if (pos >= b.start && pos < bEnd) b.removed[pos - b.start] else a.inserted[pos - a.start])
            }
        }
        val before = current.substring(0, a.start - from) + a.removed + current.substring(a.end - from)
        val after = current.substring(0, b.start - from) + b.inserted + current.substring(bEnd - from)
        return Edit(from, before, after)
    }

    private fun clearSteps() {
        undoSteps.clear()
        redoSteps.clear()
    }

    private fun expectSelection() {
        if (selStart < 0) return
        expected.addLast(pack(selStart, selEnd))
        while (expected.size > MAX_EXPECTED) expected.removeFirst()
    }

    private fun pack(start: Int, end: Int): Long = (start.toLong() shl 32) or (end.toLong() and 0xFFFFFFFFL)

    private companion object {
        const val WINDOW = 96
        const val MAX_STEPS = 100
        const val MAX_EXPECTED = 32
    }
}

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

    private fun cursor(): Int? = target.getExtractedText(ExtractedTextRequest(), 0)
        ?.takeIf { it.selectionStart == it.selectionEnd }?.let { it.startOffset + it.selectionEnd }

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
        if (batchDepth++ == 0 && startsOver()) held = cursor()?.let(::Held)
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
        history.onSetSelection(start, end)
        release()
        return super.setSelection(start, end)
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        release()
        if (event.action == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(event.keyCode)) {
            // A plain Enter in a multi-line field is a new line; what other keys do is the editor's to tell.
            when (event.keyCode.takeIf { event.hasNoModifiers() }) {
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
