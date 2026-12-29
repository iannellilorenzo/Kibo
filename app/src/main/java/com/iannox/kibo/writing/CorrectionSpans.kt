package com.iannox.kibo.writing

import android.text.Spanned
import android.text.style.SuggestionSpan
import android.view.inputmethod.InputConnection

/**
 * The originals of corrected words, as the text itself keeps them: apps that take styled text hold
 * on to the span each correction is written with, long after [AutoCorrections] forgot it.
 */
internal object CorrectionSpans {
    /** The correction the cursor, at [at], is on or beside. */
    fun at(ic: InputConnection, at: Int): AutoCorrections.Record? {
        val before = ic.getTextBeforeCursor(WINDOW, InputConnection.GET_TEXT_WITH_STYLES) ?: return null
        val after = ic.getTextAfterCursor(WINDOW, InputConnection.GET_TEXT_WITH_STYLES) ?: return null
        val left = spanIn(before) { _, end -> end == before.length }
        val right = spanIn(after) { start, _ -> start == 0 }
        val original = originalOf(left ?: right ?: return null) ?: return null
        // On either side of the cursor there may be a correction of its own.
        val beforeLen = if (left != null) before.length - (before as Spanned).getSpanStart(left) else 0
        val afterLen = if (right != null && originalOf(right) == original) (after as Spanned).getSpanEnd(right) else 0
        val word = before.takeLast(beforeLen).toString() + after.take(afterLen)
        val glued = before.dropLast(beforeLen).lastOrNull()?.isLetterOrDigit() == true ||
            after.drop(afterLen).firstOrNull()?.isLetterOrDigit() == true
        if (glued || word.isEmpty() || word == original) return null
        val prevWord = TextScan.previousWord(before.toString(), beforeLen)
        return AutoCorrections.Record(original, word, prevWord, separator = "", start = at - beforeLen, end = at + afterLen)
    }

    /** Whether the word at the cursor is underlined as wrong: a tap on it opens the app's own menu, which has the original too. */
    fun hasMenu(ic: InputConnection): Boolean = listOfNotNull(
        ic.getTextBeforeCursor(1, InputConnection.GET_TEXT_WITH_STYLES), ic.getTextAfterCursor(1, InputConnection.GET_TEXT_WITH_STYLES)
    ).any { text ->
        (text as? Spanned)?.getSpans(0, text.length, SuggestionSpan::class.java).orEmpty().any { it.flags and OPENS_MENU != 0 }
    }

    private fun spanIn(text: CharSequence, touches: (start: Int, end: Int) -> Boolean): SuggestionSpan? {
        val spanned = text as? Spanned ?: return null
        return spanned.getSpans(0, spanned.length, SuggestionSpan::class.java).firstOrNull {
            it.flags and SuggestionSpan.FLAG_AUTO_CORRECTION != 0 && touches(spanned.getSpanStart(it), spanned.getSpanEnd(it))
        }
    }

    private fun originalOf(span: SuggestionSpan): String? = span.suggestions.firstOrNull()?.takeIf { it.isNotEmpty() }

    private const val WINDOW = 64
    private const val OPENS_MENU = SuggestionSpan.FLAG_EASY_CORRECT or SuggestionSpan.FLAG_MISSPELLED
}
