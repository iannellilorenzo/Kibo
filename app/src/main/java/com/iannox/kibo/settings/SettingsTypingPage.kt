package com.iannox.kibo.settings

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.view.textservice.TextServicesManager
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.answers.AnswerSettings
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.ToggleChip
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.chipRow
import com.iannox.kibo.ui.choiceSection
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.Languages
import com.iannox.kibo.writing.WritingSettings

internal fun SettingsActivity.createCorrectionCard(): View {
    val rows = TypingRows(this)
    return lockableCard(
        title = R.string.page_typing,
        icon = R.drawable.ic_set_typing,
        summary = R.string.page_typing_summary,
        body = column {
            addCorrectionRows(this, rows)
            addGroup(createLanguagesTogetherSection())
            addGroup(createSpellCheckerSection())
            addGroup(
                switchRow(R.string.language_per_app, R.string.language_per_app_desc, LanguageSettings.LANGUAGE_PER_APP),
                createRememberedLanguagesRow()
            )
            addSuggestionRows(this, rows)
            addAnswerRows(this, rows)
            addWritingRows(this, rows)
            addHighlightRows(this, rows)
            addGroup(createAutocorrectDiagnostics())
        },
        group = SettingsGroup.TYPING,
        refreshRows = rows::refresh
    )
}

/** The rows of the page that mean something only while others say so. */
private class TypingRows(private val page: SettingsActivity) {
    private val rows = DependentRows()
    val accentHint = page.subsectionSubtitle()

    fun <V : View> add(row: V, applies: () -> Boolean) = rows.add(row, applies)

    /** Of no use without the suggestion bar. */
    fun <V : View> ofBar(row: V, applies: () -> Boolean = { true }) =
        rows.add(row) { SuggestionSettings.SUGGESTIONS_ENABLED.get(page) && applies() }

    fun refresh() {
        rows.refresh()
        accentHint.text = page.getString(when {
            !page.usesAccent() -> R.string.accent_color_needs_accent
            ThemeSettings.everyThemeSetsAccent(page) -> R.string.color_from_theme
            else -> R.string.accent_color_desc
        })
    }
}

/** What happens to a word once written. */
private fun SettingsActivity.addCorrectionRows(page: LinearLayout, rows: TypingRows) = with(page) {
    addGroup(switchRow(R.string.suggestion_strip, R.string.suggestion_strip_desc, SuggestionSettings.SUGGESTIONS_ENABLED) { rows.refresh() })
    addGroup(rows.ofBar(choiceSection(
        R.string.suggestion_hold, R.string.suggestion_hold_desc, SuggestionSettings.SUGGESTION_HOLD,
        SuggestionSettings.HOLD_SHOWS_MORE to R.string.suggestion_hold_more,
        SuggestionSettings.HOLD_REMOVES to R.string.suggestion_hold_removes
    )))
    addGroup(rows.ofBar(switchRow(R.string.auto_correction, R.string.auto_correction_desc, WritingSettings.AUTO_CORRECT_ENABLED)))
    addGroup(switchRow(R.string.inline_autofill, R.string.inline_autofill_desc, SuggestionSettings.INLINE_AUTOFILL))
    addGroup(switchRow(R.string.undo_autocorrect, R.string.undo_autocorrect_desc, WritingSettings.UNDO_AUTOCORRECT))
    addGroup(switchRow(R.string.text_recovery, R.string.text_recovery_desc, WritingSettings.TEXT_RECOVERY))
    addGroup(switchRow(R.string.correct_before_glide, R.string.correct_before_glide_desc, WritingSettings.CORRECT_BEFORE_GLIDE))
    addGroup(switchRow(R.string.split_words, R.string.split_words_desc, WritingSettings.SPLIT_WORDS))
}

