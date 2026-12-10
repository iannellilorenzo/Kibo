package com.iannox.kibo

/** How keys typed into the emoji search change its query. */
internal object EmojiQuery {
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
            KrustBridge.ACTION_ENTER -> return Edit.DONE
            else -> return Edit.IGNORED
        }
        return Edit.CHANGED
    }
}
