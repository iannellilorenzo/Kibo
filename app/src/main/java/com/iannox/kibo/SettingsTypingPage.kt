package com.iannox.kibo

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.view.textservice.TextServicesManager

internal fun SettingsActivity.createCorrectionCard(): View {
    val autoCorrect = switchRow(R.string.auto_correction, R.string.auto_correction_desc, KiboPrefs.AUTO_CORRECT_ENABLED)
    val shiftWordCase = switchRow(R.string.shift_word_case, R.string.shift_word_case_desc, KiboPrefs.SHIFT_WORD_CASE)
    val sums = switchRow(R.string.sums, R.string.sums_desc, KiboPrefs.SUMS)
    val dates = switchRow(R.string.dates, R.string.dates_desc, KiboPrefs.DATES)
    val timeZones = switchRow(R.string.time_zones, R.string.time_zones_desc, KiboPrefs.TIME_ZONES)
    val conversions = titledSection(R.string.conversions, R.string.conversions_desc, segmentedSelector(
        KiboPrefs.CONVERSIONS,
        listOf(
            KiboPrefs.CONVERT_NOTHING to getString(R.string.conversions_off),
            KiboPrefs.CONVERT_TO_METRIC to getString(R.string.conversions_metric),
            KiboPrefs.CONVERT_BOTH_WAYS to getString(R.string.conversions_both)
        )
    ), bottomDp = 6)
    val stickerReplaces = switchRow(R.string.sticker_replaces_word, R.string.sticker_replaces_word_desc, KiboPrefs.STICKER_REPLACES_WORD)
    val stickerSuggestions = switchRow(R.string.sticker_suggestions, R.string.sticker_suggestions_desc, KiboPrefs.STICKER_SUGGESTIONS) {
        stickerReplaces.setTreeEnabled(it)
    }
    val lines = createLinesSection()
    val alarmsAtOnce = switchRow(R.string.alarms_at_once, R.string.alarms_at_once_desc, KiboPrefs.ALARMS_AT_ONCE)
    fun refreshAlarms() = alarmsAtOnce.setTreeEnabled(KiboPrefs.ALARMS.get(this) != KiboPrefs.ALARMS_NEVER)
    val alarms = titledSection(R.string.alarms, R.string.alarms_desc, segmentedSelector(
        KiboPrefs.ALARMS,
        listOf(
            KiboPrefs.ALARMS_NEVER to getString(R.string.alarms_off),
            KiboPrefs.ALARMS_AS_WRITTEN to getString(R.string.alarms_writing),
            KiboPrefs.ALARMS_CLIPS_TOO to getString(R.string.alarms_clips)
        ),
        onPick = ::refreshAlarms
    ), bottomDp = 6)
    val quickFormat = switchRow(R.string.quick_format, R.string.quick_format_desc, KiboPrefs.QUICK_FORMAT)
    val fancyText = switchRow(R.string.fancy_text, R.string.fancy_text_desc, KiboPrefs.FANCY_TEXT)
    val accentHint = subsectionSubtitle()
    val accentSwatches = colorSwatches(R.string.accent_color, KiboPrefs.SUGGESTION_ACCENT_COLOR)

    fun refreshAccent() {
        val usesAccent = KiboPrefs.SUGGESTION_HIGHLIGHT_MODE.get(this) == KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT
        val themed = KiboPrefs.everyThemeSetsAccent(this)
        accentHint.text = getString(when {
            !usesAccent -> R.string.accent_color_needs_accent
            themed -> R.string.color_from_theme
            else -> R.string.accent_color_desc
        })
        accentSwatches.setTreeEnabled(KiboPrefs.SUGGESTIONS_ENABLED.get(this) && usesAccent && !themed)
    }

    fun refreshRows() {
        val hasBar = KiboPrefs.SUGGESTIONS_ENABLED.get(this)
        autoCorrect.setTreeEnabled(hasBar)
        shiftWordCase.setTreeEnabled(hasBar)
        stickerSuggestions.setTreeEnabled(hasBar)
        stickerReplaces.setTreeEnabled(hasBar && KiboPrefs.STICKER_SUGGESTIONS.get(this))
        sums.setTreeEnabled(hasBar)
        conversions.setTreeEnabled(hasBar)
        dates.setTreeEnabled(hasBar)
        timeZones.setTreeEnabled(hasBar)
        lines.setTreeEnabled(hasBar)
        refreshAlarms()
        quickFormat.setTreeEnabled(hasBar)
        fancyText.setTreeEnabled(hasBar)
        refreshAccent()
    }

    val body = column {
        addGroup(switchRow(R.string.suggestion_strip, R.string.suggestion_strip_desc, KiboPrefs.SUGGESTIONS_ENABLED) { refreshRows() })
        addGroup(autoCorrect)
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
        addGroup(stickerSuggestions, stickerReplaces)
        addGroup(sums)
        addGroup(conversions)
        addGroup(dates)
        addGroup(timeZones)
        addGroup(alarms, alarmsAtOnce)
        addGroup(titledSection(R.string.lists, R.string.lists_desc, segmentedSelector(
            KiboPrefs.LISTS,
            listOf(
                KiboPrefs.LISTS_NEVER to getString(R.string.lists_off),
                KiboPrefs.LISTS_BULLETS to getString(R.string.lists_bullets),
                KiboPrefs.LISTS_NUMBERS_TOO to getString(R.string.lists_numbers)
            )
        ), bottomDp = 6))
        addGroup(lines)
        addGroup(shiftWordCase)
        addGroup(quickFormat)
        addGroup(fancyText)
        addGroup(switchRow(R.string.auto_capitalization, R.string.auto_capitalization_desc, KiboPrefs.AUTO_CAPS))
        addGroup(switchRow(R.string.double_space_period, R.string.double_space_period_desc, KiboPrefs.DOUBLE_SPACE_PERIOD))
        addGroup(createAutoPairSection())
        addGroup(titledSection(
            R.string.highlight_style, R.string.highlight_style_desc,
            segmentedSelector(
                KiboPrefs.SUGGESTION_HIGHLIGHT_MODE,
                listOf(
                    KiboPrefs.SUGGESTION_HIGHLIGHT_BOLD to getString(R.string.highlight_bold),
                    KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT to getString(R.string.highlight_accent)
                ),
                ::refreshAccent
            ),
            bottomDp = 6
        ))
        addGroup(titledSection(R.string.replacement_accent_color, accentHint, accentSwatches, bottomDp = 4))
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

/** One chip per pair, each turned on or off by itself. */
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
