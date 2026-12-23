package com.iannox.kibo

/** The cases Shift takes selected text through, as on Gboard: ciao a te, Ciao A Te, CIAO A TE, and around. */
internal object TextCase {

    /**
     * [text] in its next case, or null if it has no letter with two. Always as long as [text], so
     * that the selection still fits it: "ß" stays as it is rather than become "SS".
     */
    fun next(text: String): String? {
        val lower = text.map { it.lowercaseChar() }.joinToString("")
        val upper = text.map { it.uppercaseChar() }.joinToString("")
        return when (text) {
            upper -> lower.takeIf { it != upper }
            capitalized(lower) -> upper
            lower -> capitalized(lower)
            else -> lower
        }
    }

    /** Each word's first letter, the one after an apostrophe not being one: "Don't", "L'ho". */
    private fun capitalized(lower: String): String {
        var inWord = false
        return buildString(lower.length) {
            for (c in lower) {
                append(if (inWord) c else c.uppercaseChar())
                inWord = c.isLetterOrDigit() || inWord && c in TextScan.APOSTROPHES
            }
        }
    }
}
