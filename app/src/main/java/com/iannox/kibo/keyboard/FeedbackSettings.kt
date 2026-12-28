package com.iannox.kibo.keyboard

import com.iannox.kibo.EngineSettings
import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup


/** What the keys answer a finger with, and how fast. */
internal object FeedbackSettings : SettingsArea() {
    /** One of [KeySounds], for every theme without its own. */
    val KEY_SOUND_KIND = int("key_sound_kind", KeySounds.ANDROID, KeySounds.ANDROID..KeySounds.LAST, SettingsGroup.FEEDBACK)
    val KEY_SOUND_VOLUME_PCT = int("key_sound_volume_pct", 40, 5..100, SettingsGroup.FEEDBACK)

    val KEY_SOUND = bool("key_sound_enabled", false, SettingsGroup.FEEDBACK)

    val BACKSPACE_CHAR_SPEED_MS = int("backspace_char_speed_ms", 45, 15..120, SettingsGroup.FEEDBACK)

    val BACKSPACE_BY_WORD = bool("backspace_by_word", false, SettingsGroup.FEEDBACK)

    // As in the engine's keyboard.rs.
    const val SWIPE_NOTHING = 0
    const val SWIPE_DELETES_WORDS = 1
    const val SWIPE_MARKS_WORDS = 2

    /** What a finger going left from Backspace does to the words before the cursor. */
    val BACKSPACE_SWIPE = int(
        "backspace_swipe",
        SWIPE_MARKS_WORDS,
        SWIPE_NOTHING..SWIPE_MARKS_WORDS,
        SettingsGroup.FEEDBACK,
        onChange = { context, _ -> EngineSettings.sync(context) }
    )

    val BACKSPACE_WORD_SPEED_MS = int("backspace_word_speed_ms", 90, 40..250, SettingsGroup.FEEDBACK)

    /** How far the cursor goes for a finger on the [KeysTrackpad]. */
    val TRACKPAD_SPEED_PCT = int("trackpad_speed_pct", 100, 50..250, SettingsGroup.FEEDBACK)

    /** Whether a finger that slides from ?123 to a symbol writes it and goes back to the letters: see [KeySlide]. */
    val SLIDE_SYMBOLS = bool("slide_symbols", true, SettingsGroup.FEEDBACK)

    /** Whether one that slides from Shift to a letter writes it as a capital. */
    val SLIDE_SHIFT = bool("slide_shift", true, SettingsGroup.FEEDBACK)

    val LONG_PRESS_DELAY_MS = int("long_press_delay_ms", 220, 50..300, SettingsGroup.FEEDBACK)

    val NUMPAD_LONG_PRESS_MS = int("numpad_long_press_ms", 280, 100..600, SettingsGroup.FEEDBACK)

    val HAPTIC_ENABLED = bool("haptic_enabled", true, SettingsGroup.FEEDBACK)

    val HAPTIC_MUTE_DND = bool("haptic_mute_dnd", true, SettingsGroup.FEEDBACK)

    val HAPTIC_MUTE_VIBRATE = bool("haptic_mute_vibrate", false, SettingsGroup.FEEDBACK)

    val HAPTIC_MUTE_SILENT = bool("haptic_mute_silent", true, SettingsGroup.FEEDBACK)

    init {
        kept(KeyGestures.KEY, SettingsGroup.FEEDBACK)
    }
}
