package com.iannox.kibo

import android.view.View

internal fun SettingsActivity.createFeedbackCard(): View {
    val feedbackBody = verticalBody()
    val hapticMuteDndRow = createBoolSettingSwitch(
        title = getString(R.string.haptic_mute_dnd),
        subtitle = getString(R.string.haptic_mute_dnd_desc),
        setting = KiboPrefs.HAPTIC_MUTE_DND
    )

    val hapticMuteVibrateRow = createBoolSettingSwitch(
        title = getString(R.string.haptic_mute_vibrate),
        subtitle = getString(R.string.haptic_mute_vibrate_desc),
        setting = KiboPrefs.HAPTIC_MUTE_VIBRATE
    )

    val hapticMuteSilentRow = createBoolSettingSwitch(
        title = getString(R.string.haptic_mute_silent),
        subtitle = getString(R.string.haptic_mute_silent_desc),
        setting = KiboPrefs.HAPTIC_MUTE_SILENT
    )

    fun applyHapticSubRowsState(masterHapticOn: Boolean) {
        setViewTreeEnabled(hapticMuteDndRow, masterHapticOn)
        setViewTreeEnabled(hapticMuteVibrateRow, masterHapticOn)
        setViewTreeEnabled(hapticMuteSilentRow, masterHapticOn)
    }

    feedbackBody.addView(createBoolSettingSwitch(
        title = getString(R.string.haptic_feedback),
        subtitle = getString(R.string.haptic_feedback_desc),
        setting = KiboPrefs.HAPTIC_ENABLED
    ) { checked ->
        applyHapticSubRowsState(checked)
    })

    feedbackBody.addView(divider())
    feedbackBody.addView(hapticMuteDndRow)
    feedbackBody.addView(divider())
    feedbackBody.addView(hapticMuteVibrateRow)
    feedbackBody.addView(divider())
    feedbackBody.addView(hapticMuteSilentRow)
    feedbackBody.addView(divider())

    val keySoundVolumeRow = createIntSettingSlider(
        getString(R.string.key_sound_volume), getString(R.string.key_sound_volume_desc), KiboPrefs.KEY_SOUND_VOLUME_PCT, "%"
    )
    feedbackBody.addView(createBoolSettingSwitch(
        title = getString(R.string.key_press_sound),
        subtitle = getString(R.string.key_press_sound_desc),
        setting = KiboPrefs.KEY_SOUND
    ) { checked ->
        setViewTreeEnabled(keySoundVolumeRow, checked)
    })
    feedbackBody.addView(divider())
    feedbackBody.addView(keySoundVolumeRow)
    feedbackBody.addView(divider())

    feedbackBody.addView(createIntSettingSlider(
        title = getString(R.string.long_press_delay),
        subtitle = getString(R.string.long_press_delay_desc),
        setting = KiboPrefs.LONG_PRESS_DELAY_MS,
        unit = "ms"
    ))
    feedbackBody.addView(divider())

    feedbackBody.addView(createIntSettingSlider(
        title = getString(R.string.numpad_long_press_delay),
        subtitle = getString(R.string.numpad_long_press_delay_desc),
        setting = KiboPrefs.NUMPAD_LONG_PRESS_MS,
        unit = "ms"
    ))
    feedbackBody.addView(divider())

    feedbackBody.addView(createIntSettingSlider(
        title = getString(R.string.backspace_char_speed),
        subtitle = getString(R.string.backspace_char_speed_desc),
        setting = KiboPrefs.BACKSPACE_CHAR_SPEED_MS,
        unit = "ms"
    ))
    feedbackBody.addView(divider())

    val wordSpeedSlider = createIntSettingSlider(
        title = getString(R.string.backspace_word_speed),
        subtitle = getString(R.string.backspace_word_speed_desc),
        setting = KiboPrefs.BACKSPACE_WORD_SPEED_MS,
        unit = "ms"
    )

    feedbackBody.addView(createBoolSettingSwitch(
        title = getString(R.string.backspace_by_word),
        subtitle = getString(R.string.backspace_by_word_desc),
        setting = KiboPrefs.BACKSPACE_BY_WORD
    ) { checked ->
        setViewTreeEnabled(wordSpeedSlider, checked)
    })
    feedbackBody.addView(divider())
    feedbackBody.addView(wordSpeedSlider)

    return createLockableGroupCard(
        title = R.string.page_feedback,
        icon = R.drawable.ic_set_vibration,
        summary = R.string.page_feedback_summary,
        body = feedbackBody,
        group = KiboPrefs.SettingsGroup.FEEDBACK,
        onApplyExtraState = { locked ->
            if (!locked) {
                applyHapticSubRowsState(KiboPrefs.HAPTIC_ENABLED.get(this))
                setViewTreeEnabled(wordSpeedSlider, KiboPrefs.BACKSPACE_BY_WORD.get(this))
                setViewTreeEnabled(keySoundVolumeRow, KiboPrefs.KEY_SOUND.get(this))
            }
        }
    )
}
