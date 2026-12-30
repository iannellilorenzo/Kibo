package com.iannox.kibo.bar

import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.stickers.StickerWords


/** What the suggestion bar offers, and how it stands out. */
internal object SuggestionSettings : SettingsArea() {
    val SUGGESTIONS_ENABLED = bool("suggestions_enabled", true, SettingsGroup.TYPING)

    /** Whether what a correction just took away stays in the suggestion bar, to be put back at a tap. */
    val UNDO_IN_BAR = bool("undo_in_bar", true, SettingsGroup.TYPING)

    const val NEXT_WORDS_NEVER = 0
    const val NEXT_WORDS_OWN = 1
    const val NEXT_WORDS_EVERYONES = 2

    /** Which words are offered after a space: none, those the user wrote there before, or those people usually do too. */
    val NEXT_WORDS = int("next_words", NEXT_WORDS_EVERYONES, NEXT_WORDS_NEVER..NEXT_WORDS_EVERYONES, SettingsGroup.TYPING)

    const val HOLD_SHOWS_MORE = 0
    const val HOLD_REMOVES = 1
    const val HOLD_OPENS_MENU = 2

    /** What holding a suggestion does. Dragging it up does the same, but for the menu: it shows more words at once. */
    val SUGGESTION_HOLD = int("suggestion_hold", HOLD_OPENS_MENU, HOLD_SHOWS_MORE..HOLD_OPENS_MENU, SettingsGroup.TYPING)

    /** Whether logins and codes from the password manager show in the suggestion bar. */
    val INLINE_AUTOFILL = bool("inline_autofill", true, SettingsGroup.TYPING)

    /** Whether a word that names an emoji offers it in the suggestion bar. */
    val EMOJI_SUGGESTIONS = bool("emoji_suggestions", true, SettingsGroup.EMOJI)

    /** Whether they stay after the word's space, until the next word. */
    val EMOJI_AFTER_SPACE = bool("emoji_after_space", true, SettingsGroup.EMOJI)

    /** Whether a colon and the start of an emoji's name offer it in the suggestion bar, to take their place. */
    val EMOJI_BY_NAME = bool("emoji_by_name", true, SettingsGroup.EMOJI)

    /** Whether a second colon, after the name, writes the emoji in the middle of the bar. */
    val EMOJI_CLOSING_COLON = bool("emoji_closing_colon", true, SettingsGroup.EMOJI)

    /** Whether the [StickerWords] offer their stickers in the suggestion bar. */
    val STICKER_SUGGESTIONS = bool("sticker_suggestions", true, SettingsGroup.STICKERS)

    /** Whether a colon and the start of one of those words offer them too, to take their place. */
    val STICKER_BY_NAME = bool("sticker_by_name", true, SettingsGroup.STICKERS)

    /** Whether such a sticker goes in place of its word, when nothing else is written. */
    val STICKER_REPLACES_WORD = bool("sticker_replaces_word", true, SettingsGroup.STICKERS)

    const val SUGGESTION_HIGHLIGHT_BOLD = 0
    const val SUGGESTION_HIGHLIGHT_ACCENT = 1
    const val DEFAULT_SUGGESTION_ACCENT_COLOR = 0xFF4F8EF7.toInt()

    val SUGGESTION_HIGHLIGHT_MODE = int(
        "suggestion_highlight_mode",
        SUGGESTION_HIGHLIGHT_BOLD,
        SUGGESTION_HIGHLIGHT_BOLD..SUGGESTION_HIGHLIGHT_ACCENT,
        SettingsGroup.TYPING
    )

    val SUGGESTION_ACCENT_COLOR = int(
        "suggestion_accent_color",
        DEFAULT_SUGGESTION_ACCENT_COLOR,
        group = SettingsGroup.TYPING
    )
}
