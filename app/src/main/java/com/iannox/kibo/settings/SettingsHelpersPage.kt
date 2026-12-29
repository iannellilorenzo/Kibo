package com.iannox.kibo.settings

import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.answers.AnswerSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.ToggleChip
import com.iannox.kibo.ui.chipRow
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.writing.WritingSettings

internal fun SettingsActivity.createHelpersCard(): SettingsCard {
    val rows = DependentRows()
    return lockableCard(
        title = R.string.page_helpers,
        body = column {
            addHeading(R.string.section_answers)
            addAnswerRows(this, rows)
            addHeading(R.string.section_text_tools)
            addTextRows(this, rows)
        },
        group = SettingsGroup.HELPERS,
        refreshRows = rows::refresh
    )
}

/** What the bar works out from what is written. */
private fun SettingsActivity.addAnswerRows(page: LinearLayout, rows: DependentRows) = with(page) {
    addGroup(rows.ofSuggestionBar(this@addAnswerRows, switchRow(R.string.sums, R.string.sums_desc, AnswerSettings.SUMS)))
    addGroup(rows.ofSuggestionBar(this@addAnswerRows, choiceSection(
        R.string.conversions, R.string.conversions_desc, AnswerSettings.CONVERSIONS,
        AnswerSettings.CONVERT_NOTHING to R.string.conversions_off,
        AnswerSettings.CONVERT_TO_METRIC to R.string.conversions_metric,
        AnswerSettings.CONVERT_BOTH_WAYS to R.string.conversions_both
    )))
    addGroup(rows.ofSuggestionBar(this@addAnswerRows, switchRow(R.string.dates, R.string.dates_desc, AnswerSettings.DATES)))
    addGroup(rows.ofSuggestionBar(this@addAnswerRows, switchRow(R.string.time_zones, R.string.time_zones_desc, AnswerSettings.TIME_ZONES)))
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

/** What the bar offers for the text selected, or the word the cursor is on. */
private fun SettingsActivity.addTextRows(page: LinearLayout, rows: DependentRows) = with(page) {
    fun add(row: View) = addGroup(rows.ofSuggestionBar(this@addTextRows, row))
    add(switchRow(R.string.shift_word_case, R.string.shift_word_case_desc, WritingSettings.SHIFT_WORD_CASE))
    add(switchRow(R.string.quick_format, R.string.quick_format_desc, WritingSettings.QUICK_FORMAT))
    add(switchRow(R.string.fancy_text, R.string.fancy_text_desc, WritingSettings.FANCY_TEXT))
    add(createLinesSection())
}

/** One chip per button, each turned on or off by itself. */
private fun SettingsActivity.createLinesSection(): View {
    val chips = WritingSettings.LINES.map { (action, setting) ->
        val chip = ToggleChip(
            this,
            label = getString(action.label),
            description = getString(action.description),
            isOn = { setting.get(this) },
            toggle = { setting.set(this, !setting.get(this)) }
        )
        changeables.add(setting, "${getString(R.string.lines)}: ${chip.text}", ::onOrOff) { if (it != setting.get(this)) chip.performClick() }
        chip
    }
    val rows = chips.chunked(2) { chipRow(it, perRow = 2) }
    return titledSection(R.string.lines, R.string.lines_desc, *rows.toTypedArray(), bottomDp = 8)
}
