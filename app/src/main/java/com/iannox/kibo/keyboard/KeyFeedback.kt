package com.iannox.kibo.keyboard

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.View
import com.iannox.kibo.themes.ThemePick

/** The vibration and the click of the keys, as the settings and the phone's sound mode allow. */
internal class KeyFeedback(private val keyboard: View) {
    private val audioManager = keyboard.context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val notificationManager =
        keyboard.context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    private var hapticEnabled = true
    private var hapticMuteDnd = true
    private var hapticMuteVibrate = false
    private var hapticMuteSilent = true
    private var soundEnabled = false
    private var soundVolume = 0.4f

    // Asking for the phone's sound mode takes up to three calls to the system, too many for each key of
    // a fast typist or each letter a held Backspace deletes.
    private var soundModeReadAt = 0L
    private var soundModeAllowsHaptic = true

    fun reloadPreferences(theme: ThemePick) {
        val context = keyboard.context
        hapticEnabled = FeedbackSettings.HAPTIC_ENABLED.get(context)
        hapticMuteDnd = FeedbackSettings.HAPTIC_MUTE_DND.get(context)
        hapticMuteVibrate = FeedbackSettings.HAPTIC_MUTE_VIBRATE.get(context)
        hapticMuteSilent = FeedbackSettings.HAPTIC_MUTE_SILENT.get(context)
        soundEnabled = FeedbackSettings.KEY_SOUND.get(context)
        soundVolume = FeedbackSettings.KEY_SOUND_VOLUME_PCT.get(context) / 100f
        KeySounds.load(context, if (soundEnabled) KeySounds.of(context, theme) else null)
        // The keyboard is about to be on show.
        if (soundEnabled) KeySounds.wake()
        soundModeReadAt = 0L
    }

    /** [constant] is one of [android.view.HapticFeedbackConstants]. */
    fun haptic(constant: Int) {
        if (allowsHaptic()) keyboard.performHapticFeedback(constant)
    }

    fun click(code: Int) {
        if (soundEnabled) KeySounds.play(audioManager, code, soundVolume)
    }

    private fun allowsHaptic(): Boolean {
        if (!hapticEnabled) return false
        val now = SystemClock.uptimeMillis()
        if (soundModeReadAt == 0L || now - soundModeReadAt > SOUND_MODE_MAX_AGE_MS) {
            soundModeReadAt = now
            soundModeAllowsHaptic = readSoundModeAllowsHaptic()
        }
        return soundModeAllowsHaptic
    }

    private fun readSoundModeAllowsHaptic(): Boolean {
        if (hapticMuteDnd) {
            val filter = notificationManager?.currentInterruptionFilter
            if (filter != null && filter != NotificationManager.INTERRUPTION_FILTER_ALL) return false
        }
        val audio = audioManager ?: return true
        val ringer = audio.ringerMode
        if (hapticMuteVibrate && ringer == AudioManager.RINGER_MODE_VIBRATE) return false
        if (!hapticMuteSilent) return true
        val silent = ringer == AudioManager.RINGER_MODE_SILENT ||
            (ringer == AudioManager.RINGER_MODE_NORMAL && audio.getStreamVolume(AudioManager.STREAM_RING) == 0)
        return !silent
    }

    private companion object {
        const val SOUND_MODE_MAX_AGE_MS = 1000L
    }
}
