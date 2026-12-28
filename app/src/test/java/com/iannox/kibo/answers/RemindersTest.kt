package com.iannox.kibo.answers

import com.iannox.kibo.answers.Reminders.Reminder
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemindersTest {
    /** A Monday, at three in the afternoon. */
    private val now = LocalDateTime.of(2026, 12, 28, 15, 0)

    private fun rings(hour: Int, minute: Int, text: String) = assertEquals(text, Reminder(alarm = LocalTime.of(hour, minute)), Reminders.find(text, now))
    private fun lasts(minutes: Int, text: String, isFromNow: Boolean = true) =
        assertEquals(text, Reminder(seconds = minutes * 60, isFromNow = isFromNow), Reminders.find(text, now))

    @Test
    fun findsAlarms() {
        rings(7, 0, "sveglia alle 7")
        rings(7, 30, "svegliami alle 7.30")
        rings(6, 45, "Domani sveglia alle 6:45!")
        rings(20, 0, "sveglia alle 8 di sera")
        rings(17, 0, "sveglia alle 17")
        rings(7, 0, "Wake me up at 7 am")
        rings(7, 0, "set an alarm for tomorrow at 7")
    }

    @Test
    fun anAlarmIsOnlyForTheNextTimeItIsThatHour() {
        for (text in listOf("sveglia venerdì alle 7", "sveglia dopodomani alle 7", "sveglia oggi alle 7")) assertNull(text, Reminders.find(text, now))
    }

    @Test
    fun findsTimers() {
        lasts(20, "arrivo tra 20 minuti")
        lasts(60, "fra un'ora")
        lasts(90, "tra un'ora e mezza")
        lasts(140, "tra 2 ore e 20")
        lasts(30, "tra mezz'ora")
        lasts(15, "tra un quarto d'ora")
        lasts(10, "timer 10 minuti", isFromNow = false)
        lasts(5, "set a timer for five minutes", isFromNow = false)
        lasts(90, "back in an hour and a half")
        lasts(20, "in 20 min")
    }

    @Test
    fun aTimerRunsFromWhenItWasSaid() {
        val said = Reminder(seconds = 20 * 60, isFromNow = true)
        assertEquals(20 * 60, said.after(gone = 5)?.seconds)
        assertEquals(15 * 60, said.after(gone = 5 * 60)?.seconds)
        assertEquals(30, said.after(gone = 20 * 60 - 30)?.seconds)
        assertNull(said.after(gone = 20 * 60))
        assertEquals(10 * 60, Reminder(seconds = 10 * 60).after(gone = 3600)?.seconds)
    }

    @Test
    fun theEndOfWhatIsWrittenIsWhatCounts() {
        assertEquals(20 * 60, Reminders.endOf("arrivo tra 20 minuti", now)?.seconds)
        assertEquals(20 * 60, Reminders.endOf("arrivo tra 20 minuti ", now)?.seconds)
        assertEquals(LocalTime.of(7, 0), Reminders.endOf("sveglia alle 7 domani", now)?.alarm)
        for (text in listOf("tra 20 minuti ti chiamo", "sveglia alle 7 e poi", "sveglia alle 7. Ciao", "sveglia alle ")) assertNull(text, Reminders.endOf(text, now))
    }

    @Test
    fun mostTextsAskForNothing() {
        for (text in listOf("", "ciao", "20 minuti fa", "ci metto 20 minuti", "fatto in 20 minuti", "tra 3 giorni", "tra 30 ore", "alle 7", "sveglia!", "la sveglia di 7 euro"))
            assertNull(text, Reminders.find(text, now))
    }
}
