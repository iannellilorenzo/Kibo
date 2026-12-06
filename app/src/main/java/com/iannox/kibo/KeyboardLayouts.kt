package com.iannox.kibo

import java.util.Locale

/**
 * Per-language letter layout and long-press keys, shared by the keyboard and its Settings preview.
 * Long-press lists follow Gboard, which uses the AOSP LatinIME more-keys tables.
 */
object KeyboardLayouts {

    private val TOP_ROW_DIGITS = mapOf(
        'q' to '1', 'w' to '2', 'e' to '3', 'r' to '4', 't' to '5',
        'y' to '6', 'u' to '7', 'i' to '8', 'o' to '9', 'p' to '0'
    )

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
        )
    )

    /** Letter rows for [lang] from the user's 26-letter order; Spanish ends the middle row with ñ. */
    fun letterRows(lang: String, letters: String): List<String> = listOf(
        letters.substring(0, 10),
        letters.substring(10, 19) + if (lang == "ES") "ñ" else "",
        letters.substring(19, 26)
    )

    /** Long-press keys for a letter, its top-row digit first as on Gboard; null for non-letters. */
    fun letterAlternates(code: Int, lang: String, upper: Boolean): String? {
        val ch = code.toChar().lowercaseChar()
        if (ch !in 'a'..'z') return null
        val accents = LANGUAGE_ACCENTS[lang]?.get(ch) ?: DEFAULT_ACCENTS[ch].orEmpty()
        val cased = if (upper) String(CharArray(accents.length) { accents[it].uppercaseChar() }) else accents
        return TOP_ROW_DIGITS[ch]?.toString().orEmpty() + cased
    }

    /** The language's own name for the space bar, e.g. "Italiano". */
    fun spaceLabel(lang: String): String {
        val locale = Locale.forLanguageTag(lang.lowercase())
        return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
    }
}
