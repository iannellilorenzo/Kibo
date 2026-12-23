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
    /** [tail] is the word and its space, null while the field had no text to tell. */
    private class Soft(val tail: String?, val inserted: Boolean, val atMs: Long)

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
        val before = ic.getTextBeforeCursor(TOKEN_WINDOW, 0)?.toString()
        val tail = before?.let(::tailOf)
        pending = if (before != null && tail == null) null else Soft(tail, inserted = false, atMs = now())
    }

    private fun tailOf(before: String): String? {
        val token = before.removeSuffix(" ").takeLastWhile { !it.isWhitespace() }
        return if (before.endsWith(' ') && token.isNotEmpty()) "$token " else null
    }

    /** The soft space the key being handled may still rework, with its tail if it is right before the cursor. */
    private fun softBeforeCursor(ic: InputConnection): Pair<Soft, String>? {
        val soft = reworkable ?: return null
        val tail = soft.tail ?: tailOf(ic.getTextBeforeCursor(TOKEN_WINDOW, 0)?.toString().orEmpty()) ?: return null
        return (soft to tail).takeIf { ic.getTextBeforeCursor(tail.length, 0)?.toString() == tail }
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
        val (_, tail) = softBeforeCursor(ic)?.takeIf { (soft) -> soft.inserted } ?: return false
        typed(tail.dropLast(1))
        return true
    }

    /** A quick second Space right after a word ends the sentence, if [enabled]. */
    fun period(ic: InputConnection, enabled: Boolean): Boolean {
        if (!enabled) return false
        val (soft, tail) = softBeforeCursor(ic) ?: return false
        if (now() - soft.atMs > DOUBLE_SPACE_WINDOW_MS || tail.dropLast(1).lastOrNull()?.isLetterOrDigit() != true) return false
        replaceSpaceWith(ic, ". ")
        return true
    }

    /** Punctuation typed after the soft space takes its place: "ciao ," becomes "ciao, ". */
    fun punctuate(ic: InputConnection, ch: Char): Boolean {
        // After a space the user typed, ";" and ":" stay: " :)" is a smiley, not punctuation.
        if (ch !in INSERTED_SWAPS) return false
        val (soft, tail) = softBeforeCursor(ic) ?: return false
        if (!soft.inserted && ch !in TYPED_SWAPS) return false
        replaceSpaceWith(ic, "$ch ")
        inserted(tail.dropLast(1) + ch)
        return true
    }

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
        const val TOKEN_WINDOW = 48

        // LatinIME uses 1100 ms; a little tighter keeps a slow "word, Space, Space" from ending sentences.
        const val DOUBLE_SPACE_WINDOW_MS = 900L
        // A straight quote may open the next word, so it stays after the space.
        const val INSERTED_SWAPS = ".,!?;:)]}»”…"
        const val TYPED_SWAPS = ".,!?"
    }
}
