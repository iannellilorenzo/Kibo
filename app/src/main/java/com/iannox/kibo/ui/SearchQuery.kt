package com.iannox.kibo.ui

import com.iannox.kibo.KrustBridge
import java.text.Normalizer

/** How keys typed into a panel's search change its query. */
internal object SearchQuery {
    /** [text] as it is compared: whatever its case and accents. */
    fun fold(text: String): String {
        val lower = text.lowercase()
        if (lower.all { it.code < 0x80 }) return lower
        // No Regex: on Android each use of one takes memory outside the heap, and thousands of words are folded in a row.
        return Normalizer.normalize(lower, Normalizer.Form.NFD).filter { it.category != CharCategory.NON_SPACING_MARK }
    }

    enum class Edit {
        CHANGED,

        /** Enter: the search is over. */
        DONE,

        /** Not a key the search uses, or nothing left to delete. Either way it never reaches the app. */
        IGNORED
    }

    fun edit(query: StringBuilder, action: Int, payload: Int): Edit {
        when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> query.appendCodePoint(payload)
            KrustBridge.ACTION_BACKSPACE -> {
                if (query.isEmpty()) return Edit.IGNORED
                // By code point: a character outside the BMP is two chars, and half of one is not text.
                query.setLength(query.offsetByCodePoints(query.length, -1))
            }
            KrustBridge.ACTION_DELETE_WORD -> query.setLength(0)
            // Too short to choose among its words.
            KrustBridge.ACTION_MARK_WORDS -> if (payload > 0) query.setLength(0) else return Edit.IGNORED
            KrustBridge.ACTION_ENTER -> return Edit.DONE
            else -> return Edit.IGNORED
        }
        return Edit.CHANGED
    }
}
