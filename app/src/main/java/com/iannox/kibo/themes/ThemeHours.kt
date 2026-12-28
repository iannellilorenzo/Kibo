package com.iannox.kibo.themes

import android.content.Context
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/** When day comes and goes, in minutes from midnight. Day is on across midnight if it comes after it goes. */
internal data class DayHours(val from: Int, val to: Int) {
    fun isDay(minute: Int) = if (from <= to) minute in from until to else minute >= from || minute < to

    fun minutesToTurn(minute: Int): Int = listOf(from, to).minOf { (it - minute - 1).mod(MINUTES) + 1 }

    fun shiftedBy(minutes: Int) =
        if (this == ALWAYS || this == NEVER) this else DayHours((from + minutes).mod(MINUTES), (to + minutes).mod(MINUTES))

    companion object {
        const val MINUTES = 24 * 60
        val ALWAYS = DayHours(0, MINUTES)
        val NEVER = DayHours(0, 0)
    }
}

/** Which of the two themes is on when they do not follow the phone: by the clock, or by the sun. */
internal object ThemeHours {
    const val AS_PHONE = 0
    const val BY_CLOCK = 1
    const val BY_SUN = 2

    /** The city a time zone is named after, near enough to the user to know the sun without asking where they are. */
    class Place(val latitude: Double, val longitude: Double)

    private var known: Pair<String, Place?>? = null

    fun of(context: Context, now: ZonedDateTime = ZonedDateTime.now()): DayHours {
        if (KiboPrefs.THEME_TURNS.get(context) == BY_SUN) {
            sun(context, now)?.let { return it.shiftedBy(KiboPrefs.THEME_SUN_SHIFT_MIN.get(context)) }
        }
        return DayHours(KiboPrefs.THEME_DAY_FROM.get(context), KiboPrefs.THEME_NIGHT_FROM.get(context))
    }

    fun isNight(context: Context, now: ZonedDateTime = ZonedDateTime.now()) = !of(context, now).isDay(minuteOf(now))

    /** Null while no hour matters: one theme only, or the phone's own light and dark. */
    fun msToTurn(context: Context, now: ZonedDateTime = ZonedDateTime.now()): Long? {
        if (!KiboPrefs.THEME_FOLLOWS_PHONE.get(context) || KiboPrefs.THEME_TURNS.get(context) == AS_PHONE) return null
        return of(context, now).minutesToTurn(minuteOf(now)) * 60_000L - now.second * 1000L
    }

    /** Null in a zone with no place, as one set by its distance from Greenwich. */
    fun sun(context: Context, now: ZonedDateTime = ZonedDateTime.now()): DayHours? {
        val zone = now.zone.id
        val place = known?.takeIf { it.first == zone } ?: (zone to readPlace(context, zone)).also { known = it }
        return place.second?.let { sunAt(it, now.toLocalDate(), now.zone) }
    }

    private fun readPlace(context: Context, zone: String): Place? =
        context.resources.openRawResource(R.raw.time_zone_places).bufferedReader().useLines { find(it, zone) }

    fun find(lines: Sequence<String>, zone: String): Place? {
        val (_, latitude, longitude) = lines.firstOrNull { it.startsWith("$zone ") }?.split(' ') ?: return null
        return Place(latitude.toDouble(), longitude.toDouble())
    }

    private fun minuteOf(time: ZonedDateTime) = time.hour * 60 + time.minute

    /** The sunrise equation, right to a couple of minutes. */
    fun sunAt(place: Place, date: LocalDate, zone: ZoneId): DayHours {
        // Days from noon of January 1st, 2000, when it is noon at the place.
        val noon = date.toEpochDay() - DAYS_TO_2000 - place.longitude / 360
        val anomaly = Math.toRadians((357.5291 + 0.98560028 * noon).mod(360.0))
        val center = 1.9148 * sin(anomaly) + 0.02 * sin(2 * anomaly) + 0.0003 * sin(3 * anomaly)
        val longitude = Math.toRadians((Math.toDegrees(anomaly) + center + 180 + 102.9372).mod(360.0))
        val transit = noon + 0.0053 * sin(anomaly) - 0.0069 * sin(2 * longitude)
        val declination = asin(sin(longitude) * sin(Math.toRadians(23.4397)))
        val latitude = Math.toRadians(place.latitude)
        // Its upper edge, lifted by the air, shows before its center is up.
        val halfDay = (sin(Math.toRadians(-0.833)) - sin(latitude) * sin(declination)) / (cos(latitude) * cos(declination))
        if (halfDay <= -1) return DayHours.ALWAYS
        if (halfDay >= 1) return DayHours.NEVER
        val half = Math.toDegrees(acos(halfDay)) / 360
        fun minuteAt(day: Double): Int {
            val seconds = ((day + DAYS_TO_2000 + 0.5) * 86_400).toLong()
            return minuteOf(Instant.ofEpochSecond(seconds).atZone(zone))
        }
        return DayHours(minuteAt(transit - half), minuteAt(transit + half))
    }

    private const val DAYS_TO_2000 = 10_957
}
