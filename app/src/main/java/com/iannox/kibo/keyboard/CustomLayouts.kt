package com.iannox.kibo.keyboard

import android.content.Context
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.words.Languages

/** The symbols and letters the user moved to other keys, where a key taken by another trades places with it, and the signs chosen for holding one. */
object CustomLayouts {
    const val DEFAULT_SYM1_CHARS = "@#€_&-+()/*\"':;!?,."
    const val DEFAULT_SYM2_CHARS = "~`|•√π÷×§Δ£¢$¥^°={}\\%©®™✓[]<>"

    /** Beside the digits of the numpad: see [KeyRows.numpad]. */
    const val DEFAULT_NUMPAD_SIGNS = "-,."
    /** In the fields for phone numbers, whatever the user chose. */
    const val PHONE_SIGNS = "+*#"

    private const val KEY_SYM1_CHARS = "custom_sym1_chars_v1"
    private const val KEY_SYM2_CHARS = "custom_sym2_chars_v1"
    private const val KEY_NUMPAD_SIGNS = "custom_numpad_signs_v1"
    internal const val KEY_HELD_SIGNS = "custom_held_signs_v1"
    /** As many as fit over a key. */
    const val MAX_HELD_SIGNS = 10
    private const val KEY_LEGACY_LETTERS = "custom_letter_chars_v1"

    private fun letterRowsKey(lang: String) = "letter_rows_$lang"

    private val places = listOf(KEY_SYM1_CHARS, KEY_SYM2_CHARS, KEY_NUMPAD_SIGNS, KEY_LEGACY_LETTERS) + Languages.SUPPORTED.map(::letterRowsKey)

    /** Every preference the layouts are stored in. */
    internal val storedIn: List<String> = places + KEY_HELD_SIGNS

    fun sym1Chars(context: Context): String = symbols(context, KEY_SYM1_CHARS, DEFAULT_SYM1_CHARS)

    fun sym2Chars(context: Context): String = symbols(context, KEY_SYM2_CHARS, DEFAULT_SYM2_CHARS)

    fun numpadSigns(context: Context): String = symbols(context, KEY_NUMPAD_SIGNS, DEFAULT_NUMPAD_SIGNS)

    // Before 0.9.4 each page had one key less: a page stored then no longer fits the keys.
    private fun symbols(context: Context, key: String, default: String): String =
        KiboPrefs.prefs(context).getString(key, null)?.takeIf { it.length == default.length } ?: default

    /** The letter rows the keyboard shows for [lang]. */
    fun letterRows(context: Context, lang: String): List<String> {
        migrateLegacyLetters(context)
        return KeyboardLayouts.decodeRows(KiboPrefs.prefs(context).getString(letterRowsKey(lang), null))
            ?: KeyboardLayouts.defaultLetterRows(lang)
    }

    /**
     * Before layouts were per language, one 26-letter order applied everywhere: it becomes the
     * layout of every 26-letter language, so it keeps working and travels with exports.
     */
    internal fun migrateLegacyLetters(context: Context) {
        val sp = KiboPrefs.prefs(context)
        val legacy = sp.getString(KEY_LEGACY_LETTERS, null) ?: return
        val editor = sp.edit().remove(KEY_LEGACY_LETTERS)
        if (legacy.length == 26) {
            val qwerty = KeyboardLayouts.defaultLetterRows("EN")
            val rows = listOf(legacy.substring(0, 10), legacy.substring(10, 19), legacy.substring(19))
            KeyboardLayouts.decodeRows(KeyboardLayouts.encodeRows(rows))?.let { valid ->
                for (lang in Languages.SUPPORTED) {
                    // The old single layout was edited from QWERTY, so only QWERTY languages inherit it.
                    if (KeyboardLayouts.defaultLetterRows(lang) == qwerty && !sp.contains(letterRowsKey(lang))) {
                        editor.putString(letterRowsKey(lang), KeyboardLayouts.encodeRows(valid))
                    }
                }
            }
        }
        editor.apply()
    }

