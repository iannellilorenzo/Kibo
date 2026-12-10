package com.iannox.kibo

import android.view.View

internal fun SettingsActivity.createFeedbackCard(): View {
    val feedbackBody = verticalBody()
    val hapticMuteDndRow = createSwitchRow(
        title = "Disable in Do Not Disturb",
        subtitle = "Mute haptic feedback when DND interruption filter is active",
        initialValue = KiboPrefs.HAPTIC_MUTE_DND.get(this)
    ) { checked ->
        KiboPrefs.HAPTIC_MUTE_DND.set(this, checked)
    }

    val hapticMuteVibrateRow = createSwitchRow(
        title = "Disable in Vibrate mode",
        subtitle = "Mute haptic feedback when phone ringer is set to Vibrate",
        initialValue = KiboPrefs.HAPTIC_MUTE_VIBRATE.get(this)
    ) { checked ->
        KiboPrefs.HAPTIC_MUTE_VIBRATE.set(this, checked)
    }

    val hapticMuteSilentRow = createSwitchRow(
        title = "Disable in Silent mode",
        subtitle = "Mute haptic feedback when phone ringer is muted or silent",
        initialValue = KiboPrefs.HAPTIC_MUTE_SILENT.get(this)
    ) { checked ->
        KiboPrefs.HAPTIC_MUTE_SILENT.set(this, checked)
    }

    fun applyHapticSubRowsState(masterHapticOn: Boolean) {
        setViewTreeEnabled(hapticMuteDndRow, masterHapticOn)
        setViewTreeEnabled(hapticMuteVibrateRow, masterHapticOn)
        setViewTreeEnabled(hapticMuteSilentRow, masterHapticOn)
    }

    feedbackBody.addView(createSwitchRow(
        title = "Haptic feedback",
        subtitle = "Vibrate on key presses and cursor gestures",
        initialValue = KiboPrefs.HAPTIC_ENABLED.get(this)
    ) { checked ->
        KiboPrefs.HAPTIC_ENABLED.set(this, checked)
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
    feedbackBody.addView(createSwitchRow(
        title = "Key press sound",
        subtitle = "Play a click on every key press",
        initialValue = KiboPrefs.KEY_SOUND.get(this)
    ) { checked ->
        KiboPrefs.KEY_SOUND.set(this, checked)
        setViewTreeEnabled(keySoundVolumeRow, checked)
    })
    feedbackBody.addView(divider())
    feedbackBody.addView(keySoundVolumeRow)
    feedbackBody.addView(divider())

    feedbackBody.addView(createPrecisionSliderRow(
        title = "Long-press delay (accents)",
        subtitle = "Hold duration before accented character popup opens",
        min = KiboPrefs.MIN_LONG_PRESS_MS,
        max = KiboPrefs.MAX_LONG_PRESS_MS,
        initial = KiboPrefs.LONG_PRESS_DELAY_MS.get(this),
        unit = "ms"
    ) { valueMs ->
        KiboPrefs.LONG_PRESS_DELAY_MS.set(this, valueMs)
    })
    feedbackBody.addView(divider())

    feedbackBody.addView(createPrecisionSliderRow(
        title = "Numpad long-press delay",
        subtitle = "Hold duration on ?123 key to open dedicated numeric pad",
        min = KiboPrefs.MIN_NUMPAD_LONG_PRESS_MS,
        max = KiboPrefs.MAX_NUMPAD_LONG_PRESS_MS,
        initial = KiboPrefs.NUMPAD_LONG_PRESS_MS.get(this),
        unit = "ms"
    ) { valueMs ->
        KiboPrefs.NUMPAD_LONG_PRESS_MS.set(this, valueMs)
    })
    feedbackBody.addView(divider())

    feedbackBody.addView(createPrecisionSliderRow(
        title = "Backspace char speed",
        subtitle = "Interval between character deletions while holding backspace",
        min = KiboPrefs.MIN_CHAR_DELETE_MS,
        max = KiboPrefs.MAX_CHAR_DELETE_MS,
        initial = KiboPrefs.BACKSPACE_CHAR_SPEED_MS.get(this),
        unit = "ms"
    ) { valueMs ->
        KiboPrefs.BACKSPACE_CHAR_SPEED_MS.set(this, valueMs)
    })
    feedbackBody.addView(divider())

    val wordSpeedSlider = createPrecisionSliderRow(
        title = "Backspace word speed",
        subtitle = "Interval between word deletions when holding or swiping",
        min = KiboPrefs.MIN_WORD_DELETE_MS,
        max = KiboPrefs.MAX_WORD_DELETE_MS,
        initial = KiboPrefs.BACKSPACE_WORD_SPEED_MS.get(this),
        unit = "ms"
    ) { valueMs ->
        KiboPrefs.BACKSPACE_WORD_SPEED_MS.set(this, valueMs)
    }

    feedbackBody.addView(createSwitchRow(
        title = "Backspace by word",
        subtitle = "Delete whole words on long-press escalation or leftward swipe",
        initialValue = KiboPrefs.BACKSPACE_BY_WORD.get(this)
    ) { checked ->
        KiboPrefs.BACKSPACE_BY_WORD.set(this, checked)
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
