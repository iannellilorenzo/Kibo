package com.iannox.kibo.writing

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

    /** Writes [word] after [prevWord], with the space the text before it still lacks if it is to be [parted] from it. */
    fun write(ic: InputConnection, word: String, prevWord: String, readings: List<String> = listOf(word), parted: Boolean = true): Glide {
        val before = ic.getTextBeforeCursor(LINE_CHARS, 0)?.toString().orEmpty()
        val last = before.lastOrNull()
        val needsSpace = parted && last != null && (last.isLetterOrDigit() || last in TextScan.WORD_END_PUNCTUATION) &&
            !TextScan.endsWithOpeningQuote(before)
        // A batch of its own: each glided word is one undo step.
        ic.inBatch { ic.commitText(if (needsSpace) " $word" else word, 1) }
        return Glide(prevWord, word, readings).also { waiting = it }
    }

    fun isAtCursor(ic: InputConnection): Boolean = atCursor(ic) != null

    /** Whether the word still ends the text [before] the cursor. */
    fun ends(before: String): Boolean = atEndOf(before) != null

    fun atEndOf(before: String): Glide? = waiting?.takeIf { before.endsWith(it.word) }

    /** Puts [word] in place of the one at the cursor, which is returned; the new one waits in turn. */
    fun swap(ic: InputConnection, word: String): Glide? {
        val replaced = atCursor(ic) ?: return null
        ic.replaceAround(replaced.word.length, 0, word)
        waiting = Glide(replaced.prevWord, word, replaced.readings)
        return replaced
    }

    /** The word before the one waiting is [prevWord] now. */
    fun follow(prevWord: String): Glide? =
        waiting?.let { Glide(prevWord, it.word, it.readings) }.also { waiting = it }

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

    private companion object {
        /** Enough to tell which of its quotes open. */
        const val LINE_CHARS = 256
    }
}
