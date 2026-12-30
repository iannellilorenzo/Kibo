package com.iannox.kibo.settings

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.learning.LearningSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.ui.ToggleChip
import com.iannox.kibo.ui.chipRow
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.writing.WritingSettings

internal fun SettingsActivity.createCorrectionCard(): SettingsCard {
    val rows = DependentRows()
    val accentHint = subsectionSubtitle()
    return lockableCard(
        title = R.string.page_typing,
        body = column {
            addHeading(R.string.section_suggestions)
            addSuggestionRows(this, rows, accentHint)
            addHeading(R.string.section_correction)
            addCorrectionRows(this, rows)
            addHeading(R.string.section_while_writing)
            addWritingRows(this, rows)
        },
        group = SettingsGroup.TYPING,
        refreshRows = {
            rows.refresh()
            accentHint.text = getString(when {
                !usesAccent() -> R.string.accent_color_needs_accent
                ThemeSettings.everyThemeSetsAccent(this) -> R.string.color_from_theme
                else -> R.string.accent_color_desc
            })
        }
    )
}

/** What the bar offers, and how the word about to be written stands out in it. */
private fun SettingsActivity.addSuggestionRows(page: LinearLayout, rows: DependentRows, accentHint: TextView) = with(page) {
    addGroup(switchRow(R.string.suggestion_strip, R.string.suggestion_strip_desc, SuggestionSettings.SUGGESTIONS_ENABLED) { rows.refresh() })
    addGroup(rows.ofSuggestionBar(this@addSuggestionRows, choiceSection(
        R.string.next_words, R.string.next_words_desc, SuggestionSettings.NEXT_WORDS,
        SuggestionSettings.NEXT_WORDS_NEVER to R.string.next_words_never,
        SuggestionSettings.NEXT_WORDS_OWN to R.string.next_words_own,
        SuggestionSettings.NEXT_WORDS_EVERYONES to R.string.next_words_everyones
    )))
    addGroup(switchRow(R.string.inline_autofill, R.string.inline_autofill_desc, SuggestionSettings.INLINE_AUTOFILL))
    addMore {
        addGroup(rows.ofSuggestionBar(this@addSuggestionRows, choiceSection(
            R.string.suggestion_hold, R.string.suggestion_hold_desc, SuggestionSettings.SUGGESTION_HOLD,
            SuggestionSettings.HOLD_OPENS_MENU to R.string.suggestion_hold_menu,
            SuggestionSettings.HOLD_SHOWS_MORE to R.string.suggestion_hold_more,
            SuggestionSettings.HOLD_REMOVES to R.string.suggestion_hold_removes
        )))
        addGroup(choiceSection(
            R.string.highlight_style, R.string.highlight_style_desc, SuggestionSettings.SUGGESTION_HIGHLIGHT_MODE,
            SuggestionSettings.SUGGESTION_HIGHLIGHT_BOLD to R.string.highlight_bold,
            SuggestionSettings.SUGGESTION_HIGHLIGHT_ACCENT to R.string.highlight_accent,
            onPick = rows::refresh
        ))
        val swatches = rows.ofSuggestionBar(this@addSuggestionRows, settingSwatches(R.string.replacement_accent_color, R.string.accent_color, SuggestionSettings.SUGGESTION_ACCENT_COLOR)) {
            usesAccent() && !ThemeSettings.everyThemeSetsAccent(context)
        }
        addGroup(titledSection(R.string.replacement_accent_color, accentHint, swatches, bottomDp = 4))
    }
}