/** What the bar suggests besides words. */
private fun SettingsActivity.addSuggestionRows(page: LinearLayout, rows: TypingRows) = with(page) {
    addGroup(switchRow(R.string.emoji_suggestions, R.string.emoji_suggestions_desc, SuggestionSettings.EMOJI_SUGGESTIONS))
    addGroup(
        rows.ofBar(switchRow(R.string.sticker_suggestions, R.string.sticker_suggestions_desc, SuggestionSettings.STICKER_SUGGESTIONS) { rows.refresh() }),
        rows.ofBar(switchRow(R.string.sticker_replaces_word, R.string.sticker_replaces_word_desc, SuggestionSettings.STICKER_REPLACES_WORD)) {
            SuggestionSettings.STICKER_SUGGESTIONS.get(context)
        }
    )
}

/** What the bar works out from what is written. */
private fun SettingsActivity.addAnswerRows(page: LinearLayout, rows: TypingRows) = with(page) {
    addGroup(rows.ofBar(switchRow(R.string.sums, R.string.sums_desc, AnswerSettings.SUMS)))
    addGroup(rows.ofBar(choiceSection(
        R.string.conversions, R.string.conversions_desc, AnswerSettings.CONVERSIONS,
        AnswerSettings.CONVERT_NOTHING to R.string.conversions_off,
        AnswerSettings.CONVERT_TO_METRIC to R.string.conversions_metric,
        AnswerSettings.CONVERT_BOTH_WAYS to R.string.conversions_both
    )))
    addGroup(rows.ofBar(switchRow(R.string.dates, R.string.dates_desc, AnswerSettings.DATES)))
    addGroup(rows.ofBar(switchRow(R.string.time_zones, R.string.time_zones_desc, AnswerSettings.TIME_ZONES)))
    addGroup(
        choiceSection(
            R.string.alarms, R.string.alarms_desc, AnswerSettings.ALARMS,
            AnswerSettings.ALARMS_NEVER to R.string.alarms_off,
            AnswerSettings.ALARMS_AS_WRITTEN to R.string.alarms_writing,
            AnswerSettings.ALARMS_CLIPS_TOO to R.string.alarms_clips,
            onPick = rows::refresh
        ),
        rows.add(switchRow(R.string.alarms_at_once, R.string.alarms_at_once_desc, AnswerSettings.ALARMS_AT_ONCE)) {
            AnswerSettings.ALARMS.get(context) != AnswerSettings.ALARMS_NEVER
        }
    )
}

/** What the keyboard writes by itself, and tools for what is written. */
private fun SettingsActivity.addWritingRows(page: LinearLayout, rows: TypingRows) = with(page) {
    addGroup(choiceSection(
        R.string.lists, R.string.lists_desc, WritingSettings.LISTS,
        WritingSettings.LISTS_NEVER to R.string.lists_off,
        WritingSettings.LISTS_BULLETS to R.string.lists_bullets,
        WritingSettings.LISTS_NUMBERS_TOO to R.string.lists_numbers
    ))
    addGroup(rows.ofBar(createLinesSection()))
    addGroup(rows.ofBar(switchRow(R.string.shift_word_case, R.string.shift_word_case_desc, WritingSettings.SHIFT_WORD_CASE)))
    addGroup(rows.ofBar(switchRow(R.string.quick_format, R.string.quick_format_desc, WritingSettings.QUICK_FORMAT)))
    addGroup(rows.ofBar(switchRow(R.string.fancy_text, R.string.fancy_text_desc, WritingSettings.FANCY_TEXT)))
    addGroup(switchRow(R.string.auto_capitalization, R.string.auto_capitalization_desc, WritingSettings.AUTO_CAPS))
    addGroup(
        rows.ofBar(switchRow(R.string.space_after_pick, R.string.space_after_pick_desc, WritingSettings.SPACE_AFTER_PICK)),
        switchRow(R.string.space_around_glide, R.string.space_around_glide_desc, WritingSettings.SPACE_AROUND_GLIDE)
    )
    addGroup(switchRow(R.string.double_space_period, R.string.double_space_period_desc, WritingSettings.DOUBLE_SPACE_PERIOD))
    addGroup(createAutoPairSection())
}

