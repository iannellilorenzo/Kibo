package com.iannox.kibo

import android.os.SystemClock
import android.view.inputmethod.InputConnection

/**
 * The space after a word, while the keyboard may still rework it: punctuation moves in front of
 * it and a quick second Space turns it into ". ". Spaces the keyboard inserted itself (a glide, a
 * pick from the bar) are confirmed by Space instead of doubled. Every key ends the soft space, and
 * a cursor jump voids it: the text before the cursor no longer reads as its word and space.
 */
internal class SoftSpaces(private val now: () -> Long = SystemClock::uptimeMillis) {
    private class Soft(val tail: String, val inserted: Boolean, val atMs: Long)

    private var pending: Soft? = null
    // The soft space the key being handled may still rework.
    private var reworkable: Soft? = null

    /** The keyboard put a space after [word] itself. */
    fun inserted(word: String) {
        pending = Soft("$word ", inserted = true, atMs = now())
    }

    /** The user typed a space after [word]. */
    fun typed(word: String) {
        pending = Soft("$word ", inserted = false, atMs = now())
    }

    /** The user typed a space: the token before it is the word it follows, if there is one. */
    fun typed(ic: InputConnection) {
        val before = ic.getTextBeforeCursor(48, 0)?.toString().orEmpty()
        val token = before.removeSuffix(" ").takeLastWhile { !it.isWhitespace() }
        if (before.endsWith(' ') && token.isNotEmpty()) typed(token) else clear()
    }

    fun clear() {
        pending = null
    }

    /** A key is being handled: it is the last one that may rework the soft space. */
    fun keyPressed() {
        reworkable = pending
        pending = null
    }

    /** Space after an inserted space keeps it, now as if typed, rather than adding another. */
    fun confirm(ic: InputConnection): Boolean {
        val soft = reworkable?.takeIf { it.inserted && it.isBeforeCursor(ic) } ?: return false
        typed(soft.tail.dropLast(1))
        return true
    }

    /** A quick second Space right after a word ends the sentence, if [enabled]. */
    fun period(ic: InputConnection, enabled: Boolean): Boolean {
        val soft = reworkable ?: return false
        if (!enabled ||
            now() - soft.atMs > DOUBLE_SPACE_WINDOW_MS ||
            soft.tail.length < 2 || !soft.tail[soft.tail.length - 2].isLetterOrDigit() ||
            !soft.isBeforeCursor(ic)
        ) {
            return false
        }
        replaceSpaceWith(ic, ". ")
        return true
    }

    /** Punctuation typed after the soft space takes its place: "ciao ," becomes "ciao, ". */
    fun punctuate(ic: InputConnection, ch: Char): Boolean {
        // After a space the user typed, ";" and ":" stay: " :)" is a smiley, not punctuation.
        val soft = reworkable
            ?.takeIf { ch in (if (it.inserted) INSERTED_SWAPS else TYPED_SWAPS) && it.isBeforeCursor(ic) }
            ?: return false
        replaceSpaceWith(ic, "$ch ")
        inserted(soft.tail.dropLast(1) + ch)
        return true
    }

    private fun Soft.isBeforeCursor(ic: InputConnection): Boolean =
        ic.getTextBeforeCursor(tail.length, 0)?.toString() == tail

    private fun replaceSpaceWith(ic: InputConnection, text: String) {
        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(text, 1)
        } finally {
            ic.endBatchEdit()
        }
    }

    private companion object {
        // LatinIME uses 1100 ms; a little tighter keeps a slow "word, Space, Space" from ending sentences.
        const val DOUBLE_SPACE_WINDOW_MS = 900L
        // A straight quote may open the next word, so it stays after the space.
        const val INSERTED_SWAPS = ".,!?;:)]}»”…"
        const val TYPED_SWAPS = ".,!?"
    }
}
