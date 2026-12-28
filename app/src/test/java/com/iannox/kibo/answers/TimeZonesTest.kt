package com.iannox.kibo.answers

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimeZonesTest {
    private val now = ZonedDateTime.of(2026, 12, 28, 10, 0, 0, 0, ZoneId.of("Europe/Rome"))

    private fun of(text: String, is24Hour: Boolean = true, now: ZonedDateTime = this.now) = TimeZones.endOf(text, now, listOf("IT", "EN"), is24Hour)

    private fun comes(result: String, equation: String, text: String, is24Hour: Boolean = true) =
        assertEquals(text, result to equation, of(text, is24Hour)?.let { it.result to it.equation })

    @Test
    fun tellsTheTimeHere() {
        comes("le 21:00", " (qui 21:00)", "ci sentiamo le 15 a New York")
        comes("alle 0:30 del giorno dopo", " (qui 0:30 del giorno dopo)", "alle 15.30 a los angeles")
        comes("alle 23:00 del giorno prima", " (qui 23:00 del giorno prima)", "alle 7 a Tokyo")
        comes("at 9 pm", " (9 pm here)", "call me at 3pm in New York", is24Hour = false)
        comes("at 12 am the next day", " (12 am the next day here)", "meet at 3 pm PST", is24Hour = false)
    }

    @Test
    fun keepsAFromAndATo() = comes("dalle 15:00 alle 17:00", " (qui 15:00–17:00)", "dalle 9 alle 11 a New York")

    @Test
    fun oneIsWrittenItsOwnWay() {
        comes("all'1:00 del giorno dopo", " (qui 1:00 del giorno dopo)", "alle 19 a New York")
        comes("alle 19:00", " (qui 19:00)", "all'1 del pomeriggio a New York")
    }

    @Test
    fun followsSummerTime() =
        assertEquals("le 20:00", of("le 15 a New York", now = now.withMonth(3).withDayOfMonth(20))?.result)

    @Test
    fun saysNothingOfTheRest() {
        for (text in listOf("le 15 a Parigi", "le 15", "15 a New York", "a New York", "le 15 a casa", "alle 9 est", "sono le 15 a Newark", "costa 15.30 a Londra"))
            assertNull(text, of(text))
    }
}
