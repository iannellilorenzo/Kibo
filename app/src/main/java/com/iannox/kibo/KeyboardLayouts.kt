package com.iannox.kibo

import java.util.Locale

/**
 * Per-language letter layout and long-press keys, shared by the keyboard and its Settings preview.
 * Long-press lists follow Gboard, which uses the AOSP LatinIME more-keys tables.
 */
object KeyboardLayouts {

    private val DEFAULT_ACCENTS = mapOf(
        'a' to "àáâäæãåā", 'c' to "ç", 'e' to "èéêëē", 'i' to "îïíīì",
        'n' to "ñ", 'o' to "ôöòóœøōõ", 's' to "ß", 'u' to "ûüùúū"
    )

    // Languages override single letters; the rest fall back to DEFAULT_ACCENTS, as in LatinIME.
    private val LANGUAGE_ACCENTS = mapOf(
        "IT" to mapOf(
            'a' to "àáâäæãåāª", 'e' to "èéêëęėē", 'i' to "ìíîïįī",
            'o' to "òóôöõœøōº", 'u' to "ùúûüū"
        ),
        "ES" to mapOf(
            'a' to "áàäâãåąæāª", 'c' to "çćč", 'e' to "éèëêęėē", 'i' to "íïìîįī",
            'n' to "ñń", 'o' to "óòöôõøœōº", 'u' to "úüùûū"
        ),
        "DE" to mapOf(
            'a' to "äâàáæãåā", 'e' to "éèêëė", 'o' to "öôòóõœøō", 's' to "ßśš",
            'u' to "üûùúū", 'n' to "ñń"
        ),
        "FR" to mapOf(
            'a' to "àâæáäãåāª", 'c' to "çćč", 'e' to "éèêëęėē", 'i' to "îïìíįī",
            'n' to "ñń", 'o' to "ôœöòóõøōº", 'u' to "ùûüúū", 'y' to "ÿ"
        )
    )

    private const val MAX_ROW_KEYS = 12

    /**
     * Gboard's letter rows for [lang]: QWERTY with ñ in Spanish, QWERTZ in German, AZERTY in French
     * with the apostrophe its elisions need ("l'", "j'", "c'est").
     */
    fun defaultLetterRows(lang: String): List<String> = when (lang) {
        "ES" -> listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm")
        "DE" -> listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm")
        "FR" -> listOf("azertyuiop", "qsdfghjklm", "wxcvbn'")
        else -> listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    }

    fun encodeRows(rows: List<String>): String = rows.joinToString("\n")

    /** What a letter-row key may hold: a letter, or the apostrophe that belongs inside words. */
    fun isLetterKey(ch: Char): Boolean = ch.isLetter() || ch == '\''

    /** Stored rows, or null when they are not three non-empty rows of distinct lowercase letter keys. */
    fun decodeRows(raw: String?): List<String>? {
        val rows = raw?.split('\n') ?: return null
        if (rows.size != 3 || rows.any { it.isEmpty() || it.length > MAX_ROW_KEYS }) return null
        val letters = rows.joinToString("")
        if (letters.any { !isLetterKey(it) || it != it.lowercaseChar() }) return null
        return rows.takeIf { letters.toSet().size == letters.length }
    }

    /**
     * Puts [ch] at flat position [slot]; if [ch] is already on the layout the two keys trade
     * places, so every letter stays reachable. Row lengths never change.
     */
    fun swapLetter(rows: List<String>, slot: Int, ch: Char): List<String> {
        val flat = rows.joinToString("").toCharArray()
        val lower = ch.lowercaseChar()
        if (slot !in flat.indices || !isLetterKey(lower) || flat[slot] == lower) return rows
        val existing = flat.indexOf(lower)
        if (existing != -1) flat[existing] = flat[slot]
        flat[slot] = lower
        var start = 0
        return rows.map { row -> String(flat, start, row.length).also { start += row.length } }
    }

    /**
     * Long-press keys for a letter, null for non-letters. As on Gboard the digit comes first and
     * follows the key's place in [topRow], not the letter, so AZERTY's "a" gets the 1.
     */
    fun letterAlternates(code: Int, lang: String, upper: Boolean, topRow: String): String? {
        val ch = code.toChar().lowercaseChar()
        if (ch !in 'a'..'z') return null
        val accents = LANGUAGE_ACCENTS[lang]?.get(ch) ?: DEFAULT_ACCENTS[ch].orEmpty()
        val cased = if (upper) String(CharArray(accents.length) { accents[it].uppercaseChar() }) else accents
        val digit = topRow.indexOf(ch).takeIf { it in 0..9 }?.let { "1234567890"[it].toString() }
        return digit.orEmpty() + cased
    }

    /** The language's own name for the space bar, e.g. "Italiano". */
    fun spaceLabel(lang: String): String {
        val locale = Locale.forLanguageTag(lang.lowercase())
        return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
    }
}