/** How the word about to be written stands out. */
private fun SettingsActivity.addHighlightRows(page: LinearLayout, rows: TypingRows) = with(page) {
    addGroup(choiceSection(
        R.string.highlight_style, R.string.highlight_style_desc, SuggestionSettings.SUGGESTION_HIGHLIGHT_MODE,
        SuggestionSettings.SUGGESTION_HIGHLIGHT_BOLD to R.string.highlight_bold,
        SuggestionSettings.SUGGESTION_HIGHLIGHT_ACCENT to R.string.highlight_accent,
        onPick = rows::refresh
    ))
    val swatches = rows.ofBar(colorSwatches(R.string.accent_color, SuggestionSettings.SUGGESTION_ACCENT_COLOR)) {
        usesAccent() && !ThemeSettings.everyThemeSetsAccent(context)
    }
    addGroup(titledSection(R.string.replacement_accent_color, rows.accentHint, swatches, bottomDp = 4))
}

private fun SettingsActivity.usesAccent() =
    SuggestionSettings.SUGGESTION_HIGHLIGHT_MODE.get(this) == SuggestionSettings.SUGGESTION_HIGHLIGHT_ACCENT

/** Android has one spell checker, picked on a page of its settings: here is whether it is Kibo's. */
private fun SettingsActivity.createSpellCheckerSection(): View {
    val state = subsectionSubtitle().apply { typeface = MEDIUM_FONT }
    val refresh = {
        val services = getSystemService(TextServicesManager::class.java)
        val inUse = services.isSpellCheckerEnabled && services.currentSpellCheckerInfo?.packageName == packageName
        state.text = getString(if (inUse) R.string.spell_checker_on else R.string.spell_checker_off)
    }
    refresh()
    refreshSpellCheckerState = refresh
    return titledSection(
        R.string.spell_checker, R.string.spell_checker_desc,
        state,
        actionButton(getString(R.string.spell_checker_choose), onClick = ::openSpellCheckerSettings)
    )
}

/** Android has no public way to this page; the page of the keyboards is the closest that has one. */
private fun SettingsActivity.openSpellCheckerSettings() {
    try {
        startActivity(Intent().setClassName("com.android.settings", "com.android.settings.Settings\$SpellCheckersSettingsActivity"))
    } catch (_: RuntimeException) {
        // Missing on this phone, or closed to other apps.
        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    }
}

/** One chip per language; the keyboard on any of those picked writes in all of them. */
private fun SettingsActivity.createLanguagesTogetherSection(): View {
    val setting = LanguageSettings.LANGUAGES_TOGETHER
    val chips = Languages.SUPPORTED.map { lang ->
        val bit = Languages.mask(lang)
        ToggleChip(
            this,
            label = lang,
            description = KeyboardLayouts.spaceLabel(lang),
            isOn = { setting.get(this) and bit != 0 },
            toggle = { setting.set(this, setting.get(this) xor bit) }
        )
    }
    return titledSection(
        R.string.languages_together, R.string.languages_together_desc,
        chipRow(chips, perRow = chips.size),
        bottomDp = 8
    )
}

/** One chip per button, each turned on or off by itself. */
private fun SettingsActivity.createLinesSection(): View {
    val chips = WritingSettings.LINES.map { (action, setting) ->
        ToggleChip(
            this,
            label = getString(action.label),
            description = getString(action.description),
            isOn = { setting.get(this) },
            toggle = { setting.set(this, !setting.get(this)) }
        )
    }
    val rows = chips.chunked(2) { chipRow(it, perRow = 2) }
    return titledSection(R.string.lines, R.string.lines_desc, *rows.toTypedArray(), bottomDp = 8)
}

/** One chip per pair, as above. */
private fun SettingsActivity.createAutoPairSection(): View {
    val chips = WritingSettings.AUTO_PAIRS.map { pair ->
        ToggleChip(
            this,
            label = "${pair[0]} ${pair[1]}",
            description = getString(R.string.close_pair, pair),
            isOn = { pair in WritingSettings.getAutoPairs(this) },
            toggle = { WritingSettings.setAutoPairEnabled(this, pair, pair !in WritingSettings.getAutoPairs(this)) }
        )
    }
    val rows = chips.chunked(4) { chipRow(it, perRow = 4) }
    return titledSection(R.string.auto_pairs, R.string.auto_pairs_desc, *rows.toTypedArray(), bottomDp = 8)
}
