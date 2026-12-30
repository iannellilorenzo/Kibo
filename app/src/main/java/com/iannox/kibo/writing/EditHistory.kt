package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection

/**
 * Undo and redo of what Kibo wrote, in every app. The editor's own undo is no help there: Chrome
 * and WebViews ignore the undo context-menu action, and apps that rewrite their text lose their
 * history. Edits are kept with document offsets, so anything this side cannot account for (a
 * paste, a tap moving the cursor, the app changing its own text) clears the history rather than
 * let an undo write into the wrong place.
 */
class EditHistory {
    /** What it took from the text, and what it put there. */
    sealed interface Step {
        val removed: String
        val inserted: String
    }

    /** Those to undo and those to redo, each with the next one last. */
    class Steps(val done: List<Step>, val undone: List<Step>)

    /**
     * [context] is the end of the text before it, null while not known. An app may show another text
     * in the same field with the cursor at the same place: a deletion has nothing else to tell by.
     */
    private class Edit(val start: Int, override val removed: String, override val inserted: String, var context: String? = null) : Step {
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

    /** What the last edit took from before the cursor, null if it did anything else. */
    private var lastDeleted: String? = null
    private var puttingBack = false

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

    /** Where Kibo's own edits and the app's reports leave the selection, for apps that do not tell when asked. */
    internal val selection: TextSelection? get() = if (selStart < 0) null else TextSelection(selStart, selEnd)

    /** Whether the text is as Kibo left it, after writing in it: also once all of it was undone or deleted. */
    var isTextOurs = false
        private set

    /** The field starts over, or the keyboard opens on it again, with its text: its edits can still be undone. */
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
        val context = if (text.isEmpty() && removed.isNotEmpty()) read(target, contextStart(start), start) else null
        record(Edit(start, removed, text.toString(), context))
        val cursor = if (newCursorPosition > 0) start + text.length + newCursorPosition - 1 else start + newCursorPosition
        selStart = cursor
        selEnd = cursor
        if (batchDepth == 0) expectSelection()
    }

    /** What the app is about to paste by itself, for [onPaste]. */
    private var expectedPaste: String? = null

    fun expectPaste(text: String) {
        expectedPaste = text
    }

    /** A step of its own, whatever was typed before. Should the app paste anything else, undoing finds it does not match. */
    fun onPaste(target: InputConnection) {
        val text = expectedPaste ?: return unknownEdit()
        expectedPaste = null
        beginBatch(target)
        onCommit(target, text, 1)
        endBatch()
    }

    fun onDelete(target: InputConnection, beforeLength: Int, afterLength: Int) {
        if (selStart < 0) return unknownEdit()
        val after = if (afterLength > 0) read(target, selEnd, selEnd + afterLength) ?: return unknownEdit() else ""
        val from = (selStart - beforeLength).coerceAtLeast(0)
        val contextFrom = contextStart(from)
        val textBefore = if (contextFrom < selStart) read(target, contextFrom, selStart) ?: return unknownEdit() else ""
        val before = textBefore.takeLast(selStart - from)
        if (after.isNotEmpty()) record(Edit(selEnd, after, "", textBefore.takeLast(CONTEXT).takeIf { selStart == selEnd }))
        if (before.isNotEmpty()) record(Edit(selStart - before.length, before, "", textBefore.dropLast(before.length)))
        lastDeleted = before.takeIf { batchDepth == 0 && after.isEmpty() && it.isNotEmpty() }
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
        lastDeleted = null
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
        if (!replaceBeforeCursor(ic, edit, edit.inserted, edit.removed)) return false
        undoSteps.removeLast()
        redoSteps.addLast(edit)
        return true
    }

    fun redo(ic: InputConnection): Boolean {
        val edit = redoSteps.lastOrNull() ?: return false
        if (!replaceBeforeCursor(ic, edit, edit.removed, edit.inserted)) return false
        redoSteps.removeLast()
        undoSteps.addLast(edit.also { it.sealed = true })
        return true
    }

    /** They follow the text as it is written. */
    val steps = Steps(undoSteps, redoSteps)

    /** Undoes or redoes one, for [step] to be the last one done in the end, or none if it is null. False once it is, or if it is gone. */
    fun moveTowards(ic: InputConnection, step: Step?): Boolean = when {
        undoSteps.lastOrNull() === step -> false
        step == null || undoSteps.any { it === step } -> undo(ic)
        redoSteps.any { it === step } -> redo(ic)
        else -> false
    }

    /** Writes back what the last edit deleted before the cursor, as if it never had. */
    fun putBackDeletion(ic: InputConnection) {
        val deleted = lastDeleted ?: return
        puttingBack = true
        ic.commitText(deleted, 1)
        puttingBack = false
    }

    /** Swaps [current], what [edit] has there now, for [replacement]. It must end at the cursor or be what is selected. */
    private fun replaceBeforeCursor(ic: InputConnection, edit: Edit, current: String, replacement: String): Boolean {
        val end = edit.start + current.length
        // Text Shift put in another case is still selected.
        val selected = selStart < selEnd && selStart == edit.start && selEnd == end
        val inPlace = if (selected) {
            ic.getSelectedText(0)?.toString() == current
        } else {
            selStart == selEnd && selStart == end && isBeforeCursor(ic, edit, current)
        }
        if (!inPlace) {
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

    /** Whether [current] is before the cursor, after [edit]'s context. The context is kept if it was not known. */
    private fun isBeforeCursor(ic: InputConnection, edit: Edit, current: String): Boolean {
        val found = ic.getTextBeforeCursor(current.length + CONTEXT, 0)?.toString() ?: return false
        if (!found.endsWith(current)) return false
        val context = found.dropLast(current.length)
        val known = edit.context ?: context.also { edit.context = it }
        return context.endsWith(known)
    }

    /** Where the context of an edit at [at] begins. */
    private fun contextStart(at: Int): Int {
        // A batch has only so much of the text.
        val readable = if (batchText == null) 0 else batchTextStart
        return (at - CONTEXT).coerceAtLeast(readable).coerceIn(0, at)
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
        lastDeleted = null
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
        isTextOurs = true
        val last = undoSteps.lastOrNull()
        if (!sealed && last != null && !last.sealed && (puttingBack || continues(last, edit))) {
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
        return Edit(from, before, after, if (b.start < a.start) b.context else a.context)
    }

    private fun clearSteps() {
        lastDeleted = null
        isTextOurs = false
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
        const val CONTEXT = 16
        const val MAX_STEPS = 100
        // The panel of the steps goes through all of them before the app reports any.
        const val MAX_EXPECTED = MAX_STEPS + 32
    }
}
