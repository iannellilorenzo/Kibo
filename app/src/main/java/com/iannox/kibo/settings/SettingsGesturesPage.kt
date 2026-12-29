package com.iannox.kibo.settings

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.FeedbackSettings
import com.iannox.kibo.keyboard.KeyGesture
import com.iannox.kibo.keyboard.KeyGestures
import com.iannox.kibo.keyboard.ToolbarTool
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.subsectionSubtitle

internal fun SettingsActivity.createGesturesCard(): SettingsCard {
    val rows = DependentRows()
    return lockableCard(
        title = R.string.page_gestures,
        body = column {
            addHeading(R.string.gestures)
            addGroup(
                subsectionSubtitle(getString(R.string.gestures_desc)),
                *KeyGesture.entries.map(::createGestureRow).toTypedArray()
            )
            addGroup(
                switchRow(R.string.slide_symbols, R.string.slide_symbols_desc, FeedbackSettings.SLIDE_SYMBOLS),
                switchRow(R.string.slide_shift, R.string.slide_shift_desc, FeedbackSettings.SLIDE_SHIFT)
            )
            addGroup(sliderRow(R.string.trackpad_speed, R.string.trackpad_speed_desc, FeedbackSettings.TRACKPAD_SPEED_PCT, "%", step = 10))

            addHeading(R.string.section_backspace)
            addBackspaceRows(this, rows)

            addHeading(R.string.section_holding)
            addGroup(sliderRow(R.string.long_press_delay, R.string.long_press_delay_desc, FeedbackSettings.LONG_PRESS_DELAY_MS, "ms"))
            addGroup(sliderRow(R.string.numpad_long_press_delay, R.string.numpad_long_press_delay_desc, FeedbackSettings.NUMPAD_LONG_PRESS_MS, "ms"))
            addGroup(tapRow(R.string.bar_hold, { getString(R.string.bar_hold_elsewhere) }) { pages.open(R.string.page_toolbar) })
        },
        group = SettingsGroup.GESTURES,
        refreshRows = rows::refresh
    )
}

private fun SettingsActivity.addBackspaceRows(page: LinearLayout, rows: DependentRows) = with(page) {
    addGroup(choiceSection(
        R.string.backspace_swipe, R.string.backspace_swipe_desc, FeedbackSettings.BACKSPACE_SWIPE,
        FeedbackSettings.SWIPE_NOTHING to R.string.gesture_nothing,
        FeedbackSettings.SWIPE_DELETES_WORDS to R.string.backspace_swipe_deletes,
        FeedbackSettings.SWIPE_MARKS_WORDS to R.string.backspace_swipe_marks,
        topDp = 0
    ))
    addGroup(sliderRow(R.string.backspace_char_speed, R.string.backspace_char_speed_desc, FeedbackSettings.BACKSPACE_CHAR_SPEED_MS, "ms"))
    addGroup(
        switchRow(R.string.backspace_by_word, R.string.backspace_by_word_desc, FeedbackSettings.BACKSPACE_BY_WORD) { rows.refresh() },
        rows.add(sliderRow(R.string.backspace_word_speed, R.string.backspace_word_speed_desc, FeedbackSettings.BACKSPACE_WORD_SPEED_MS, "ms")) {
            FeedbackSettings.BACKSPACE_BY_WORD.get(context)
        }
    )
}

private fun SettingsActivity.createGestureRow(gesture: KeyGesture): View {
    val nothing = getString(if (gesture.offersSigns) R.string.gesture_usual_signs else R.string.gesture_nothing)
    changeables.add(
        gesture.id, SettingsGroup.GESTURES.name, getString(gesture.title), KeyGestures.defaultTool(gesture),
        get = { KeyGestures.toolOf(this, gesture) },
        show = { if (it == null) nothing else getString(it.title) },
        pick = { KeyGestures.assign(this, gesture, it) }
    )
    return tapRow(gesture.title, { KeyGestures.toolOf(this, gesture)?.let { getString(it.title) } ?: nothing }) {
        pickTool(getString(gesture.title), nothing, KeyGestures.toolsFor(gesture), KeyGestures.toolOf(this, gesture)) {
            KeyGestures.assign(this, gesture, it)
        }
    }
}

/** Asks which of the [tools] to use, or none of them, which reads [nothing]. */
internal fun SettingsActivity.pickTool(
    title: String,
    nothing: String,
    tools: List<ToolbarTool>,
    current: ToolbarTool?,
    onPick: (ToolbarTool?) -> Unit
) {
    val choices = listOf<ToolbarTool?>(null) + tools
    AlertDialog.Builder(this)
        .setTitle(title)
        .setSingleChoiceItems(choices.map { it?.let { tool -> getString(tool.title) } ?: nothing }.toTypedArray(), choices.indexOf(current)) { dialog, which ->
            onPick(choices[which])
            dialog.dismiss()
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}
