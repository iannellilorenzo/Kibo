package com.iannox.kibo.answers

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

/** Finds which day a text ends with, when it takes some counting: "tra 3 settimane", "next Friday". */
internal object Dates {
    private const val MAX_CHARS = 48
    /** Any further, the day and the month alone may be of another year. */
    private const val YEAR_AFTER_DAYS = 180
    private const val MAX_YEARS = 100
    private val WORD_END = Regex("\\p{L}(?!\\p{L})")

    // "2-3 giorni fa", "2 o 3 giorni fa" and "2 years and 3 months ago" are not told by their last number.
    private const val START = "(?<![\\p{L}\\d.,/'’–-])"
    private const val WHOLE_NUMBER = "(?<!\\d ?[–-] ?)(?<!(?:\\d (?:o|or|a|to)|e|and) )"

    /** What a language says it with. The [numbers] go from one, and those of [units] are days, weeks, months and years. */
    private abstract class Tongue(val locale: Locale, numbers: String, units: String) {
        private val numbers = numbers.split(' ').withIndex().flatMap { (i, names) -> names.split('/').map { it to i + 1L } }.toMap()
        private val units = units.split(' ').zip(listOf(ChronoUnit.DAYS, ChronoUnit.WEEKS, ChronoUnit.MONTHS, ChronoUnit.YEARS))
            .flatMap { (names, unit) -> names.split('/').map { it to unit } }.toMap()
        protected val count = "(\\d{1,4}|${this.numbers.keys.joinToString("|")}) (${this.units.keys.joinToString("|")})"
        protected val days = DayOfWeek.entries.associateBy { it.getDisplayName(TextStyle.FULL, locale).lowercase() }

        protected fun pattern(shape: String) = Regex("$START(?:$shape)\\z", RegexOption.IGNORE_CASE)

        /** [today] and the count in [match] after it, or before if it is [ago]. */
        protected fun counted(match: MatchResult, today: LocalDate, ago: Boolean): LocalDate? {
            val (number, name) = match.destructured
            val count = number.toLongOrNull() ?: numbers[number.lowercase()] ?: return null
            val unit = units[name.lowercase()] ?: return null
            if (count == 0L || unit == ChronoUnit.YEARS && count > MAX_YEARS) return null
            return today.plus(if (ago) -count else count, unit)
        }

        /** The day [text] ends with, and all that says it. */
        abstract fun find(text: String, today: LocalDate): Pair<String, LocalDate>?
    }

    private object Italian : Tongue(
        Locale.ITALIAN,
        "un/uno/una due tre quattro cinque sei sette otto nove dieci undici dodici tredici quattordici quindici",
        "giorno/giorni settimana/settimane mese/mesi anno/anni"
    ) {
        private val names = days.keys.joinToString("|")
        private val afterTomorrow = pattern("dopodomani")
        private val beforeYesterday = pattern("(?:l['’])?altro ?ieri")
        private val ahead = pattern("(?:tra|fra) $count")
        private val ago = pattern("$WHOLE_NUMBER$count fa")
        // Without its accent, a day at the end is still to be corrected.
        private val turnFirst = pattern("(prossim|quest|scors)[oa] ($names)")
        private val dayFirst = pattern("($names|${names.replace('ì', 'i')}) (prossim|scors)[oa]")

        override fun find(text: String, today: LocalDate): Pair<String, LocalDate>? {
            afterTomorrow.find(text)?.let { return it.value to today.plusDays(2) }
            beforeYesterday.find(text)?.let { return it.value to today.minusDays(2) }
            ahead.find(text)?.let { match -> return counted(match, today, ago = false)?.let { match.value to it } }
            ago.find(text)?.let { match -> return counted(match, today, ago = true)?.let { match.value to it } }
            turnFirst.find(text)?.let { return it.value to day(it.groupValues[2], it.groupValues[1], today) }
            return dayFirst.find(text)?.let { it.value to day(it.groupValues[1], it.groupValues[2], today) }
        }

        private fun day(name: String, turn: String, today: LocalDate): LocalDate {
            val day = days.entries.first { (known, _) -> known.replace('ì', 'i') == name.lowercase().replace('ì', 'i') }.value
            return today.with(when (turn.lowercase()) {
                "prossim" -> TemporalAdjusters.next(day)
                "scors" -> TemporalAdjusters.previous(day)
                else -> TemporalAdjusters.nextOrSame(day)
            })
        }
    }

