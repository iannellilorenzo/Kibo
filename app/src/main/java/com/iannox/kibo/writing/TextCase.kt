package com.iannox.kibo.writing

import com.iannox.kibo.KrustBridge

/**
 * The cases Shift puts text in. It always stays as long as it was, so that the selection still fits
 * it: "ß" is left as it is rather than become "SS".
 */
internal object TextCase {

    /** Selected [text] in its next case, as on Gboard: ciao a te, Ciao A Te, CIAO A TE, and around. Null if it has none. */
    fun next(text: String): String? {
        val lower = lower(text)
        val upper = upper(text)
        return when (text) {
            upper -> lower.takeIf { it != upper }
            capitalized(lower) -> upper
            lower -> capitalized(lower)
            else -> lower
        }
    }

    /**
     * [word] in the case of [shiftState]. If it is in it already, Shift is there to take its
     * capitals away. Null where nothing would change.
     */
    fun forShift(word: String, shiftState: Int): String? {
        val lower = lower(word)
        val asked = when (shiftState) {
            KrustBridge.SHIFT_CAPS -> upper(word)
            KrustBridge.SHIFT_OFF -> lower
            else -> capitalized(lower)
        }
        return listOf(asked, lower).firstOrNull { it != word }
    }

    /** [word] in the case [example] is in. */
    fun like(example: String, word: String): String = when (example) {
        lower(example) -> lower(word)
        upper(example) -> upper(word)
        else -> capitalized(lower(word))
    }

    private fun lower(text: String) = String(CharArray(text.length) { text[it].lowercaseChar() })

    private fun upper(text: String) = String(CharArray(text.length) { text[it].uppercaseChar() })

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
