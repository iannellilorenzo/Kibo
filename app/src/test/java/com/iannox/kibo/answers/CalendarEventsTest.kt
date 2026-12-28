package com.iannox.kibo.answers

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalendarEventsTest {
    /** A Monday, at three in the afternoon. */
    private val copiedAt = LocalDateTime.of(2026, 12, 28, 15, 0)

    private fun find(text: String, monthFirst: Boolean = false) = CalendarEvents.find(text, copiedAt, 60, monthFirst)

    private fun comes(title: String, start: String, end: String, text: String) {
        val event = find(text) ?: throw AssertionError("nothing in $text")
        assertEquals(text, listOf(title, start, end), listOf(event.title, event.day.atTime(event.start!!).toString(), event.end.toString()))
    }

    private fun takesTheDay(title: String, day: String, text: String) {
        val event = find(text) ?: throw AssertionError("nothing in $text")
        assertEquals(text, listOf(title, day, null), listOf(event.title, event.day.toString(), event.start))
    }

    @Test
    fun findsTheDayAndTheTime() {
        comes("Cena", "2027-01-01T20:00", "2027-01-01T21:00", "cena venerdì prossimo alle 20")
        comes("Ci vediamo da Mario", "2026-12-29T20:30", "2026-12-29T21:30", "Ciao! Ci vediamo domani alle 20.30 da Mario?")
        comes("Dentista", "2027-01-12T09:15", "2027-01-12T10:15", "Dentista martedì 12 gennaio ore 9:15")
        comes("Riunione", "2027-01-12T15:30", "2027-01-12T16:30", "Riunione il 12/1 alle 3 e mezza del pomeriggio")
        comes("Dinner at Joe's", "2027-01-01T19:00", "2027-01-01T20:00", "Dinner at Joe's on Friday at 7pm")
        comes("Call", "2027-01-12T15:00", "2027-01-12T16:00", "Call on January 12th, 2027 at 3 p.m.")
        comes("Pranzo", "2026-12-30T12:00", "2026-12-30T13:00", "pranzo dopodomani a mezzogiorno")
    }

    @Test
    fun theEndMayBeToldToo() {
        comes("Corso", "2026-12-29T18:00", "2026-12-29T20:00", "Corso domani dalle 18 alle 20")
        comes("Open day", "2027-01-02T14:00", "2027-01-02T17:00", "Open day Saturday from 2 to 5 pm")
        comes("Festa", "2027-01-02T22:00", "2027-01-03T02:00", "festa sabato dalle 22 alle 2")
    }

    @Test
    fun aTimeMayBeOfTheAfternoon() {
        comes("Cena", "2026-12-29T20:00", "2026-12-29T21:00", "cena domani alle 8")
        comes("Colazione", "2026-12-29T08:00", "2026-12-29T09:00", "colazione domani alle 8")
        comes("Passo", "2026-12-28T17:00", "2026-12-28T18:00", "passo oggi alle 5")
        comes("Passo", "2026-12-28T17:00", "2026-12-28T18:00", "passo alle 5")
        comes("Passo", "2026-12-29T14:00", "2026-12-29T15:00", "passo alle 14")
    }

    @Test
    fun someDaysNeedNoTime() {
        takesTheDay("Compleanno di Anna", "2027-02-03", "Compleanno di Anna 3 febbraio")
        takesTheDay("Consegna", "2027-01-18", "consegna tra 3 settimane")
        takesTheDay("Scade", "2027-03-15", "Scade 2027-03-15")
    }

    @Test
    fun theTimeGoesWithTheClosestDay() =
        comes("La festa è", "2027-01-09T21:00", "2027-01-09T22:00", "Domani ti dico. La festa è sabato 9 gennaio alle 21")

    @Test
    fun anotherSentenceMaySayWhatItIs() =
        comes("Cena da Mario", "2026-12-29T20:00", "2026-12-29T21:00", "Domani alle 20. Cena da Mario")

    @Test
    fun knowsThePlace() {
        val event = find("Vieni in Via Roma 12, Milano. Riunione domani alle 15")
        assertEquals("Riunione" to "Via Roma 12, Milano", event?.title to event?.place)
        assertEquals("Ci vediamo", find("Ci vediamo domani alle 20 in Via Roma 12, Milano")?.title)
        assertNull(find("cena domani alle 20")?.place)
    }

    @Test
    fun numbersAreReadAsTheUserWritesThem() {
        assertEquals("2027-02-01", find("call 1/2 at 3 pm")?.day.toString())
        assertEquals("2027-01-02", find("call 1/2 at 3 pm", monthFirst = true)?.day.toString())
    }

    @Test
    fun mostTextsTellNothing() {
        for (text in listOf(
            "ciao", "domani piove", "Il tuo codice è 482913", "costa 20.30 euro", "aperti 24/7", "ci vediamo venerdì", "3 set da tennis",
            "1/2 bicchiere", "ogni venerdì", "ordine del 5 dicembre", "3 giorni fa alle 20", "31 febbraio", "alle 20 euro", "10:75", "from 3 people", "https://example.org/2027-01-12"
        )) assertNull(text, find(text))
    }
}
