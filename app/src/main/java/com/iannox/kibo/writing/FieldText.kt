package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection

/** How much of the text is read on each side of the cursor. */
private const val MAX_READ = 10_000

/** Null when the field has no text to tell, as while it starts over. */
internal fun InputConnection.readAll(): String? {
    val before = getTextBeforeCursor(MAX_READ, 0) ?: return null
    val after = getTextAfterCursor(MAX_READ, 0) ?: return null
    return "$before${getSelectedText(0) ?: ""}$after"
}

internal fun InputConnection.isEmpty() = readAll()?.isEmpty() == true

/** What is written in the app, for the panels that look through it. */
internal class FieldText(
    private val writer: WordWriter,
    private val cursorEditor: CursorEditor,
    private val connection: () -> InputConnection?,
    private val followed: () -> TextSelection?,
    /** In a password there is nothing to look through. */
    private val isReadable: () -> Boolean,
    /** Runs an edit once the field can take it: what it tells, or true if it has to wait. */
    private val write: (() -> Boolean) -> Boolean
) : WrittenText {
    override fun read(): WrittenText.Part? {
        val ic = connection()?.takeIf { isReadable() } ?: return null
        val selection = TextSelection.of(ic, followed()) ?: return null
        val before = ic.getTextBeforeCursor(MAX_READ, 0) ?: return null
        val after = ic.getTextAfterCursor(MAX_READ, 0) ?: return null
        val selected = ic.getSelectedText(0) ?: ""
        // An editor that hands over only part of a long selection would have the rest in the wrong place.
        if (selected.length != selection.end - selection.start) return null
        return WrittenText.Part("$before$selected$after", selection.start - before.length, selection)
    }

    override fun select(start: Int, end: Int) {
        connection()?.setSelection(start, end)
    }

    override fun replace(start: Int, current: String, text: String): Boolean = write {
        val ic = connection() ?: return@write false
        writer.interrupt()
        cursorEditor.stopSelecting()
        ic.setSelection(start, start + current.length)
        if (ic.getSelectedText(0)?.toString() != current) return@write false
        ic.commitText(text, 1)
        writer.onPasted()
        true
    }
}
