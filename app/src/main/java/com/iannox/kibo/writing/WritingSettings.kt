package com.iannox.kibo.writing

import android.content.Context
import com.iannox.kibo.EngineSettings
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup

/** What Kibo corrects, completes and offers for the text being written. */
internal object WritingSettings : SettingsArea() {
    val AUTO_CORRECT_ENABLED = bool("auto_correct_enabled", true, SettingsGroup.TYPING)

    const val LISTS_NEVER = 0
    const val LISTS_BULLETS = 1
    const val LISTS_NUMBERS_TOO = 2

    /** Which lists Enter goes on with, see [ListLines]. */
    val LISTS = int("lists", LISTS_NUMBERS_TOO, LISTS_NEVER..LISTS_NUMBERS_TOO, SettingsGroup.TYPING)

    /** Which buttons of [TextLines] selected lines get. */
    val LINES = TextLines.Action.entries.associateWith { bool("lines_${it.name.lowercase()}", true, SettingsGroup.HELPERS) }

    /** Whether selected text gets buttons for bold, italic and strikethrough, where [TextFormat] knows the app. */
    val QUICK_FORMAT = bool("quick_format", true, SettingsGroup.HELPERS)

    /** Whether selected text can be put in letters of [FancyText]. */
    val FANCY_TEXT = bool("fancy_text", true, SettingsGroup.HELPERS)

    /** Whether text an app lost or emptied can be put back, see [TextRecovery]. */
    val TEXT_RECOVERY = bool("text_recovery", true, SettingsGroup.TYPING)

    /** Whether Shift, pressed on a word, offers it in another case in the suggestion bar. */
    val SHIFT_WORD_CASE = bool("shift_word_case", true, SettingsGroup.HELPERS)

    internal val KEY_AUTO_PAIRS = kept("auto_pairs", SettingsGroup.TYPING)

    /** Brackets and quotes the keyboard can close for you, each as its opening and closing character. */
    val AUTO_PAIRS = listOf("()", "[]", "{}", "<>", "\"\"", "«»", "“”", "``")

    // "<" is as often "less than" and a straight quote as often an inch mark: they start off.
    private const val DEFAULT_AUTO_PAIR_OPENERS = "([{«“"

    val DEFAULT_AUTO_PAIRS = AUTO_PAIRS.filter { it[0] in DEFAULT_AUTO_PAIR_OPENERS }

    /** The pairs from [AUTO_PAIRS] that are on. */
    fun getAutoPairs(context: Context): List<String> {
        val openers = KiboPrefs.prefs(context).getString(KEY_AUTO_PAIRS, DEFAULT_AUTO_PAIR_OPENERS).orEmpty()
        return AUTO_PAIRS.filter { it[0] in openers }
    }

    fun setAutoPairEnabled(context: Context, pair: String, enabled: Boolean) =
        setAutoPairs(context, getAutoPairs(context).let { if (enabled) it + pair else it - pair })

    fun setAutoPairs(context: Context, pairs: List<String>) =
        KiboPrefs.prefs(context).edit().putString(KEY_AUTO_PAIRS, pairs.joinToString("") { it.take(1) }).apply()

    /** Whether the letters come back once an opening bracket or quote has its closing one too. */
    val PAIR_TO_LETTERS = bool("pair_to_letters", true, SettingsGroup.TYPING)

    val UNDO_AUTOCORRECT = bool("undo_autocorrect_backspace", true, SettingsGroup.TYPING)

    const val CORRECTION_MENU = 0
    const val CORRECTION_IN_BAR = 1
    const val CORRECTION_BOTH = 2

    /** Where a tap on a corrected word offers what was typed. */
    val CORRECTION_TAP = int("correction_tap", CORRECTION_MENU, CORRECTION_MENU..CORRECTION_BOTH, SettingsGroup.TYPING)

    /** Whether a word typed right before a swipe is auto-corrected as Space would do. */
    val CORRECT_BEFORE_GLIDE = bool("correct_before_glide", true, SettingsGroup.TYPING)

    /** Whether letters typed without a space may be suggested, and corrected, as two words. */
    val SPLIT_WORDS = bool(
        "split_words",
        true,
        SettingsGroup.TYPING,
        onChange = { _, enabled -> KrustBridge.safeSetSplitWords(enabled) }
    )

    /** Whether what is picked from the suggestion bar brings the space after it. */
    val SPACE_AFTER_PICK = bool("space_after_pick", true, SettingsGroup.TYPING)

    /** Whether a swiped word is parted by itself from the words beside it. */
    val SPACE_AROUND_GLIDE = bool("space_around_glide", true, SettingsGroup.TYPING)

    val DOUBLE_SPACE_PERIOD = bool("double_space_period", true, SettingsGroup.TYPING)

    val AUTO_CAPS = bool("auto_caps", false, SettingsGroup.TYPING, onChange = { context, _ -> EngineSettings.sync(context) })
}