    private object English : Tongue(
        Locale.ENGLISH,
        "a/an/one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen",
        "day/days week/weeks month/months year/years"
    ) {
        private val afterTomorrow = pattern("(?:the )?day after tomorrow")
        private val beforeYesterday = pattern("(?:the )?day before yesterday")
        private val ahead = pattern("in $count")
        private val fromNow = pattern("$WHOLE_NUMBER$count from now")
        private val ago = pattern("$WHOLE_NUMBER$count ago")
        private val turnOfDay = pattern("(next|this|last) (${days.keys.joinToString("|")})")

        override fun find(text: String, today: LocalDate): Pair<String, LocalDate>? {
            afterTomorrow.find(text)?.let { return it.value to today.plusDays(2) }
            beforeYesterday.find(text)?.let { return it.value to today.minusDays(2) }
            (ahead.find(text) ?: fromNow.find(text))?.let { match -> return counted(match, today, ago = false)?.let { match.value to it } }
            ago.find(text)?.let { match -> return counted(match, today, ago = true)?.let { match.value to it } }
            val match = turnOfDay.find(text) ?: return null
            val day = days.getValue(match.groupValues[2].lowercase())
            return match.value to when (match.groupValues[1].lowercase()) {
                // The one of the next week: the first to come is "this" one.
                "next" -> today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).with(TemporalAdjusters.nextOrSame(day))
                "last" -> today.with(TemporalAdjusters.previous(day))
                else -> today.with(TemporalAdjusters.nextOrSame(day))
            }
        }
    }

    private fun tongueOf(language: String): Tongue? = when (language) {
        "IT" -> Italian
        "EN" -> English
        else -> null
    }

    /** The days said anywhere in [text], and where. */
    fun allIn(text: String, today: LocalDate): List<Pair<IntRange, LocalDate>> = WORD_END.findAll(text).mapNotNull { match ->
        val end = match.range.last + 1
        val before = text.substring((end - MAX_CHARS).coerceAtLeast(0), end)
        val (written, date) = Italian.find(before, today) ?: English.find(before, today) ?: return@mapNotNull null
        end - written.length until end to date
    }.toList()

    /**
     * What can take the place of the day at the end of [text], or follow it, in the first of [languages] that reads it.
     * [monthFirst]: as in American English.
     */
    fun endOf(text: String, today: LocalDate, languages: List<String>, monthFirst: Boolean): Sums.Sum? {
        val end = text.takeLast(MAX_CHARS)
        if (end.lastOrNull()?.isLetter() != true) return null
        for (tongue in languages.mapNotNull(::tongueOf)) {
            val (written, date) = tongue.find(end, today) ?: continue
            val isMonthFirst = monthFirst && tongue === English
            val month = date.month.getDisplayName(TextStyle.FULL, tongue.locale)
            val weekday = date.dayOfWeek.getDisplayName(TextStyle.FULL, tongue.locale)
            val dayAndMonth = if (isMonthFirst) "$month ${date.dayOfMonth}" else "${date.dayOfMonth} $month"
            val comma = if (isMonthFirst) "," else ""
            // So far away the day of the week tells little, and the bar has no room for both.
            val isFar = date.year != today.year && abs(ChronoUnit.DAYS.between(today, date)) > YEAR_AFTER_DAYS
            val short = if (isFar) "$dayAndMonth$comma ${date.year}" else dayAndMonth
            val full = if (isFar) short else "$weekday$comma $dayAndMonth"
            return Sums.Sum(written, if (written[0].isUpperCase()) full.replaceFirstChar(Char::uppercaseChar) else full, " ($short)")
        }
        return null
    }
}
