package com.iannox.kibo

import android.view.inputmethod.InputConnection

/**
 * Closes brackets and quotes as they are typed. It tracks the pairs whose closer it wrote after
 * the cursor, innermost last: only those closers are stepped over or removed with their opener,
 * since one the user typed is always theirs.
 */
internal class AutoPairs {
    private val open = ArrayDeque<String>()

    /**
     * The text after the cursor as the last pair edit left it. Typing inside a pair never changes
     * it, so a different tail means the cursor was moved and the tracked closers are stale.
     */
    private var tail: String? = null

    /**
     * Typing the closer this wrote after the cursor replaces it, so the cursor steps past the pair.
     * True when it did: the caller then types [text] alone, since a quote's opener is that same
     * character and pairing it again would open a new pair.
     */
    fun stepOver(ic: InputConnection, text: String): Boolean {
        val typed = text.singleOrNull() ?: return false
        if (open.lastOrNull()?.get(1) != typed) return false
        open.removeLast()
        if (ic.getTextAfterCursor(1, 0)?.firstOrNull() == typed) {
            ic.deleteSurroundingText(0, 1)
            tail = tailOf(ic)
            return true
        }
        // The cursor left the pair: none of the closers tracked are next to it any more.
        open.clear()
        return false
    }

    /**
     * An opener from [enabled] gets its closer after the cursor, or wraps the selection. Not before
     * a word ("(ciao" stays as typed), and a quote right after a word closes rather than opens.
     * False when [text] opens nothing, for the caller to type it.
     */
    fun open(ic: InputConnection, text: String, enabled: List<String>): Boolean {
        val opener = text.singleOrNull() ?: return false
        val pair = enabled.firstOrNull { it[0] == opener } ?: return false
        val closer = pair[1]
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("$opener$selected$closer", 1)
            return true
        }
        if (ic.getTextAfterCursor(1, 0)?.firstOrNull()?.isLetterOrDigit() == true) return false
        if (opener == closer && ic.getTextBeforeCursor(1, 0)?.firstOrNull()?.isLetterOrDigit() == true) return false
        ic.beginBatchEdit()
        try {
            ic.commitText(text, 1)
            // 0 leaves the cursor before the closer.
            ic.commitText(closer.toString(), 0)
        } finally {
            ic.endBatchEdit()
        }
        if (open.size >= MAX_TRACKED) open.removeFirst()
        open.addLast(pair)
        tail = tailOf(ic)
        return true
    }

    /** Backspace on an opener whose closer this wrote right after it takes both. */
    fun deletePair(ic: InputConnection): Boolean {
        val pair = open.lastOrNull() ?: return false
        if (ic.getTextBeforeCursor(1, 0)?.firstOrNull() != pair[0] ||
            ic.getTextAfterCursor(1, 0)?.firstOrNull() != pair[1]
        ) return false
        ic.deleteSurroundingText(1, 1)
        open.removeLast()
        tail = tailOf(ic)
        return true
    }

    /** Forgets the closers once the cursor has moved away from where the last pair edit left it. */
    fun onSelectionChanged(ic: InputConnection?) {
        if (open.isNotEmpty() && ic?.let(::tailOf) != tail) open.clear()
    }

    fun clear() = open.clear()

    private fun tailOf(ic: InputConnection) = ic.getTextAfterCursor(TAIL_CHARS, 0)?.toString()

    private companion object {
        const val MAX_TRACKED = 16
        const val TAIL_CHARS = 32
    }
}
