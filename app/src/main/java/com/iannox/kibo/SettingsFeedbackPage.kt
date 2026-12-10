package com.iannox.kibo

import android.view.View

internal fun SettingsActivity.createFeedbackCard(): View {
    val feedbackBody = verticalBody()
    val hapticMuteDndRow = createBoolSettingSwitch(
        title = "Disable in Do Not Disturb",
        subtitle = "Mute haptic feedback when DND interruption filter is active",
        setting = KiboPrefs.HAPTIC_MUTE_DND
    )

    val hapticMuteVibrateRow = createBoolSettingSwitch(
        title = "Disable in Vibrate mode",
        subtitle = "Mute haptic feedback when phone ringer is set to Vibrate",
        setting = KiboPrefs.HAPTIC_MUTE_VIBRATE
    )

    val hapticMuteSilentRow = createBoolSettingSwitch(
        title = "Disable in Silent mode",
        subtitle = "Mute haptic feedback when phone ringer is muted or silent",
        setting = KiboPrefs.HAPTIC_MUTE_SILENT
    )

    fun applyHapticSubRowsState(masterHapticOn: Boolean) {
        setViewTreeEnabled(hapticMuteDndRow, masterHapticOn)
        setViewTreeEnabled(hapticMuteVibrateRow, masterHapticOn)
        setViewTreeEnabled(hapticMuteSilentRow, masterHapticOn)
    }

    feedbackBody.addView(createBoolSettingSwitch(
        title = "Haptic feedback",
        subtitle = "Vibrate on key presses and cursor gestures",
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
        "Key sound volume", "Loudness of the click, on the system sounds volume", KiboPrefs.KEY_SOUND_VOLUME_PCT, "%"
    )
    feedbackBody.addView(createBoolSettingSwitch(
        title = "Key press sound",
        subtitle = "Play a click on every key press",
        setting = KiboPrefs.KEY_SOUND
    ) { checked ->
        setViewTreeEnabled(keySoundVolumeRow, checked)
    })
    feedbackBody.addView(divider())
    feedbackBody.addView(keySoundVolumeRow)
    feedbackBody.addView(divider())

    feedbackBody.addView(createIntSettingSlider(
        title = "Long-press delay (accents)",
        subtitle = "Hold duration before accented character popup opens",
        setting = KiboPrefs.LONG_PRESS_DELAY_MS,
        unit = "ms"
    ))
    feedbackBody.addView(divider())

    feedbackBody.addView(createIntSettingSlider(
        title = "Numpad long-press delay",
        subtitle = "Hold duration on ?123 key to open dedicated numeric pad",
        setting = KiboPrefs.NUMPAD_LONG_PRESS_MS,
        unit = "ms"
    ))
    feedbackBody.addView(divider())

    feedbackBody.addView(createIntSettingSlider(
        title = "Backspace char speed",
        subtitle = "Interval between character deletions while holding backspace",
        setting = KiboPrefs.BACKSPACE_CHAR_SPEED_MS,
        unit = "ms"
    ))
    feedbackBody.addView(divider())

    val wordSpeedSlider = createIntSettingSlider(
        title = "Backspace word speed",
        subtitle = "Interval between word deletions when holding or swiping",
        setting = KiboPrefs.BACKSPACE_WORD_SPEED_MS,
        unit = "ms"
    )

    feedbackBody.addView(createBoolSettingSwitch(
        title = "Backspace by word",
        subtitle = "Delete whole words on long-press escalation or leftward swipe",
        setting = KiboPrefs.BACKSPACE_BY_WORD
    ) { checked ->
        setViewTreeEnabled(wordSpeedSlider, checked)
    })
    feedbackBody.addView(divider())
    feedbackBody.addView(wordSpeedSlider)

    return createLockableGroupCard(
        groupTitle = "Keys & feedback",
        icon = R.drawable.ic_set_vibration,
        summary = "Vibration, sound, long-press and backspace",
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
