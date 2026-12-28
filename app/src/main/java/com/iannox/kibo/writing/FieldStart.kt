package com.iannox.kibo.writing

import android.view.inputmethod.EditorInfo

/** What a field that starts has to do with the one before it. */
internal class FieldStart(
    /** It may only be starting over, or getting the focus back. */
    val sameField: Boolean,
    /** The same, for the same kind of text. */
    val unchanged: Boolean,
    /** And with the same text in it. */
    val sameText: Boolean,
    /** While the screen turns the field starts once more with nobody there: it is followed again once it answers. */
    val silent: Boolean,
    val restarting: Boolean
) {
    /**
     * Some web pages and apps start their field over at every letter: beginning anew each time
     * would let go of the keys held, the page and caps lock.
     */
    val goesOn get() = restarting && sameText && !silent
}

internal class FieldStarts {
    private var lastField: Pair<String?, Int?>? = null
    private var lastType: Pair<Int?, Int?>? = null

    /** [before] is the character before the cursor, null when the field does not answer. */
    fun next(info: EditorInfo?, before: CharSequence?, restarting: Boolean): FieldStart {
        val field = info?.packageName to info?.fieldId
        val type = info?.inputType to info?.imeOptions
        val sameField = field == lastField
        val unchanged = sameField && type == lastType
        lastField = field
        lastType = type
        // An emptied field is a new text.
        val sameText = unchanged && before?.isEmpty() != true
        return FieldStart(sameField, unchanged, sameText, silent = sameText && before == null, restarting)
    }

    /** The next one is to be set up anew, whichever it is. */
    fun forgetType() {
        lastType = null
    }
}
