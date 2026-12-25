package com.iannox.kibo

import android.view.View

internal fun SettingsActivity.createFeedbackCard(): View {
    val muteRows = listOf(
        switchRow(R.string.haptic_mute_dnd, R.string.haptic_mute_dnd_desc, KiboPrefs.HAPTIC_MUTE_DND),
        switchRow(R.string.haptic_mute_vibrate, R.string.haptic_mute_vibrate_desc, KiboPrefs.HAPTIC_MUTE_VIBRATE),
        switchRow(R.string.haptic_mute_silent, R.string.haptic_mute_silent_desc, KiboPrefs.HAPTIC_MUTE_SILENT)
    )
    val soundVolume = sliderRow(R.string.key_sound_volume, R.string.key_sound_volume_desc, KiboPrefs.KEY_SOUND_VOLUME_PCT, "%")
    val wordSpeed = sliderRow(R.string.backspace_word_speed, R.string.backspace_word_speed_desc, KiboPrefs.BACKSPACE_WORD_SPEED_MS, "ms")

    fun refreshRows() {
        muteRows.forEach { it.setTreeEnabled(KiboPrefs.HAPTIC_ENABLED.get(this)) }
        soundVolume.setTreeEnabled(KiboPrefs.KEY_SOUND.get(this))
        wordSpeed.setTreeEnabled(KiboPrefs.BACKSPACE_BY_WORD.get(this))
    }

    val body = column {
        addGroup(switchRow(R.string.haptic_feedback, R.string.haptic_feedback_desc, KiboPrefs.HAPTIC_ENABLED) { refreshRows() })
        muteRows.forEach { addGroup(it) }
        addGroup(switchRow(R.string.key_press_sound, R.string.key_press_sound_desc, KiboPrefs.KEY_SOUND) { refreshRows() })
        addGroup(soundVolume)
        addGroup(sliderRow(R.string.long_press_delay, R.string.long_press_delay_desc, KiboPrefs.LONG_PRESS_DELAY_MS, "ms"))
        addGroup(sliderRow(R.string.numpad_long_press_delay, R.string.numpad_long_press_delay_desc, KiboPrefs.NUMPAD_LONG_PRESS_MS, "ms"))
        addGroup(sliderRow(R.string.backspace_char_speed, R.string.backspace_char_speed_desc, KiboPrefs.BACKSPACE_CHAR_SPEED_MS, "ms"))
        addGroup(switchRow(R.string.backspace_by_word, R.string.backspace_by_word_desc, KiboPrefs.BACKSPACE_BY_WORD) { refreshRows() })
        addGroup(wordSpeed)
    }
    return lockableCard(
        title = R.string.page_feedback,
        icon = R.drawable.ic_set_vibration,
        summary = R.string.page_feedback_summary,
        body = body,
        group = KiboPrefs.SettingsGroup.FEEDBACK,
        refreshRows = ::refreshRows
    )
}
