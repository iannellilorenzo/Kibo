package com.iannox.kibo.writing

import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** The two ends of the selection in the whole text, in order; the same one twice for a cursor. */
internal data class TextSelection(val start: Int, val end: Int) {
    val cursor: Int? get() = start.takeIf { it == end }

    companion object {
        private const val WINDOW = 2048

        /**
         * Where [ic] has its selection, or null when there is no telling. Not every field says: then
         * the text before it tells, if all of it was handed over, and else [followed], where the
         * edits and the app's reports since have left it.
         */
        fun of(
            ic: InputConnection,
            followed: TextSelection?,
            extracted: ExtractedText? = ic.getExtractedText(ExtractedTextRequest(), 0)
        ): TextSelection? {
            if (extracted != null && extracted.selectionStart >= 0 && extracted.selectionEnd >= 0) {
                // Only a part of a long text may come, and the user may have dragged the ends across.
                val a = extracted.startOffset + extracted.selectionStart
                val b = extracted.startOffset + extracted.selectionEnd
                return TextSelection(minOf(a, b), maxOf(a, b))
            }
            val before = ic.getTextBeforeCursor(WINDOW, 0)?.length
            if (before == null || before >= WINDOW) return followed
            return TextSelection(before, before + (ic.getSelectedText(0)?.length ?: 0))
        }
    }
}
