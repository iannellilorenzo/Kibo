package com.iannox.kibo

import android.view.View

internal fun SettingsActivity.createFeedbackCard(): View {
    val feedbackBody = verticalBody()
    val hapticMuteDndRow = createSwitchRow(
        title = "Disable in Do Not Disturb",
        subtitle = "Mute haptic feedback when DND interruption filter is active",
        initialValue = KiboPrefs.isHapticMuteDndEnabled(this)
    ) { checked ->
        KiboPrefs.setHapticMuteDndEnabled(this, checked)
    }

    val hapticMuteVibrateRow = createSwitchRow(
        title = "Disable in Vibrate mode",
        subtitle = "Mute haptic feedback when phone ringer is set to Vibrate",
        initialValue = KiboPrefs.isHapticMuteVibrateEnabled(this)
    ) { checked ->
        KiboPrefs.setHapticMuteVibrateEnabled(this, checked)
    }

    val hapticMuteSilentRow = createSwitchRow(
        title = "Disable in Silent mode",
        subtitle = "Mute haptic feedback when phone ringer is muted or silent",
        initialValue = KiboPrefs.isHapticMuteSilentEnabled(this)
    ) { checked ->
        KiboPrefs.setHapticMuteSilentEnabled(this, checked)
    }

    fun applyHapticSubRowsState(masterHapticOn: Boolean) {
        setViewTreeEnabled(hapticMuteDndRow, masterHapticOn)
        setViewTreeEnabled(hapticMuteVibrateRow, masterHapticOn)
        setViewTreeEnabled(hapticMuteSilentRow, masterHapticOn)
    }

    feedbackBody.addView(createSwitchRow(
        title = "Haptic feedback",
        subtitle = "Vibrate on key presses and cursor gestures",
        initialValue = KiboPrefs.isHapticEnabled(this)
    ) { checked ->
        KiboPrefs.setHapticEnabled(this, checked)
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
        initialValue = KiboPrefs.isKeySoundEnabled(this)
    ) { checked ->
        KiboPrefs.setKeySoundEnabled(this, checked)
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
        initial = KiboPrefs.getLongPressDelayMs(this),
        unit = "ms"
    ) { valueMs ->
        KiboPrefs.setLongPressDelayMs(this, valueMs)
    })
    feedbackBody.addView(divider())

    feedbackBody.addView(createPrecisionSliderRow(
        title = "Numpad long-press delay",
        subtitle = "Hold duration on ?123 key to open dedicated numeric pad",
        min = KiboPrefs.MIN_NUMPAD_LONG_PRESS_MS,
        max = KiboPrefs.MAX_NUMPAD_LONG_PRESS_MS,
        initial = KiboPrefs.getNumpadLongPressMs(this),
        unit = "ms"
    ) { valueMs ->
        KiboPrefs.setNumpadLongPressMs(this, valueMs)
    })
    feedbackBody.addView(divider())

    feedbackBody.addView(createPrecisionSliderRow(
        title = "Backspace char speed",
        subtitle = "Interval between character deletions while holding backspace",
        min = KiboPrefs.MIN_CHAR_DELETE_MS,
        max = KiboPrefs.MAX_CHAR_DELETE_MS,
        initial = KiboPrefs.getBackspaceCharSpeedMs(this),
        unit = "ms"
    ) { valueMs ->
        KiboPrefs.setBackspaceCharSpeedMs(this, valueMs)
    })
    feedbackBody.addView(divider())

    val wordSpeedSlider = createPrecisionSliderRow(
        title = "Backspace word speed",
        subtitle = "Interval between word deletions when holding or swiping",
        min = KiboPrefs.MIN_WORD_DELETE_MS,
        max = KiboPrefs.MAX_WORD_DELETE_MS,
        initial = KiboPrefs.getBackspaceWordSpeedMs(this),
        unit = "ms"
    ) { valueMs ->
        KiboPrefs.setBackspaceWordSpeedMs(this, valueMs)
    }

    feedbackBody.addView(createSwitchRow(
        title = "Backspace by word",
        subtitle = "Delete whole words on long-press escalation or leftward swipe",
        initialValue = KiboPrefs.isBackspaceByWordEnabled(this)
    ) { checked ->
        KiboPrefs.setBackspaceByWordEnabled(this, checked)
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
                applyHapticSubRowsState(KiboPrefs.isHapticEnabled(this))
                setViewTreeEnabled(wordSpeedSlider, KiboPrefs.isBackspaceByWordEnabled(this))
                setViewTreeEnabled(keySoundVolumeRow, KiboPrefs.isKeySoundEnabled(this))
            }
        }
    )
}
