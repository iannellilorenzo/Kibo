package com.iannox.kibo

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.View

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

    fun reloadPreferences() {
        val context = keyboard.context
        hapticEnabled = KiboPrefs.HAPTIC_ENABLED.get(context)
        hapticMuteDnd = KiboPrefs.HAPTIC_MUTE_DND.get(context)
        hapticMuteVibrate = KiboPrefs.HAPTIC_MUTE_VIBRATE.get(context)
        hapticMuteSilent = KiboPrefs.HAPTIC_MUTE_SILENT.get(context)
        soundEnabled = KiboPrefs.KEY_SOUND.get(context)
        soundVolume = KiboPrefs.KEY_SOUND_VOLUME_PCT.get(context) / 100f
        soundModeReadAt = 0L
    }

    /** [constant] is one of [android.view.HapticFeedbackConstants]. */
    fun haptic(constant: Int) {
        if (allowsHaptic()) keyboard.performHapticFeedback(constant)
    }

    fun click(code: Int) {
        if (!soundEnabled) return
        val effect = when (code) {
            ' '.code -> AudioManager.FX_KEYPRESS_SPACEBAR
            KrustBridge.KEY_BACKSPACE -> AudioManager.FX_KEYPRESS_DELETE
            KrustBridge.KEY_ENTER -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
        audioManager?.playSoundEffect(effect, soundVolume)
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
