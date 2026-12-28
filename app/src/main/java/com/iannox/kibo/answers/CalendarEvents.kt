package com.iannox.kibo.answers

import com.iannox.kibo.clipboard.Addresses
import com.iannox.kibo.clipboard.ClipPieces
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** Finds what a message says will happen, and when: "cena da Mario venerdì alle 20". */
internal object CalendarEvents {
    /** Without a [start], it takes the whole [day]. */
    data class Event(val title: String, val day: LocalDate, val start: LocalTime?, val end: LocalDateTime?, val place: String?)

    /** One that [isEnough] needs no time to be more than a word in passing. */
    private class Day(val range: IntRange, val date: LocalDate, val isEnough: Boolean)

    private const val MAX_CHARS_READ = 1_500
    private const val MAX_TITLE = 80
    /** Without its year, a day so little gone is more likely that one than the next. */
    private const val JUST_GONE_DAYS = 90L

    private val MONTHS = listOf(
        "gennaio|gen|january|jan", "febbraio|feb|february", "marzo|mar|march", "aprile|apr|april", "maggio|mag|may", "giugno|giu|june|jun",
        // "3 set" may be of anything.
        "luglio|lug|july|jul", "agosto|ago|august|aug", "settembre|sett|september|sept|sep", "ottobre|ott|october|oct", "novembre|nov|november", "dicembre|dic|december|dec"
    ).flatMapIndexed { i, names -> names.split('|').map { it to i + 1 } }.toMap()
    private val WEEKDAYS = listOf(
        "lunedì|lunedi|monday", "martedì|martedi|tuesday", "mercoledì|mercoledi|wednesday", "giovedì|giovedi|thursday", "venerdì|venerdi|friday", "sabato|saturday", "domenica|sunday"
    ).flatMapIndexed { i, names -> names.split('|').map { it to DayOfWeek.of(i + 1) } }.toMap()
    private val DAYS_AHEAD = mapOf("oggi" to 0L, "stamattina" to 0L, "stasera" to 0L, "today" to 0L, "tonight" to 0L, "domani" to 1L, "domattina" to 1L, "tomorrow" to 1L)

