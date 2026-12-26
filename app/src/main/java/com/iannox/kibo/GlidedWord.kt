package com.iannox.kibo

import android.view.inputmethod.InputConnection

/**
 * The word the last swipe wrote, while it waits at the cursor: as on Gboard, its space comes with
 * what follows, so a sent message or a new line never ends in one. Until then Backspace takes it
 * whole and the bar can swap it for another reading.
 */
internal class GlidedWord {
    /** [readings] are the words the swipe fits, [word] among them. */
    class Glide(val prevWord: String, val word: String, val readings: List<String>) {
        fun mayHaveMeant(other: String): Boolean =
            !other.equals(word, ignoreCase = true) && readings.any { it.equals(other, ignoreCase = true) }
    }

    private var waiting: Glide? = null

    /** Writes [word] after [prevWord], with the space the text before it still lacks. */
    fun write(ic: InputConnection, word: String, prevWord: String, readings: List<String> = listOf(word)): Glide {
        val before = ic.getTextBeforeCursor(1, 0)?.firstOrNull()
        val needsSpace = before != null && (before.isLetterOrDigit() || before in TextScan.WORD_END_PUNCTUATION)
        // A batch of its own: each glided word is one undo step.
        ic.beginBatchEdit()
        try {
            ic.commitText(if (needsSpace) " $word" else word, 1)
        } finally {
            ic.endBatchEdit()
        }
        return Glide(prevWord, word, readings).also { waiting = it }
    }

    fun isAtCursor(ic: InputConnection): Boolean = atCursor(ic) != null

    /** Whether the word still ends the text [before] the cursor. */
    fun ends(before: String): Boolean = waiting?.let { before.endsWith(it.word) } == true

    /** Puts [word] in place of the one at the cursor, which is returned; the new one waits in turn. */
    fun swap(ic: InputConnection, word: String): Glide? {
        val replaced = atCursor(ic) ?: return null
        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(replaced.word.length, 0)
            ic.commitText(word, 1)
        } finally {
            ic.endBatchEdit()
        }
        waiting = Glide(replaced.prevWord, word, replaced.readings)
        return replaced
    }

    /** The text at the cursor now reads [text], the same in another case: the word goes on waiting. */
    fun onRecased(text: String) {
        waiting = waiting?.let { Glide(it.prevWord, text.takeLast(it.word.length), it.readings) }
    }

    /** A key is being handled: the word at the cursor, if it is the glided one, stops waiting. */
    fun take(ic: InputConnection): Glide? = atCursor(ic).also { clear() }

    fun clear() {
        waiting = null
    }

    private fun atCursor(ic: InputConnection): Glide? =
        waiting?.takeIf { ic.getTextBeforeCursor(it.word.length, 0)?.toString() == it.word }
}
