package com.iannox.kibo.answers

import java.time.LocalTime

/** Reads the times of day in a text, in Italian and in English: "alle 20.30", "3 pm", "dalle 9 alle 11". */
internal object ClockTimes {
    /** What comes before a time. After "from" and "by" alone, a number is as likely of something else. */
    const val LEADS = "(?:dalle|alle|verso le|per le)(?: ore)?|dall['’]|all['’]|ore|h\\.?|from|at|by|around|a(?= mezzogiorno)"
    private val WEAK_LEADS = setOf("from", "by")
    private const val CLOCK = "([01]?\\d|2[0-3]|mezzogiorno|noon|midday)(?:([:.h])([0-5]\\d))?" +
        "(?: ?([ap])(?:m(?!\\p{L})|\\.m\\.)| e (mezz[ao]|un quarto|tre quarti)(?!\\p{L}))?"
    private const val BETWEEN = " ?[-–] ?| (?:alle |all['’]|a |to |until |till )"
    private const val PART_OF_DAY = "di mattina|del mattino|di sera|del pomeriggio|di notte|in the morning|in the afternoon|in the evening|at night"
    private const val NOT_A_TIME = "(?![\\d:%€\$£]|\\p{L}|[.,/]\\d| (?:%|€|euro?|eur)(?!\\p{L}))"

    private val ANYWHERE = Regex(shape(LEADS), RegexOption.IGNORE_CASE)

    /** A regex for a time after one of [leads], whose match [read] understands: it is to come first in the whole one. */
    fun shape(leads: String) =
        "(?<![\\p{L}\\d.,:/-])(?:($leads) ?)?$CLOCK(?:($BETWEEN)$CLOCK)?$NOT_A_TIME(?: ($PART_OF_DAY)(?!\\p{L}))?"
    const val GROUPS = 13

    /** From [start], up to [end] if that is written too. */
    class Time(
        val range: IntRange,
        val lead: String,
        val start: LocalTime,
        val end: LocalTime?,
        val between: String,
        /** It may as well be twelve hours later. */
        val isOpen: Boolean
    ) {
        fun later() = Time(range, lead, start.plusHours(HALF_DAY), end?.let { if (it.hour < HALF_DAY) it.plusHours(HALF_DAY) else it }, between, isOpen = false)
    }

    private class Clock(val hour: Int, val minute: Int, val isPm: Boolean?) {
        val isOpen get() = isPm == null && hour in 1 until HALF_DAY
        val time: LocalTime get() = LocalTime.of(
            when {
                isPm == true && hour < HALF_DAY -> hour + HALF_DAY.toInt()
                isPm == false && hour == HALF_DAY.toInt() -> 0
                else -> hour
            }, minute
        )
    }

    fun allIn(text: CharSequence): List<Time> = ANYWHERE.findAll(text).mapNotNull(::read).toList()

    /** Null for a number that nothing says to be a time. */
    fun read(match: MatchResult): Time? {
        val groups = match.groupValues
        val lead = groups[1].lowercase()
        val part = groups[13].lowercase()
        val first = clock(groups, 2, part) ?: return null
        val second = if (groups[8].isEmpty()) null else clock(groups, 8, part)
        val isSaid = lead.isNotEmpty() && (lead !in WEAK_LEADS || second != null) ||
            groups[3] == ":" || first.isPm != null || second?.isPm != null || !groups[2][0].isDigit()
        if (!isSaid) return null
        // "from 6 to 8 pm" says it once for both.
        val isBothPm = first.isOpen && second?.isPm == true && first.hour < second.hour && second.hour < HALF_DAY
        val start = if (isBothPm) first.time.plusHours(HALF_DAY) else first.time
        val end = second?.time?.let { if (second.isOpen && it <= start && it.plusHours(HALF_DAY) > start) it.plusHours(HALF_DAY) else it }
        return Time(match.range, lead, start, end, groups[7], isOpen = first.isOpen && !isBothPm)
    }

    private fun clock(groups: List<String>, at: Int, part: String): Clock? {
        val hour = if (groups[at][0].isDigit()) groups[at].toInt() else HALF_DAY.toInt()
        val minute = when (groups[at + 4].lowercase()) {
            "" -> groups[at + 2].ifEmpty { "0" }.toInt()
            "un quarto" -> 15
            "tre quarti" -> 45
            else -> 30
        }
        val isPm = when {
            groups[at + 3].isNotEmpty() -> groups[at + 3].equals("p", ignoreCase = true)
            part.isEmpty() -> null
            "mattin" in part || "morning" in part -> false
            "nott" in part || "night" in part -> hour in 6..11
            else -> true
        }
        return Clock(hour, minute, isPm)
    }

    private const val HALF_DAY = 12L
}
