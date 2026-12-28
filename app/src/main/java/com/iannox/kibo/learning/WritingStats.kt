package com.iannox.kibo.learning

import android.content.Context
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.parseCounts
import com.iannox.kibo.prefs.serializeCounts
import java.time.LocalDate

/** How much is written and how: numbers for each day, never the words. */
internal object WritingStats {
    enum class Stat { WORDS, SWIPED, PICKED, CORRECTED, UNDONE }

    private const val KEY = "writing_stats"
    private const val SINCE = "since"
    private const val EVER = "ever"
    private const val DAYS_KEPT = 30

    private var cache: LinkedHashMap<String, Int>? = null

    private fun today() = LocalDate.now().toEpochDay().toInt()

    // One entry per day and number, "20814:WORDS", besides those of all time, "ever:WORDS".
    private fun key(period: Any, stat: Stat) = "$period:${stat.name}"

    private fun counts(context: Context): LinkedHashMap<String, Int> =
        cache ?: parseCounts(KiboPrefs.prefs(context).getString(KEY, null)).also { cache = it }

    /** A negative [by] takes back what was counted. */
    @Synchronized
    fun count(context: Context, stat: Stat, by: Int = 1, day: Int = today()) {
        if (!LearningSettings.WRITING_STATS.get(context)) return
        val counts = counts(context)
        counts.putIfAbsent(SINCE, day)
        for (period in listOf(day, EVER)) {
            val key = key(period, stat)
            // What is taken back may have been counted yesterday, or before the numbers were cleared.
            counts[key] = ((counts[key] ?: 0) + by).coerceAtLeast(0)
        }
        counts.keys.removeAll { it.substringBefore(':').toIntOrNull()?.let { counted -> counted <= day - DAYS_KEPT } == true }
        KiboPrefs.prefs(context).edit().putString(KEY, serializeCounts(counts)).apply()
    }

    /** The numbers of the last [days] with today, up to [DAYS_KEPT], or of all time for null. */
    @Synchronized
    fun of(context: Context, days: Int?, day: Int = today()): Map<Stat, Int> {
        val counts = counts(context)
        val periods = if (days == null) listOf(EVER) else (day - days + 1..day).toList()
        return Stat.entries.associateWith { stat -> periods.sumOf { counts[key(it, stat)] ?: 0 } }
    }

    /** The first day counted, null with nothing counted yet. */
    @Synchronized
    fun since(context: Context): LocalDate? = counts(context)[SINCE]?.let { LocalDate.ofEpochDay(it.toLong()) }

    @Synchronized
    fun clear(context: Context) {
        cache = null
        KiboPrefs.prefs(context).edit().remove(KEY).apply()
    }
}
