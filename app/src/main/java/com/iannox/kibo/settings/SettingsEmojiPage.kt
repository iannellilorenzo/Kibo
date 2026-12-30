package com.iannox.kibo.settings

import android.app.AlertDialog
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.DARK_SWATCH_COLORS
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.emoji.EmojiSettings
import com.iannox.kibo.emoji.EmojiWords
import com.iannox.kibo.emoji.askEmoji
import com.iannox.kibo.emoji.askEmojiWords
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.setTreeEnabled
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.titledSection

internal fun SettingsActivity.createEmojiCard(): SettingsCard {
    val rows = DependentRows()
    val categoryHint = subsectionSubtitle()
    val categorySwatches = settingSwatches(R.string.emoji_category_color, R.string.emoji_tab_color, EmojiSettings.EMOJI_TAB_COLOR)

    fun refreshRows() {
        val themed = ThemeSettings.everyThemeSetsAccent(this)
        categoryHint.text = getString(if (themed) R.string.color_from_theme else R.string.emoji_tab_color_desc)
        categorySwatches.setTreeEnabled(!themed)
        rows.refresh()
    }

    return lockableCard(
        title = R.string.page_emoji,
        body = column {
            addGroup(createEmojiKeySection())
            addGroup(rows.ofSuggestionBar(this@createEmojiCard, switchRow(
                R.string.emoji_suggestions, R.string.emoji_suggestions_desc, SuggestionSettings.EMOJI_SUGGESTIONS
            ) { rows.refresh() }))
            fun addByWord(row: View) =
                addGroup(rows.ofSuggestionBar(this@createEmojiCard, row) { SuggestionSettings.EMOJI_SUGGESTIONS.get(this@createEmojiCard) })
            addByWord(switchRow(R.string.emoji_after_space, R.string.emoji_after_space_desc, SuggestionSettings.EMOJI_AFTER_SPACE))
            addByWord(switchRow(R.string.emoji_picked_first, R.string.emoji_picked_first_desc, EmojiSettings.EMOJI_PICKED_FIRST))
            addGroup(rows.ofSuggestionBar(this@createEmojiCard, switchRow(
                R.string.emoji_by_name, R.string.emoji_by_name_desc, SuggestionSettings.EMOJI_BY_NAME
            ) { rows.refresh() }))
            fun addByName(row: View) =
                addGroup(rows.ofSuggestionBar(this@createEmojiCard, row) { SuggestionSettings.EMOJI_BY_NAME.get(this@createEmojiCard) })
            addByName(switchRow(R.string.emoji_closing_colon, R.string.emoji_closing_colon_desc, SuggestionSettings.EMOJI_CLOSING_COLON))
            addByName(switchRow(R.string.emoji_names_learned, R.string.emoji_names_learned_desc, EmojiSettings.EMOJI_NAMES_LEARNED))

            addGroup(createEmojiWordsRow())

            addHeading(R.string.section_panel)
            addGroup(switchRow(R.string.emoji_favorites, R.string.emoji_favorites_desc, EmojiSettings.EMOJI_FAVORITES_ROW))
            addGroup(choiceSection(
                R.string.emoji_recent_rows, R.string.emoji_recent_rows_desc, EmojiSettings.EMOJI_RECENT_ROWS,
                1 to R.string.emoji_recent_one,
                2 to R.string.emoji_recent_two,
                EmojiSettings.RECENT_ALL to R.string.emoji_recent_all,
                topDp = 0
            ))
            addGroup(switchRow(R.string.emoji_mix, R.string.emoji_mix_desc, EmojiSettings.EMOJI_MIX))
            addGroup(switchRow(R.string.emoji_stickers_switch, R.string.emoji_stickers_switch_desc, EmojiSettings.EMOJI_STICKERS_SWITCH))
            addGroup(choiceSection(
                R.string.emoji_tabs, R.string.emoji_tabs_desc, EmojiSettings.EMOJI_TABS,
                EmojiSettings.TABS_WIDE to R.string.emoji_tabs_wide,
                EmojiSettings.TABS_ALL_IN_SIGHT to R.string.emoji_tabs_all,
                topDp = 0
            ))
            addGroup(createSkinToneSection())

            addHeading(R.string.section_colors)
            addGroup(titledSection(R.string.emoji_category_color, categoryHint, categorySwatches, bottomDp = 4))
            addGroup(titledSection(
                R.string.emoji_abc_key_color, R.string.emoji_abc_key_color_desc,
                settingSwatches(R.string.emoji_abc_key_color, R.string.abc_key_color, EmojiSettings.EMOJI_ABC_COLOR, DARK_SWATCH_COLORS, orAsTheme = true),
                bottomDp = 4
            ))
        },
        group = SettingsGroup.EMOJI,
        refreshRows = ::refreshRows
    )
}

private fun SettingsActivity.createEmojiKeySection() = choiceSection(
    R.string.emoji_key, R.string.emoji_key_desc, KeyboardSettings.EMOJI_KEY_PLACEMENT,
    KeyboardSettings.EMOJI_KEY_COMMA to R.string.emoji_key_comma,
    KeyboardSettings.EMOJI_KEY_OWN to R.string.emoji_key_own,
    KeyboardSettings.EMOJI_KEY_NONE to R.string.emoji_key_none
)

private fun SettingsActivity.createEmojiWordsRow(): View {
    fun edit(emoji: String) = askEmojiWords(emoji) { settingRowRefreshers.forEach { it() } }
    fun addNew() = askEmoji(R.string.emoji_words_pick, onPick = ::edit)
    fun written() = EmojiWords.written(this).map { (emoji, words) -> "$emoji  ${words.joinToString(", ")}" }
    return tapRow(R.string.emoji_words, { written().joinToString("\n").ifEmpty { getString(R.string.emoji_words_none) } }) {
        val emoji = EmojiWords.written(this).keys.toList()
        if (emoji.isEmpty()) return@tapRow addNew()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.emoji_words))
            .setItems(written().toTypedArray()) { _, i -> edit(emoji[i]) }
            .setPositiveButton(getString(R.string.emoji_words_pick)) { _, _ -> addNew() }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }
}

private fun SettingsActivity.createSkinToneSection() = titledSection(
    R.string.default_skin_tone, R.string.default_skin_tone_desc,
    segmentedSelector(
        R.string.default_skin_tone, EmojiSettings.EMOJI_DEFAULT_TONE,
        listOf("", "🏻", "🏼", "🏽", "🏾", "🏿").mapIndexed { tone, modifier -> tone to "👋$modifier" }
    ),
    bottomDp = 6
)
