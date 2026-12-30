package com.iannox.kibo.learning

import android.content.Context
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup

/** What Kibo learns from how the user writes, and what it found out. */
internal object LearningSettings : SettingsArea() {
    /** Whether [WritingStats] counts what is written. No page of settings to reset holds it. */
    val WRITING_STATS = bool("writing_stats_enabled", true, group = null)

    internal val KEY_TAP_HABITS = kept("tap_habits", SettingsGroup.TYPING)

    /** Whether autocorrect learns where the user taps each key, see [TapHabits]. Turned off, it forgets it. */
    val TAP_HABITS_LEARNED = bool("tap_habits_learned", true, SettingsGroup.TYPING) { context, on ->
        if (!on) TapHabits.forget(context)
    }

    // No group: a reset would stop a recording the user started on purpose.
    val GLIDE_RECORDING = bool("glide_recording_enabled", false, group = null)

    private val KEY_GLIDE_CALIBRATION = kept("glide_calibration", SettingsGroup.GLIDE)
    private val KEY_GLIDE_CALIBRATION_RESULT = kept("glide_calibration_result", SettingsGroup.GLIDE)
    private val KEY_GLIDE_TUNED_AT = kept("glide_tuned_at", SettingsGroup.GLIDE, portable = false)
    private val KEY_GLIDE_TUNED_AUTO = kept("glide_tuned_auto", SettingsGroup.GLIDE, portable = false)

    /** Glide weights and aim offset fitted to the user's swipes; "" for the defaults. */
    fun getGlideCalibration(context: Context): String =
        KiboPrefs.prefs(context).getString(KEY_GLIDE_CALIBRATION, "").orEmpty()

    /** The last tuning run, for Settings to show; its spec is "" when the defaults won. */
    fun getGlideCalibrationResult(context: Context): KrustBridge.GlideFit? =
        KiboPrefs.prefs(context).getString(KEY_GLIDE_CALIBRATION_RESULT, null)?.let(KrustBridge.GlideFit::parse)

    val GLIDE_AUTO_TUNE = bool("glide_auto_tune", true, SettingsGroup.GLIDE)

    val GLIDE_SWIPES_SINCE_TUNE = int("glide_swipes_since_tune", 0, group = null, portable = false)

    /** When the last tuning run ended, 0 if unknown (runs before 0.29.2 kept no time). */
    fun getGlideTunedAt(context: Context): Long = KiboPrefs.prefs(context).getLong(KEY_GLIDE_TUNED_AT, 0L)

    /** Words with swipes Kibo misread at the last replay of all of them; -1 before any. */
    val GLIDE_MISREAD_WORDS = int("glide_misread_words", -1, group = SettingsGroup.GLIDE, portable = false)

    fun wasGlideTunedAutomatically(context: Context): Boolean = KiboPrefs.prefs(context).getBoolean(KEY_GLIDE_TUNED_AUTO, false)

    fun setGlideCalibration(
        context: Context,
        fit: KrustBridge.GlideFit?,
        auto: Boolean = false,
        at: Long = if (fit == null) 0L else System.currentTimeMillis()
    ) {
        KiboPrefs.prefs(context).edit()
            .putString(KEY_GLIDE_CALIBRATION, fit?.spec.orEmpty())
            .putString(KEY_GLIDE_CALIBRATION_RESULT, fit?.raw)
            .putLong(KEY_GLIDE_TUNED_AT, at)
            .putBoolean(KEY_GLIDE_TUNED_AUTO, auto)
            .apply()
        KrustBridge.safeSetGlideCalibration(fit?.spec.orEmpty())
    }
}
