package com.iannox.kibo.settings

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.view.textservice.TextServicesManager
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.ToggleChip
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.chipRow
import com.iannox.kibo.ui.choiceSection
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.words.Languages

internal fun SettingsActivity.createCorrectionCard(): View {
    val rows = DependentRows()
    val accentHint = subsectionSubtitle()
    fun refreshRows() {
        rows.refresh()
        accentHint.text = getString(when {
            !usesAccent() -> R.string.accent_color_needs_accent
            KiboPrefs.everyThemeSetsAccent(this) -> R.string.color_from_theme
            else -> R.string.accent_color_desc
        })
    }
    fun hasBar() = KiboPrefs.SUGGESTIONS_ENABLED.get(this)
    fun ofBar(row: View) = rows.add(row, ::hasBar)

    val body = column {
        addGroup(switchRow(R.string.suggestion_strip, R.string.suggestion_strip_desc, KiboPrefs.SUGGESTIONS_ENABLED) { refreshRows() })
        addGroup(ofBar(switchRow(R.string.auto_correction, R.string.auto_correction_desc, KiboPrefs.AUTO_CORRECT_ENABLED)))
        addGroup(switchRow(R.string.inline_autofill, R.string.inline_autofill_desc, KiboPrefs.INLINE_AUTOFILL))
        addGroup(switchRow(R.string.undo_autocorrect, R.string.undo_autocorrect_desc, KiboPrefs.UNDO_AUTOCORRECT))
        addGroup(switchRow(R.string.text_recovery, R.string.text_recovery_desc, KiboPrefs.TEXT_RECOVERY))
        addGroup(switchRow(R.string.correct_before_glide, R.string.correct_before_glide_desc, KiboPrefs.CORRECT_BEFORE_GLIDE))
        addGroup(switchRow(R.string.split_words, R.string.split_words_desc, KiboPrefs.SPLIT_WORDS))
        addGroup(createLanguagesTogetherSection())
        addGroup(createSpellCheckerSection())
        addGroup(
            switchRow(R.string.language_per_app, R.string.language_per_app_desc, KiboPrefs.LANGUAGE_PER_APP),
            createRememberedLanguagesRow()
        )
        addGroup(switchRow(R.string.emoji_suggestions, R.string.emoji_suggestions_desc, KiboPrefs.EMOJI_SUGGESTIONS))
        addGroup(
            ofBar(switchRow(R.string.sticker_suggestions, R.string.sticker_suggestions_desc, KiboPrefs.STICKER_SUGGESTIONS) { refreshRows() }),
            rows.add(switchRow(R.string.sticker_replaces_word, R.string.sticker_replaces_word_desc, KiboPrefs.STICKER_REPLACES_WORD)) {
                hasBar() && KiboPrefs.STICKER_SUGGESTIONS.get(context)
            }
        )
        addGroup(ofBar(switchRow(R.string.sums, R.string.sums_desc, KiboPrefs.SUMS)))
        addGroup(ofBar(choiceSection(
            R.string.conversions, R.string.conversions_desc, KiboPrefs.CONVERSIONS,
            KiboPrefs.CONVERT_NOTHING to R.string.conversions_off,
            KiboPrefs.CONVERT_TO_METRIC to R.string.conversions_metric,
            KiboPrefs.CONVERT_BOTH_WAYS to R.string.conversions_both
        )))
        addGroup(ofBar(switchRow(R.string.dates, R.string.dates_desc, KiboPrefs.DATES)))
        addGroup(ofBar(switchRow(R.string.time_zones, R.string.time_zones_desc, KiboPrefs.TIME_ZONES)))
        addGroup(
            choiceSection(
                R.string.alarms, R.string.alarms_desc, KiboPrefs.ALARMS,
                KiboPrefs.ALARMS_NEVER to R.string.alarms_off,
                KiboPrefs.ALARMS_AS_WRITTEN to R.string.alarms_writing,
                KiboPrefs.ALARMS_CLIPS_TOO to R.string.alarms_clips,
                onPick = ::refreshRows
            ),
            rows.add(switchRow(R.string.alarms_at_once, R.string.alarms_at_once_desc, KiboPrefs.ALARMS_AT_ONCE)) {
                KiboPrefs.ALARMS.get(context) != KiboPrefs.ALARMS_NEVER
            }
        )
        addGroup(choiceSection(
            R.string.lists, R.string.lists_desc, KiboPrefs.LISTS,
            KiboPrefs.LISTS_NEVER to R.string.lists_off,
            KiboPrefs.LISTS_BULLETS to R.string.lists_bullets,
            KiboPrefs.LISTS_NUMBERS_TOO to R.string.lists_numbers
        ))
        addGroup(ofBar(createLinesSection()))
        addGroup(ofBar(switchRow(R.string.shift_word_case, R.string.shift_word_case_desc, KiboPrefs.SHIFT_WORD_CASE)))
        addGroup(ofBar(switchRow(R.string.quick_format, R.string.quick_format_desc, KiboPrefs.QUICK_FORMAT)))
        addGroup(ofBar(switchRow(R.string.fancy_text, R.string.fancy_text_desc, KiboPrefs.FANCY_TEXT)))
        addGroup(switchRow(R.string.auto_capitalization, R.string.auto_capitalization_desc, KiboPrefs.AUTO_CAPS))
        addGroup(switchRow(R.string.double_space_period, R.string.double_space_period_desc, KiboPrefs.DOUBLE_SPACE_PERIOD))
        addGroup(createAutoPairSection())
        addGroup(choiceSection(
            R.string.highlight_style, R.string.highlight_style_desc, KiboPrefs.SUGGESTION_HIGHLIGHT_MODE,
            KiboPrefs.SUGGESTION_HIGHLIGHT_BOLD to R.string.highlight_bold,
            KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT to R.string.highlight_accent,
            onPick = ::refreshRows
        ))
        val swatches = rows.add(colorSwatches(R.string.accent_color, KiboPrefs.SUGGESTION_ACCENT_COLOR)) {
            hasBar() && usesAccent() && !KiboPrefs.everyThemeSetsAccent(context)
        }
        addGroup(titledSection(R.string.replacement_accent_color, accentHint, swatches, bottomDp = 4))
        addGroup(createAutocorrectDiagnostics())
    }
    return lockableCard(
        title = R.string.page_typing,
        icon = R.drawable.ic_set_typing,
        summary = R.string.page_typing_summary,
        body = body,
        group = KiboPrefs.SettingsGroup.TYPING,
        refreshRows = ::refreshRows
    )
}

private fun SettingsActivity.usesAccent() =
    KiboPrefs.SUGGESTION_HIGHLIGHT_MODE.get(this) == KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT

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
    val setting = KiboPrefs.LANGUAGES_TOGETHER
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
    val chips = KiboPrefs.LINES.map { (action, setting) ->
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
    val chips = KiboPrefs.AUTO_PAIRS.map { pair ->
        ToggleChip(
            this,
            label = "${pair[0]} ${pair[1]}",
            description = getString(R.string.close_pair, pair),
            isOn = { pair in KiboPrefs.getAutoPairs(this) },
            toggle = { KiboPrefs.setAutoPairEnabled(this, pair, pair !in KiboPrefs.getAutoPairs(this)) }
        )
    }
    val rows = chips.chunked(4) { chipRow(it, perRow = 4) }
    return titledSection(R.string.auto_pairs, R.string.auto_pairs_desc, *rows.toTypedArray(), bottomDp = 8)
}
