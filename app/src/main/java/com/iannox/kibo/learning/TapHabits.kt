package com.iannox.kibo.learning

import android.content.Context
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.TapEngine
import com.iannox.kibo.prefs.KiboPrefs

/**
 * Where the user's finger lands on each key, for autocorrect: averages the engine works out from the
 * words written as meant, kept apart for each way to hold the keyboard. Nothing of the words is saved.
 */
internal object TapHabits {
    /** Each hits the keys its own way. */
    enum class Grip { UPRIGHT, SIDEWAYS, LEFT_HAND, RIGHT_HAND, FLOATING }

    private var grip: Grip? = null

    /** What was saved when the engine last had the same: a reset or a restored backup changes it. */
    private var synced: String? = null

    /** The keys are laid out for [grip] now. */
    fun use(context: Context, grip: Grip, engine: TapEngine = KrustBridge) {
        if (grip == this.grip && saved(context) == synced) return
        save(context, engine)
        this.grip = grip
        synced = saved(context)
        engine.safeSetTapHabits(parse(synced)[grip].orEmpty())
    }

    /** Learned at every word, but written down only now and then. */
    fun save(context: Context, engine: TapEngine = KrustBridge) {
        val grip = grip ?: return
        if (!LearningSettings.TAP_HABITS_LEARNED.get(context) || saved(context) != synced) return
        val habits = engine.safeTapHabits()
        if (habits.isEmpty()) return
        synced = (parse(synced) + (grip to habits)).entries.joinToString("\n") { "${it.key.name}\t${it.value}" }
        KiboPrefs.prefs(context).edit().putString(LearningSettings.KEY_TAP_HABITS, synced).apply()
    }

    fun forget(context: Context, engine: TapEngine = KrustBridge) {
        KiboPrefs.prefs(context).edit().remove(LearningSettings.KEY_TAP_HABITS).apply()
        synced = null
        engine.safeSetTapHabits("")
    }

    private fun saved(context: Context): String? = KiboPrefs.prefs(context).getString(LearningSettings.KEY_TAP_HABITS, null)

    private fun parse(saved: String?): Map<Grip, String> = saved.orEmpty().lines().mapNotNull { line ->
        Grip.entries.find { it.name == line.substringBefore('\t') }?.let { it to line.substringAfter('\t') }
    }.toMap()
}
