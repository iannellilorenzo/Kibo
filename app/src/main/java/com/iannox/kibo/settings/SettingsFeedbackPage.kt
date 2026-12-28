package com.iannox.kibo.settings

import android.app.AlertDialog
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.FeedbackSettings
import com.iannox.kibo.keyboard.KeyGesture
import com.iannox.kibo.keyboard.KeyGestures
import com.iannox.kibo.keyboard.KeySounds
import com.iannox.kibo.keyboard.ToolbarTool
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceSection
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.setTreeEnabled
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.titledSection

internal fun SettingsActivity.createFeedbackCard(): View {
    val muteRows = listOf(
        switchRow(R.string.haptic_mute_dnd, R.string.haptic_mute_dnd_desc, FeedbackSettings.HAPTIC_MUTE_DND),
        switchRow(R.string.haptic_mute_vibrate, R.string.haptic_mute_vibrate_desc, FeedbackSettings.HAPTIC_MUTE_VIBRATE),
        switchRow(R.string.haptic_mute_silent, R.string.haptic_mute_silent_desc, FeedbackSettings.HAPTIC_MUTE_SILENT)
    )
    val soundVolume = sliderRow(R.string.key_sound_volume, R.string.key_sound_volume_desc, FeedbackSettings.KEY_SOUND_VOLUME_PCT, "%")
    val soundKind = titledSection(R.string.key_sound_kind, R.string.key_sound_kind_desc, createSoundButtons(), bottomDp = 6)
    val wordSpeed = sliderRow(R.string.backspace_word_speed, R.string.backspace_word_speed_desc, FeedbackSettings.BACKSPACE_WORD_SPEED_MS, "ms")

    fun refreshRows() {
        muteRows.forEach { it.setTreeEnabled(FeedbackSettings.HAPTIC_ENABLED.get(this)) }
        soundKind.setTreeEnabled(FeedbackSettings.KEY_SOUND.get(this))
        soundVolume.setTreeEnabled(FeedbackSettings.KEY_SOUND.get(this))
        wordSpeed.setTreeEnabled(FeedbackSettings.BACKSPACE_BY_WORD.get(this))
    }

    val body = column {
        addGroup(switchRow(R.string.haptic_feedback, R.string.haptic_feedback_desc, FeedbackSettings.HAPTIC_ENABLED) { refreshRows() })
        muteRows.forEach { addGroup(it) }
        addGroup(switchRow(R.string.key_press_sound, R.string.key_press_sound_desc, FeedbackSettings.KEY_SOUND) { refreshRows() })
        addGroup(soundKind)
        addGroup(soundVolume)
        addGroup(
            titledSection(R.string.gestures, R.string.gestures_desc, topDp = 0),
            *KeyGesture.entries.map(::createGestureRow).toTypedArray()
        )
        addGroup(
            switchRow(R.string.slide_symbols, R.string.slide_symbols_desc, FeedbackSettings.SLIDE_SYMBOLS),
            switchRow(R.string.slide_shift, R.string.slide_shift_desc, FeedbackSettings.SLIDE_SHIFT)
        )
        addGroup(sliderRow(R.string.trackpad_speed, R.string.trackpad_speed_desc, FeedbackSettings.TRACKPAD_SPEED_PCT, "%", step = 10))
        addGroup(sliderRow(R.string.long_press_delay, R.string.long_press_delay_desc, FeedbackSettings.LONG_PRESS_DELAY_MS, "ms"))
        addGroup(sliderRow(R.string.numpad_long_press_delay, R.string.numpad_long_press_delay_desc, FeedbackSettings.NUMPAD_LONG_PRESS_MS, "ms"))
        addGroup(choiceSection(
            R.string.backspace_swipe, R.string.backspace_swipe_desc, FeedbackSettings.BACKSPACE_SWIPE,
            FeedbackSettings.SWIPE_NOTHING to R.string.gesture_nothing,
            FeedbackSettings.SWIPE_DELETES_WORDS to R.string.backspace_swipe_deletes,
            FeedbackSettings.SWIPE_MARKS_WORDS to R.string.backspace_swipe_marks,
            topDp = 0
        ))
        addGroup(sliderRow(R.string.backspace_char_speed, R.string.backspace_char_speed_desc, FeedbackSettings.BACKSPACE_CHAR_SPEED_MS, "ms"))
        addGroup(switchRow(R.string.backspace_by_word, R.string.backspace_by_word_desc, FeedbackSettings.BACKSPACE_BY_WORD) { refreshRows() })
        addGroup(wordSpeed)
    }
    return lockableCard(
        title = R.string.page_feedback,
        icon = R.drawable.ic_set_vibration,
        summary = R.string.page_feedback_summary,
        body = body,
        group = SettingsGroup.FEEDBACK,
        refreshRows = ::refreshRows
    )
}

/** Each is heard as it is picked. */
private fun SettingsActivity.createSoundButtons(): View {
    val rows = column()
    fun fill() {
        rows.removeAllViews()
        val picked = FeedbackSettings.KEY_SOUND_KIND.get(this)
        evenRows(KeySounds.all(this).map { (kind, name) ->
            choiceButton(name, kind == picked) {
                FeedbackSettings.KEY_SOUND_KIND.set(this, kind)
                KeySounds.preview(this, kind, FeedbackSettings.KEY_SOUND_VOLUME_PCT.get(this) / 100f)
                fill()
            }
        }).forEach(rows::addView)
    }
    fill()
    return rows
}

private fun SettingsActivity.createGestureRow(gesture: KeyGesture): View {
    val nothing = getString(R.string.gesture_nothing)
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
