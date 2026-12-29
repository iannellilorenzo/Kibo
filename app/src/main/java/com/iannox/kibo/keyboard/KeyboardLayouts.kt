package com.iannox.kibo.keyboard

import android.text.InputType
import com.iannox.kibo.words.Languages
import java.text.Normalizer
import java.util.Locale

/** What a field holds, for the keys and corrections that suit it. */
enum class FieldKind {
    TEXT, URL, EMAIL, PASSWORD, PHONE;

    companion object {
        fun of(inputType: Int): FieldKind {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT -> when (variation) {
                    InputType.TYPE_TEXT_VARIATION_PASSWORD,
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                    InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> PASSWORD
                    InputType.TYPE_TEXT_VARIATION_URI -> URL
                    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                    InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> EMAIL
                    else -> TEXT
                }
                InputType.TYPE_CLASS_NUMBER ->
                    if (variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) PASSWORD else TEXT
                InputType.TYPE_CLASS_PHONE -> PHONE
                else -> TEXT
            }
        }
    }
}

/**
 * Per-language letter layout and long-press keys, shared by the keyboard and its Settings preview.
 * Long-press lists follow Gboard, which uses the AOSP LatinIME more-keys tables.
 */
object KeyboardLayouts {

    private val DEFAULT_ACCENTS = mapOf(
        'a' to "àáâäæãåā", 'c' to "ç", 'e' to "èéêëē", 'i' to "îïíīì",
        'n' to "ñ", 'o' to "ôöòóœøōõ", 's' to "ß", 'u' to "ûüùúū"
    )

