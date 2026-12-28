package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection

/** The words before the cursor that a finger sliding from Backspace has selected, to delete when it lifts. */
internal class WordMarks {
    /** What was before the cursor, at [end], as the first one was marked; null while none is. */
    private var text: String? = null
    private var end = 0

    /** How far back each word marked goes, the last one the farthest. */
    private val lengths = ArrayDeque<Int>()
    private val length get() = lengths.lastOrNull() ?: 0

    val isActive get() = text != null

    /** False where the app does not tell where the cursor is. */
    fun begin(ic: InputConnection, cursor: Int?): Boolean {
        end = cursor ?: return false
        text = ic.getTextBeforeCursor(MAX_TEXT, 0)?.toString()
        return isActive
    }

    /** Marks as many [words] more, or as many less. False when it changed nothing. */
    fun move(ic: InputConnection, words: Int): Boolean {
        val text = text ?: return false
        val before = length
        repeat(words) {
            val word = TextScan.wordBack(text.dropLast(length))
            if (word > 0) lengths += length + word
        }
        repeat(-words) { lengths.removeLastOrNull() }
        if (length == before) return false
        ic.setSelection((end - length).coerceAtLeast(0), end)
        return true
    }

    /** Deletes what is marked, or only leaves it. False when nothing went. */
    fun end(ic: InputConnection, delete: Boolean): Boolean {
        val deletes = delete && length > 0
        if (deletes) ic.commitText("", 1) else if (length > 0) ic.setSelection(end, end)
        clear()
        return deletes
    }

    fun clear() {
        text = null
        lengths.clear()
    }

    private companion object {
        const val MAX_TEXT = 4_000
    }
}