    fun copyLetterRows(context: Context, from: String, to: Collection<String>) {
        val encoded = KeyboardLayouts.encodeRows(letterRows(context, from))
        KiboPrefs.prefs(context).edit().apply { to.forEach { putString(letterRowsKey(it), encoded) } }.apply()
    }

    fun assignSymbol(context: Context, page: Int, slotIndex: Int, newChar: Char) {
        val s1 = sym1Chars(context).toCharArray()
        val s2 = sym2Chars(context).toCharArray()
        val targetArr = if (page == 1) s1 else s2
        if (slotIndex !in targetArr.indices) return
        val oldChar = targetArr[slotIndex]
        if (oldChar == newChar) return

        val idxInS1 = s1.indexOf(newChar)
        val idxInS2 = s2.indexOf(newChar)
        if (idxInS1 != -1) {
            s1[idxInS1] = oldChar
        } else if (idxInS2 != -1) {
            s2[idxInS2] = oldChar
        }
        targetArr[slotIndex] = newChar

        KiboPrefs.prefs(context).edit()
            .putString(KEY_SYM1_CHARS, String(s1))
            .putString(KEY_SYM2_CHARS, String(s2))
            .apply()
    }

    /** Only among themselves: the symbol pages keep theirs. */
    fun assignNumpadSign(context: Context, slotIndex: Int, newChar: Char) {
        val signs = numpadSigns(context).toCharArray()
        if (slotIndex !in signs.indices) return
        val taken = signs.indexOf(newChar)
        if (taken != -1) signs[taken] = signs[slotIndex]
        signs[slotIndex] = newChar
        KiboPrefs.prefs(context).edit().putString(KEY_NUMPAD_SIGNS, String(signs)).apply()
    }

    fun assignLetter(context: Context, lang: String, slotIndex: Int, newChar: Char) {
        val rows = KeyboardLayouts.swapLetter(letterRows(context, lang), slotIndex, newChar)
        KiboPrefs.prefs(context).edit().putString(letterRowsKey(lang), KeyboardLayouts.encodeRows(rows)).apply()
    }

    /** Whether some key is not in the place it has from the start. */
    fun movesKeys(context: Context): Boolean =
        sym1Chars(context) != DEFAULT_SYM1_CHARS || sym2Chars(context) != DEFAULT_SYM2_CHARS || numpadSigns(context) != DEFAULT_NUMPAD_SIGNS ||
            Languages.SUPPORTED.any { letterRows(context, it) != KeyboardLayouts.defaultLetterRows(it) }

    /** Puts every key back in its place. */
    fun reset(context: Context) {
        KiboPrefs.prefs(context).edit().apply { places.forEach(::remove) }.apply()
    }

    /** What holding a letter, a digit or a symbol offers, by its code, for the keys the user chose it for. */
    fun heldSigns(context: Context): Map<Int, List<String>> =
        KiboPrefs.prefs(context).getString(KEY_HELD_SIGNS, null).orEmpty().split(ENTRY_SEP).filter { it.isNotEmpty() }.associate { entry ->
            val signs = entry.split(SEP)
            signs[0].codePointAt(0) to signs.drop(1).filter { it.isNotEmpty() }.take(MAX_HELD_SIGNS)
        }

    /** Those of the keyboard again if [signs] is null; an empty list offers nothing. */
    fun setHeldSigns(context: Context, key: Char, signs: List<String>?) {
        val all = heldSigns(context).toMutableMap()
        if (signs == null) all.remove(key.code) else all[key.code] = signs
        KiboPrefs.prefs(context).edit().putString(
            KEY_HELD_SIGNS, all.entries.joinToString(ENTRY_SEP) { (code, chosen) -> (listOf(code.toChar().toString()) + chosen).joinToString(SEP) }
        ).apply()
    }
}
