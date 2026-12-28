package com.iannox.kibo.answers

import java.time.LocalDateTime
import java.time.LocalTime

/** Finds what a text asks the clock for: "svegliami alle 7", "timer 10 minuti", "in 20 minutes". */
object Reminders {
    /** An [alarm] at a time, or a timer of so many [seconds]. */
    data class Reminder(
        val alarm: LocalTime? = null,
        val seconds: Int = 0,
        /** Counted from when it was said, and not from when the timer starts. */
        val isFromNow: Boolean = false
    ) {
        /** What is left of it [gone] seconds after it was said, to the minute if it is that long. Null once it is over. */
        fun after(gone: Long): Reminder? {
            if (!isFromNow) return this
            val left = seconds - gone.coerceAtLeast(0)
            return when {
                left <= 0 -> null
                left < 60 -> copy(seconds = left.toInt())
                else -> copy(seconds = ((left + 59) / 60 * 60).toInt().coerceAtMost(seconds))
            }
        }
    }

    private const val DAY_SECONDS = 24 * 60 * 60
    private const val MAX_CHARS_READ = 1_500

    private val NUMBERS = ("un|uno|una|a|an|one=1 due|two=2 tre|three=3 quattro|four=4 cinque|five=5 sei|six=6 sette|seven=7 otto|eight=8 nove|nine=9 " +
        "dieci|ten=10 dodici|twelve=12 quindici|fifteen=15 venti|twenty=20 venticinque=25 trenta|thirty=30 quaranta|forty=40 " +
        "quarantacinque=45 cinquanta|fifty=50").split(' ')
        .flatMap { names -> names.substringBefore('=').split('|').map { it to names.substringAfter('=').toInt() } }.toMap()
    private val NUMBER = "(\\d{1,4}|${NUMBERS.keys.joinToString("|")})"
    private const val UNIT = "(ore|ora|hours?|h|minuti|minuto|minutes?|mins?|secondi|secondo|seconds?|secs?)(?!\\p{L})"
    private const val PART = "(mezz[ao]|a half|un quarto|a quarter)(?!\\p{L})"
    private val LENGTH = "(?:$NUMBER(?: |['’])?$UNIT(?: (?:e|and) (?:$PART|$NUMBER(?: ?$UNIT)?))?" +
        "|(mezz['’]? ?ora|half an hour|un quarto d['’]ora|a quarter of an hour|tre quarti d['’]ora))(?![\\p{L}\\d])"
    private val TIMER = Regex("(?<!\\p{L})(timer(?: (?:di|da|per|of|for))?|tra|fra|in) $LENGTH", RegexOption.IGNORE_CASE)
    private val ITALIAN_UNIT = Regex("or[ae]|minut[io]|second[io]|.*d['’]ora|mezz.*", RegexOption.IGNORE_CASE)

    private val WAKE = Regex("(?<!\\p{L})(?:sveglia|sveglia(?:mi|rmi|rci|rti|temi)|allarme|alarm|wake)(?!\\p{L})", RegexOption.IGNORE_CASE)
    private val SENTENCE_END = Regex("\\n|[.!?;…](?=\\s|$)")
    private val AFTER_ALARM = Regex("(?: (?:domani|domattina|tomorrow)(?: (?:mattina|morning))?)?", RegexOption.IGNORE_CASE)

    /** What [text] asks for, [now] being when it was written. */
    fun find(text: String, now: LocalDateTime): Reminder? {
        val read = text.take(MAX_CHARS_READ)
        TIMER.findAll(read).firstNotNullOfOrNull(::timerIn)?.let { return it }
        return sentencesOf(read).firstNotNullOfOrNull { alarmIn(it, now)?.first }
    }

    /** What the end of [text] asks for, while it is being written. */
    fun endOf(text: String, now: LocalDateTime): Reminder? {
        val said = text.removeSuffix(" ")
        TIMER.findAll(said).lastOrNull()?.takeIf { it.range.last == said.lastIndex }?.let { return timerIn(it) }
        val sentence = sentencesOf(said).last()
        val (alarm, end) = alarmIn(sentence, now) ?: return null
        return alarm.takeIf { AFTER_ALARM.matches(sentence.substring(end)) }
    }

    private fun sentencesOf(text: String): List<String> {
        val starts = listOf(0) + SENTENCE_END.findAll(text).map { it.range.last + 1 }
        return starts.mapIndexed { i, start -> text.substring(start, starts.getOrElse(i + 1) { text.length }) }
    }

    private fun timerIn(match: MatchResult): Reminder? {
        val (lead, count, unit, part, more, moreUnit, whole) = match.destructured
        // "in 20 minuti" is how long something takes.
        if (lead.equals("in", ignoreCase = true) && ITALIAN_UNIT.matches(unit.ifEmpty { whole })) return null
        val seconds = if (whole.isNotEmpty()) {
            if (whole.startsWith("tre", ignoreCase = true)) 45 * 60 else if ("quart" in whole.lowercase()) 15 * 60 else 30 * 60
        } else {
            val each = secondsOf(unit)
            val rest = when {
                part.isNotEmpty() -> if ("quart" in part.lowercase()) each / 4 else each / 2
                more.isNotEmpty() -> numberOf(more) * if (moreUnit.isNotEmpty()) secondsOf(moreUnit) else each / 60
                else -> 0
            }
            numberOf(count) * each + rest
        }
        return if (seconds in 1..DAY_SECONDS) Reminder(seconds = seconds, isFromNow = !lead.startsWith("timer", ignoreCase = true)) else null
    }

    private fun numberOf(written: String) = written.toIntOrNull() ?: NUMBERS.getValue(written.lowercase())

    private fun secondsOf(unit: String) = when (unit[0].lowercaseChar()) {
        'o', 'h' -> 60 * 60
        'm' -> 60
        else -> 1
    }

    /**
     * The alarm [sentence] asks for, and where its time ends. A clock only rings the next time it is
     * that hour: one of another day is for the calendar.
     */
    private fun alarmIn(sentence: String, now: LocalDateTime): Pair<Reminder, Int>? {
        val wake = WAKE.find(sentence) ?: return null
        val said = ClockTimes.allIn(sentence).firstOrNull { it.range.first > wake.range.last } ?: return null
        val event = CalendarEvents.find(sentence, now, minutes = 1, monthFirst = false) ?: return null
        val start = event.start ?: return null
        val next = now.with(start).let { if (it > now) it else it.plusDays(1) }
        return if (event.day == next.toLocalDate()) Reminder(alarm = start) to said.range.last + 1 else null
    }
}