    // Languages override single letters; the rest fall back to DEFAULT_ACCENTS. Orders are
    // LatinIME's per-locale more keys, so the language's own accent comes first ("è" in Italian).
    private val LANGUAGE_ACCENTS = mapOf(
        "EN" to mapOf(
            'a' to "àáâäæãåā", 'c' to "ç", 'e' to "éèêëē", 'i' to "íîïīì",
            'n' to "ñ", 'o' to "óôöòœøōõ", 's' to "ß", 'u' to "úûüùū"
        ),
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
     * Long-press keys for a letter, null for non-letters: the language's accents, the one picked
     * by just lifting first, then the key's [topRowDigit].
     */
    fun letterAlternates(code: Int, lang: String, upper: Boolean, topRow: String): String? {
        val ch = code.toChar().lowercaseChar()
        if (ch !in 'a'..'z') return null
        val accents = LANGUAGE_ACCENTS[lang]?.get(ch) ?: DEFAULT_ACCENTS[ch].orEmpty()
        val cased = if (upper) String(CharArray(accents.length) { accents[it].uppercaseChar() }) else accents
        return topRowDigit(code, topRow)?.let { cased + it } ?: cased
    }

    /** As [letterAlternates], unless the user chose others for the letter: [held] has them by its code. */
    fun letterSigns(code: Int, lang: String, upper: Boolean, topRow: String, held: Map<Int, List<String>>): List<String>? {
        val ch = code.toChar()
        val chosen = if (ch.isLetter()) held[ch.lowercaseChar().code] else null
        if (chosen == null) return letterAlternates(code, lang, upper, topRow)?.map(Char::toString)
        return if (upper) chosen.map { it.singleOrNull()?.uppercaseChar()?.toString() ?: it } else chosen
    }

    /** Every accented form of [letter] there is to choose from: first those some language offers. */
    fun accentsOf(letter: Char): List<String> {
        val base = baseOf(letter)
        val offered = (LANGUAGE_ACCENTS.values + DEFAULT_ACCENTS).flatMap { it[base].orEmpty().toList() }
        val others = LATIN_ACCENTS.filter { it.isLowerCase() && baseOf(it) == base }
        return (offered + others).distinct().filter { it != letter }.map(Char::toString)
    }

    private val LATIN_ACCENTS = '\u00E0'..'\u024F'

    private fun baseOf(letter: Char) = Normalizer.normalize(letter.toString(), Normalizer.Form.NFD).first()

    /**
     * The key's corner hint: the user's [choice] while this language and layout still offer it,
     * else its [topRowDigit], as on Gboard, else the first long-press key. Null wherever
     * [letterSigns] offers no popup, so a hint never promises a missing key.
     */
    fun letterHint(code: Int, lang: String, upper: Boolean, topRow: String, choice: Char? = null, held: Map<Int, List<String>> = emptyMap()): Char? {
        val alternates = letterSigns(code, lang, upper, topRow, held)?.mapNotNull { it.singleOrNull() } ?: return null
        val picked = choice?.let { c -> alternates.firstOrNull { it.equals(c, ignoreCase = true) } }
        return picked ?: topRowDigit(code, topRow)?.takeIf { it in alternates } ?: alternates.firstOrNull()
    }

    /** The digit a top-row letter offers, by the key's place in [topRow]: AZERTY's "a" gets the 1. */
    private fun topRowDigit(code: Int, topRow: String): Char? =
        topRow.indexOf(code.toChar().lowercaseChar()).takeIf { it in 0..9 }?.let { "1234567890"[it] }

    // English has no single country: its slot goes to .edu, as on Gboard's US layout.
    private val COUNTRY_DOMAINS = mapOf("IT" to ".it", "ES" to ".es", "DE" to ".de", "FR" to ".fr", "EN" to ".edu")

    /**
     * Long-press keys for the period in an address field: domain endings first, the language's
     * country among them, as Gboard offers in a browser's address bar. Null in plain text.
     */
    fun periodAlternates(kind: FieldKind, lang: String): List<String>? {
        val domains = listOf(".com", COUNTRY_DOMAINS[lang] ?: ".eu", ".net", ".org", ".info")
        return when (kind) {
            FieldKind.URL -> domains + listOf("/", ":", "-", "_", "?")
            FieldKind.EMAIL -> domains + listOf("-", "_", "+")
            FieldKind.TEXT, FieldKind.PASSWORD, FieldKind.PHONE -> null
        }
    }

    /** The key left of the space bar: what addresses need most in place of the comma. */
    fun commaKey(kind: FieldKind): Char = when (kind) {
        FieldKind.URL -> '/'
        FieldKind.EMAIL -> '@'
        FieldKind.TEXT, FieldKind.PASSWORD, FieldKind.PHONE -> ','
    }

    // As on Gboard, with the powers and fractions it leaves out: what just lifting picks comes first.
    private val DIGIT_SIGNS = listOf("⁰ⁿ°∅", "¹½⅓¼⅕⅙⅛", "²⅔⅖", "³¾⅗⅜", "⁴⅘", "⁵⅚⅝", "⁶", "⁷⅞", "⁸", "⁹")

    /** Long-press keys for a digit: its power, the fractions that start with it and, if [low], it below the line. Null for the rest. */
    fun digitAlternates(code: Int, low: Boolean): List<String>? {
        if (code !in '0'.code..'9'.code) return null
        val digit = code - '0'.code
        return (DIGIT_SIGNS[digit] + if (low) "₀₁₂₃₄₅₆₇₈₉"[digit].toString() else "").map(Char::toString)
    }

    /** What the signs of a phone number's keypad hold; "," waits and ";" asks before dialing on. */
    fun phoneAlternates(code: Int): List<String>? = when (code) {
        '+'.code -> listOf("-", "(", ")", "/")
        '*'.code -> listOf(",", ";", ".")
        else -> null
    }

    /** The language's own name for the space bar, e.g. "Italiano". */
    fun spaceLabel(lang: String): String {
        val locale = Locale.forLanguageTag(lang.lowercase())
        return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
    }

    /** What the space bar shows for the languages being written: a name, or the codes of several. */
    fun spaceLabel(languages: List<String>, incognito: String? = null): String =
        if (languages.size == 1 && incognito == null) spaceLabel(languages[0])
        else (languages + listOfNotNull(incognito)).joinToString(" · ")
}