/** What happens to a word once written. */
private fun SettingsActivity.addCorrectionRows(page: LinearLayout, rows: DependentRows) = with(page) {
    addGroup(rows.ofSuggestionBar(this@addCorrectionRows, switchRow(R.string.auto_correction, R.string.auto_correction_desc, WritingSettings.AUTO_CORRECT_ENABLED)))
    addGroup(switchRow(R.string.tap_habits, R.string.tap_habits_desc, LearningSettings.TAP_HABITS_LEARNED))
    addGroup(switchRow(R.string.undo_autocorrect, R.string.undo_autocorrect_desc, WritingSettings.UNDO_AUTOCORRECT))
    addGroup(rows.ofSuggestionBar(this@addCorrectionRows, switchRow(R.string.undo_in_bar, R.string.undo_in_bar_desc, SuggestionSettings.UNDO_IN_BAR)))
    addGroup(choiceSection(
        R.string.correction_tap, R.string.correction_tap_desc, WritingSettings.CORRECTION_TAP,
        WritingSettings.CORRECTION_MENU to R.string.correction_tap_menu,
        WritingSettings.CORRECTION_IN_BAR to R.string.correction_tap_bar,
        WritingSettings.CORRECTION_BOTH to R.string.correction_tap_both
    ))
    addMore {
        addGroup(switchRow(R.string.correct_before_glide, R.string.correct_before_glide_desc, WritingSettings.CORRECT_BEFORE_GLIDE))
        addGroup(switchRow(R.string.split_words, R.string.split_words_desc, WritingSettings.SPLIT_WORDS))
        addGroup(createAutocorrectDiagnostics())
    }
}

/** What the keyboard writes by itself. */
private fun SettingsActivity.addWritingRows(page: LinearLayout, rows: DependentRows) = with(page) {
    addGroup(switchRow(R.string.auto_capitalization, R.string.auto_capitalization_desc, WritingSettings.AUTO_CAPS))
    addGroup(
        rows.ofSuggestionBar(this@addWritingRows, switchRow(R.string.space_after_pick, R.string.space_after_pick_desc, WritingSettings.SPACE_AFTER_PICK)),
        switchRow(R.string.space_around_glide, R.string.space_around_glide_desc, WritingSettings.SPACE_AROUND_GLIDE)
    )
    addGroup(switchRow(R.string.double_space_period, R.string.double_space_period_desc, WritingSettings.DOUBLE_SPACE_PERIOD))
    addMore {
        addGroup(createAutoPairSection(), switchRow(R.string.pair_to_letters, R.string.pair_to_letters_desc, WritingSettings.PAIR_TO_LETTERS))
        addGroup(choiceSection(
            R.string.lists, R.string.lists_desc, WritingSettings.LISTS,
            WritingSettings.LISTS_NEVER to R.string.lists_off,
            WritingSettings.LISTS_BULLETS to R.string.lists_bullets,
            WritingSettings.LISTS_NUMBERS_TOO to R.string.lists_numbers
        ))
        addGroup(switchRow(R.string.text_recovery, R.string.text_recovery_desc, WritingSettings.TEXT_RECOVERY))
    }
}

private fun SettingsActivity.usesAccent() =
    SuggestionSettings.SUGGESTION_HIGHLIGHT_MODE.get(this) == SuggestionSettings.SUGGESTION_HIGHLIGHT_ACCENT

/** One chip per pair, each turned on or off by itself. */
private fun SettingsActivity.createAutoPairSection(): View {
    val rows = column()
    fun fill() {
        rows.removeAllViews()
        val chips = WritingSettings.AUTO_PAIRS.map { pair ->
            ToggleChip(
                this,
                label = "${pair[0]} ${pair[1]}",
                description = getString(R.string.close_pair, pair),
                isOn = { pair in WritingSettings.getAutoPairs(this) },
                toggle = { WritingSettings.setAutoPairEnabled(this, pair, pair !in WritingSettings.getAutoPairs(this)) }
            )
        }
        chips.chunked(4) { chipRow(it, perRow = 4) }.forEach(rows::addView)
    }
    fill()
    changeables.add(
        WritingSettings.KEY_AUTO_PAIRS, SettingsGroup.TYPING.name, getString(R.string.auto_pairs), WritingSettings.DEFAULT_AUTO_PAIRS,
        get = { WritingSettings.getAutoPairs(this) },
        show = { it.joinToString("  ").ifEmpty { getString(R.string.gesture_nothing) } },
        pick = {
            WritingSettings.setAutoPairs(this, it)
            fill()
        }
    )
    return titledSection(R.string.auto_pairs, R.string.auto_pairs_desc, rows, bottomDp = 8)
}
