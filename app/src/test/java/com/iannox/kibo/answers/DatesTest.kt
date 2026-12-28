package com.iannox.kibo.answers

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DatesTest {
    /** A Monday. */
    private val today = LocalDate.of(2026, 12, 28)

    private fun of(text: String, vararg languages: String = arrayOf("IT"), monthFirst: Boolean = false, on: LocalDate = today) =
        Dates.endOf(text, on, languages.toList(), monthFirst)

    private fun comes(expected: String, text: String, vararg languages: String = arrayOf("IT")) =
        assertEquals(text, expected, of(text, *languages)?.result)

    @Test
    fun countsDaysWeeksMonthsAndYears() {
        comes("lunedì 18 gennaio", "ci vediamo tra 3 settimane")
        comes("lunedì 18 gennaio", "fra tre settimane")
        comes("giovedì 7 gennaio", "tra 10 giorni")
        comes("domenica 28 febbraio", "tra due mesi")
        comes("28 dicembre 2027", "tra un anno")
        comes("venerdì 25 dicembre", "3 giorni fa")
        comes("mercoledì 30 dicembre", "dopodomani")
        comes("sabato 26 dicembre", "l’altro ieri")
        comes("Monday 18 January", "in 3 weeks", "EN")
        comes("Monday 21 December", "a week ago", "EN")
        comes("Wednesday 30 December", "the day after tomorrow", "EN")
    }

    @Test
    fun findsTheDayOfTheWeek() {
        comes("venerdì 1 gennaio", "venerdì prossimo")
        comes("venerdì 1 gennaio", "venerdi prossimo")
        comes("venerdì 1 gennaio", "questo venerdì")
        comes("venerdì 25 dicembre", "venerdì scorso")
        comes("lunedì 4 gennaio", "lunedì prossimo")
        comes("lunedì 28 dicembre", "questo lunedì")
        comes("domenica 27 dicembre", "domenica scorsa")
        comes("Friday 1 January", "this Friday", "EN")
        comes("Friday 8 January", "next Friday", "EN")
        comes("Friday 25 December", "last friday", "EN")
        assertEquals("on a Sunday the next week is near", "Friday 1 January", of("next Friday", "EN", on = today.minusDays(1))?.result)
    }

    @Test
    fun itCanBeKeptBesideWhatWasWritten() {
        val sum = of("Venerdì prossimo")!!
        assertEquals("Venerdì prossimo", sum.written)
        assertEquals("Venerdì 1 gennaio", sum.result)
        assertEquals(" (1 gennaio)", sum.equation)
        assertEquals("Monday, January 18", of("in 3 weeks", "EN", monthFirst = true)?.result)
        of("in a year", "EN", monthFirst = true)!!.let {
            assertEquals("December 28, 2027", it.result)
            assertEquals(" (December 28, 2027)", it.equation)
        }
    }

    @Test
    fun leavesAloneWhatNeedsNoCounting() {
        for (text in listOf(
            "domani", "venerdì", "tra 3 ore", "tra 3", "tra poco", "tra 0 giorni", "tra 500 anni", "2-3 giorni fa", "2 o 3 giorni fa",
            "2 anni e 3 mesi fa", "1,5 anni fa", "in 3 giorni", "contra 3 giorni", "questo venerdi", "tra 3 giorni ", ""
        )) assertNull(text, of(text))
        assertNull(of("in 3 weeks"))
        comes("Monday 18 January", "in 3 weeks", "IT", "EN")
    }
}