    private val MONTH = "(${MONTHS.keys.joinToString("|")})(?!\\p{L})\\.?"
    private val ON = "(?<![\\p{L}\\d./-])(?:(?:${WEEKDAYS.keys.joinToString("|")}|lun|mar|mer|gio|ven|sab|dom|mon|tue|wed|thu|fri|sat|sun)\\.?,? (?:the )?)?"
    private const val YEAR = "(?:,? (?:del )?(\\d{4})(?!\\d))?"
    private fun shape(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
    private val DAY_AND_MONTH = shape("$ON(\\d{1,2})(?:°|º|st|nd|rd|th)?(?: of)? $MONTH$YEAR")
    private val MONTH_AND_DAY = shape("$ON$MONTH (\\d{1,2})(?:st|nd|rd|th)?(?![\\d:])$YEAR")
    private val YEAR_FIRST = shape("(?<![\\d-])(\\d{4})-(\\d{2})-(\\d{2})(?![\\d-])")
    private val NUMBERS = shape("$ON(\\d{1,2})([/.-])(\\d{1,2})(?:\\2(\\d{4}|\\d{2}))?(?![\\d/]|[.,-]\\d)")
    // "ogni venerdì" and "il venerdì" are not of one day.
    private val NEAR = shape(
        "(?<!\\p{L})(?<!(?:ogni|every|il|la) )(${(DAYS_AHEAD.keys + WEEKDAYS.keys).joinToString("|")})(?!\\p{L})" +
            "(?: (?:mattina|pomeriggio|sera|notte|morning|afternoon|evening|night)(?!\\p{L}))?"
    )

    private val LATE = shape("(?<!\\p{L})(?:sera|stasera|serata|cena|aperitivo|pomeriggio|tonight|evening|dinner|afternoon)(?!\\p{L})")
    private val EARLY = shape("(?<!\\p{L})(?:mattina|mattino|domattina|stamattina|morning|colazione|breakfast|sveglia\\p{L}*|alarm|wake)(?!\\p{L})")

    private const val TAKEN_OUT = '\u0000'
    private const val PLACE = '\u0001'
    private val SENTENCE_END = Regex("\\n|[.!?;…](?=\\s|$)")
    private val TAKEN_WITH_LEAD = shape("(?:(?<!\\p{L})(?:il|la|per|del|dal|entro|di|in|at|presso|on|the|from|this|for|by) )*[$TAKEN_OUT$PLACE]+")

    /** What [text] says, as whoever [copiedAt] that time read it. It lasts [minutes], unless it tells its end. */
    fun find(text: String, copiedAt: LocalDateTime, minutes: Int, monthFirst: Boolean): Event? {
        val read = text.take(MAX_CHARS_READ)
        val today = copiedAt.toLocalDate()
        val left = StringBuilder(read)
        ClipPieces.LINK.findAll(read).forEach { left.takeOut(it.range) }
        val place = Addresses.match(read)
        place?.let { left.takeOut(it.range) }
        val days = daysIn(left, today, monthFirst)
        val times = ClockTimes.allIn(left)

        val toCome = days.filter { it.date >= today }.sortedBy { it.range.first }
        val closest = toCome.flatMap { day -> times.map { day to it } }.minByOrNull { (day, time) -> gap(day.range, time.range) }
        val day = closest?.first ?: toCome.firstOrNull { it.isEnough }
        // A time alone is of today, or of the first day it comes: unless all that is told is gone.
        val time = closest?.second ?: if (days.isEmpty()) times.firstOrNull { it.lead.isNotEmpty() } else null
        if (day == null && time == null) return null

        val title = titleOf(read, listOfNotNull(day?.range, time?.range), place?.range)
        val where = place?.let { Addresses.tidy(it.value) }
        if (time == null) return Event(title, day!!.date, null, null, where)
        val (start, end) = momentOf(time, day?.date, read, copiedAt)
        return Event(title, start.toLocalDate(), start.toLocalTime(), end ?: start.plusMinutes(minutes.toLong()), where)
    }

    private fun StringBuilder.takeOut(range: IntRange) = range.forEach { this[it] = '\n' }

    /** The days told in [left], which are taken out of it: their numbers are not times. */
    private fun daysIn(left: StringBuilder, today: LocalDate, monthFirst: Boolean): List<Day> {
        val days = ArrayList<Day>()
        fun take(shape: Regex, isEnough: Boolean = true, dateOf: (List<String>) -> LocalDate?) {
            for (match in shape.findAll(left.toString()).toList()) {
                days += Day(match.range, dateOf(match.groupValues) ?: continue, isEnough)
                left.takeOut(match.range)
            }
        }
        take(YEAR_FIRST) { dateOf(it[1], it[2].toInt(), it[3], today) }
        take(DAY_AND_MONTH) { dateOf(it[3], MONTHS.getValue(it[2].lowercase()), it[1], today) }
        take(MONTH_AND_DAY) { dateOf(it[3], MONTHS.getValue(it[1].lowercase()), it[2], today) }
        take(NUMBERS, isEnough = false) { (_, first, between, second, year) ->
            // "24/7" is always, and "20.30" a time or a price.
            if (year.isEmpty() && (between != "/" || first == "24" && second == "7")) null
            else if (monthFirst) dateOf(year, first.toInt(), second, today)
            else dateOf(year, second.toInt(), first, today)
        }
        for ((range, date) in Dates.allIn(left.toString(), today)) {
            days += Day(range, date, isEnough = true)
            left.takeOut(range)
        }
        take(NEAR, isEnough = false) { (_, name) ->
            val said = name.lowercase()
            DAYS_AHEAD[said]?.let(today::plusDays) ?: today.with(TemporalAdjusters.next(WEEKDAYS.getValue(said)))
        }
        return days
    }

    /** When [time] begins, and when it ends if [text] tells: on [day], or with none on the first it comes. "Alle 8" may be of the evening. */
    private fun momentOf(time: ClockTimes.Time, day: LocalDate?, text: String, copiedAt: LocalDateTime): Pair<LocalDateTime, LocalDateTime?> {
        val isEarly = EARLY.containsMatchIn(text)
        val isLate = time.isOpen && !isEarly && LATE.containsMatchIn(text)
        val said = if (isLate) time.later() else time
        val date = day ?: copiedAt.toLocalDate()
        fun isGone(time: ClockTimes.Time) = date.atTime(time.start) <= copiedAt
        val meant = if (said.isOpen && !isEarly && isGone(said) && !isGone(said.later())) said.later() else said
        val start = date.plusDays(if (day == null && isGone(meant)) 1 else 0).atTime(meant.start)
        val end = meant.end?.let { start.with(it) }?.let { if (it <= start) it.plusDays(1) else it }
        return start to end
    }

    private fun gap(a: IntRange, b: IntRange) = maxOf(a.first - b.last, b.first - a.last)

    /** Without a [year], the next to come; null if that is likely gone, or there is no such day. */
    private fun dateOf(year: String, month: Int, day: String, today: LocalDate): LocalDate? = try {
        if (year.isNotEmpty()) LocalDate.of(year.toInt() + if (year.length == 2) 2000 else 0, month, day.toInt())
        else LocalDate.of(today.year, month, day.toInt()).let {
            if (it >= today) it else if (it > today.minusDays(JUST_GONE_DAYS)) it else it.plusYears(1)
        }
    } catch (_: DateTimeException) {
        null
    }

    /** The sentence that tells when, without that and the [place]; the first other one if nothing else is in it. */
    private fun titleOf(text: String, said: List<IntRange>, place: IntRange?): String {
        val left = StringBuilder(text)
        place?.forEach { left[it] = PLACE }
        for (range in said) for (i in range) left[i] = TAKEN_OUT
        val starts = listOf(0) + SENTENCE_END.findAll(left).map { it.range.last + 1 }
        val sentences = starts.mapIndexed { i, start -> left.substring(start, starts.getOrElse(i + 1) { left.length }) }
        val (telling, others) = sentences.partition { TAKEN_OUT in it }
        return (telling + others).firstNotNullOfOrNull { sentence ->
            sentence.replace(TAKEN_WITH_LEAD, "").replace(Regex("\\s+"), " ").replace(Regex(" (?=[,.;:!?])"), "")
                .trim { !it.isLetterOrDigit() && it !in "()\"«»" }
                .takeIf { it.any(Char::isLetter) }
        }.orEmpty().replaceFirstChar(Char::uppercaseChar).let { if (it.length <= MAX_TITLE) it else it.take(MAX_TITLE).substringBeforeLast(' ') + "…" }
    }
}
