package com.iannox.kibo.themes

import com.iannox.kibo.FakeContext
import com.iannox.kibo.KiboPrefs
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeHoursTest {
    private val context = FakeContext(File("unused"))
    private val rome = ZoneId.of("Europe/Rome")

    private fun at(hour: Int, minute: Int, second: Int = 0) = ZonedDateTime.of(2026, 12, 27, hour, minute, second, 0, rome)
    private fun placeOf(zone: String) = File("src/main/res/raw/time_zone_places.txt").useLines { ThemeHours.find(it, zone) }
    private fun sunIn(zone: String, date: String) = ThemeHours.sunAt(placeOf(zone)!!, LocalDate.parse(date), ZoneId.of(zone))

    private fun assertNear(from: String, to: String, sun: DayHours) {
        fun minutes(time: String) = time.split(':').let { (h, m) -> h.toInt() * 60 + m.toInt() }
        assertTrue("$sun", abs(minutes(from) - sun.from) <= 4 && abs(minutes(to) - sun.to) <= 4)
    }

    private fun turnByClock(day: Int, night: Int) {
        KiboPrefs.THEME_FOLLOWS_PHONE.set(context, true)
        KiboPrefs.THEME_TURNS.set(context, ThemeHours.BY_CLOCK)
        KiboPrefs.THEME_DAY_FROM.set(context, day)
        KiboPrefs.THEME_NIGHT_FROM.set(context, night)
    }

    @Test
    fun theClockTurnsTheTheme() {
        turnByClock(day = 7 * 60, night = 20 * 60 + 30)
        assertTrue(ThemeHours.isNight(context, at(6, 59)))
        assertFalse(ThemeHours.isNight(context, at(7, 0)))
        assertFalse(ThemeHours.isNight(context, at(20, 29)))
        assertTrue(ThemeHours.isNight(context, at(20, 30)))
    }

    @Test
    fun dayCanGoPastMidnight() {
        turnByClock(day = 10 * 60, night = 60)
        assertFalse(ThemeHours.isNight(context, at(0, 30)))
        assertTrue(ThemeHours.isNight(context, at(1, 0)))
        assertFalse(ThemeHours.isNight(context, at(23, 0)))
    }

    @Test
    fun theNextTurnIsNeverNow() {
        turnByClock(day = 7 * 60, night = 20 * 60)
        assertEquals(30_000L, ThemeHours.msToTurn(context, at(6, 59, 30)))
        assertEquals(13 * 3_600_000L, ThemeHours.msToTurn(context, at(7, 0)))
        assertEquals(11 * 3_600_000L, ThemeHours.msToTurn(context, at(20, 0)))
        KiboPrefs.THEME_TURNS.set(context, ThemeHours.AS_PHONE)
        assertNull(ThemeHours.msToTurn(context, at(7, 0)))
    }

    @Test
    fun theSunIsWhereAlmanacsSay() {
        assertNear("7:37", "16:44", sunIn("Europe/Rome", "2026-12-27"))
        assertNear("5:35", "20:48", sunIn("Europe/Rome", "2026-06-21"))
        assertNear("5:41", "20:05", sunIn("Australia/Sydney", "2026-12-21"))
        assertNear("7:17", "16:32", sunIn("America/New_York", "2026-12-21"))
    }

    @Test
    fun nearThePolesItStaysUpOrDown() {
        assertEquals(DayHours.ALWAYS, sunIn("Arctic/Longyearbyen", "2026-06-21"))
        assertEquals(DayHours.NEVER, sunIn("Arctic/Longyearbyen", "2026-12-21"))
        assertTrue(DayHours.ALWAYS.shiftedBy(30).isDay(0))
        assertFalse(DayHours.NEVER.shiftedBy(30).isDay(10))
    }

    @Test
    fun oldNamesOfZonesHaveAPlaceAndPlainOffsetsNone() {
        assertEquals(placeOf("Asia/Kolkata")!!.latitude, placeOf("Asia/Calcutta")!!.latitude, 0.0)
        assertNull(placeOf("GMT+1"))
    }
}
