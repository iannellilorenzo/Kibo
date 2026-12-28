package com.iannox.kibo.answers

import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Tells what time it is here when it is the time a text ends with somewhere else: "le 15 a New York", "3 pm PST". */
internal object TimeZones {
    private const val MAX_CHARS = 72

    private val PLACES = """
        America/New_York=new york|boston|miami|washington|philadelphia|filadelfia|atlanta|orlando
        America/Toronto=toronto|montreal|ottawa
        America/Chicago=chicago|dallas|houston|austin|new orleans
        America/Denver=denver
        America/Phoenix=phoenix
        America/Los_Angeles=los angeles|san francisco|san diego|seattle|las vegas|california|silicon valley
        America/Vancouver=vancouver
        Pacific/Honolulu=honolulu|hawaii
        America/Mexico_City=mexico city|città del messico
        America/Havana=l'avana|avana|havana|cuba
        America/Bogota=bogotà|bogota|colombia
        America/Lima=lima|perù|peru
        America/Santiago=santiago del cile|santiago de chile
        America/Caracas=caracas|venezuela
        America/Argentina/Buenos_Aires=buenos aires|argentina
        America/Sao_Paulo=san paolo|são paulo|sao paulo|rio de janeiro|rio
        Atlantic/Azores=azzorre|azores
        Atlantic/Canary=canarie|canary islands|tenerife|gran canaria
        Atlantic/Reykjavik=reykjavik|islanda|iceland
        Europe/London=londra|london|inghilterra|england|regno unito|uk|scozia|scotland|edimburgo|edinburgh|manchester
        Europe/Dublin=dublino|dublin|irlanda|ireland
        Europe/Lisbon=lisbona|lisbon|portogallo|portugal|porto
        Europe/Paris=parigi|paris|francia|france
        Europe/Madrid=madrid|barcellona|barcelona
        Europe/Rome=roma|rome|milano|milan|italia|italy
        Europe/Berlin=berlino|berlin|monaco di baviera|munich|francoforte|frankfurt|germania|germany
        Europe/Amsterdam=amsterdam|olanda|paesi bassi|netherlands
        Europe/Brussels=bruxelles|brussels|belgio|belgium
        Europe/Zurich=zurigo|zurich|ginevra|geneva|svizzera|switzerland
        Europe/Vienna=vienna|austria
        Europe/Prague=praga|prague
        Europe/Warsaw=varsavia|warsaw|polonia|poland
        Europe/Stockholm=stoccolma|stockholm|svezia|sweden
        Europe/Oslo=oslo|norvegia|norway
        Europe/Copenhagen=copenaghen|copenhagen|danimarca|denmark
        Europe/Athens=atene|athens|grecia|greece
        Europe/Helsinki=helsinki|finlandia|finland
        Europe/Bucharest=bucarest|bucharest|romania
        Europe/Sofia=sofia|bulgaria
        Europe/Kyiv=kiev|kyiv|ucraina|ukraine
        Europe/Istanbul=istanbul|turchia|turkey
        Europe/Moscow=mosca|moscow
        Africa/Casablanca=casablanca|marrakech|marocco|morocco
        Africa/Tunis=tunisi|tunis|tunisia
        Africa/Cairo=il cairo|cairo|egitto|egypt
        Africa/Lagos=lagos|nigeria
        Africa/Nairobi=nairobi|kenya
        Africa/Johannesburg=johannesburg|città del capo|cape town|sudafrica|south africa
        Asia/Jerusalem=gerusalemme|jerusalem|tel aviv|israele|israel
        Asia/Riyadh=riad|riyadh|arabia saudita|saudi arabia
        Asia/Qatar=doha|qatar
        Asia/Dubai=dubai|abu dhabi|emirati|emirates
        Asia/Tehran=teheran|tehran|iran
        Asia/Karachi=karachi|pakistan
        Asia/Kolkata=mumbai|nuova delhi|new delhi|delhi|bangalore|calcutta|kolkata|india
        Asia/Dhaka=dacca|dhaka|bangladesh
        Asia/Bangkok=bangkok|thailandia|thailand
        Asia/Ho_Chi_Minh=hanoi|ho chi minh|vietnam
        Asia/Jakarta=giacarta|jakarta
        Asia/Makassar=bali
        Asia/Singapore=singapore
        Asia/Kuala_Lumpur=kuala lumpur|malesia|malaysia
        Asia/Manila=manila|filippine|philippines
        Asia/Hong_Kong=hong kong
        Asia/Shanghai=pechino|beijing|shanghai|shenzhen|cina|china
        Asia/Taipei=taipei|taiwan
        Asia/Seoul=seul|seoul|corea del sud|corea|south korea|korea
        Asia/Tokyo=tokyo|tokio|osaka|kyoto|giappone|japan
        Australia/Perth=perth
        Australia/Brisbane=brisbane
        Australia/Sydney=sydney|melbourne|canberra
        Pacific/Auckland=auckland|wellington|nuova zelanda|new zealand
    """.trimIndent().lines().flatMap { line -> line.substringAfter('=').split('|').map { it to line.substringBefore('=') } }.toMap()

    /** As people use them: "EST" in summer too. */
    private val LETTERS = mapOf(
        "ET" to "America/New_York", "EST" to "America/New_York", "EDT" to "America/New_York", "CST" to "America/Chicago", "CDT" to "America/Chicago",
        "MST" to "America/Denver", "MDT" to "America/Denver", "PT" to "America/Los_Angeles", "PST" to "America/Los_Angeles", "PDT" to "America/Los_Angeles",
        "GMT" to "UTC", "UTC" to "UTC", "BST" to "Europe/London", "CET" to "Europe/Paris", "CEST" to "Europe/Paris", "IST" to "Asia/Kolkata", "JST" to "Asia/Tokyo"
    )

    private const val ITALIAN_LEADS = "(?:verso |per )?le(?: ore)?|(?:verso |per )?l['’]"
    private val AT_THE_END = Regex(
        "(?i)${ClockTimes.shape("${ClockTimes.LEADS}|$ITALIAN_LEADS")}" +
            " (?:(a|ad|in|di|alle|ora di|ora|at) )?(?:(${PLACES.keys.joinToString("|")})(?: time)?|((?-i:${LETTERS.keys.joinToString("|")})))\\z"
    )
    private val ITALIAN_SAYS = Regex("(?:.*l[e'’]|ore|.*l[e'’] ore|a)", RegexOption.IGNORE_CASE)
    private val ITALIAN_LINKS = setOf("a", "ad", "di", "alle", "ora di", "ora")

    /** What can take the place of the time at the end of [text], or follow it: the same moment where [now] is. */
    fun endOf(text: String, now: ZonedDateTime, languages: List<String>, is24Hour: Boolean): Sums.Sum? {
        val match = AT_THE_END.find(text.takeLast(MAX_CHARS)) ?: return null
        val time = ClockTimes.read(match) ?: return null
        val (link, place, letters) = match.groupValues.drop(ClockTimes.GROUPS + 1)
        val zone = ZoneId.of(PLACES[place.lowercase()] ?: LETTERS.getValue(letters))
        val there = now.withZoneSameInstant(zone)
        fun here(time: LocalTime) = there.with(time).withZoneSameInstant(now.zone)
        val start = here(time.start)
        if (start.toLocalTime() == time.start) return null

        val isItalian = when {
            time.lead.isNotEmpty() -> ITALIAN_SAYS.matches(time.lead)
            link.isNotEmpty() && link.lowercase() != "in" -> link.lowercase() in ITALIAN_LINKS
            else -> languages.firstOrNull() == "IT"
        }
        val format = DateTimeFormatter.ofPattern(if (is24Hour) "H:mm" else "h:mm a", Locale.ENGLISH)
        fun written(time: ZonedDateTime) = time.format(format).lowercase().let { if (is24Hour) it else it.replace(":00", "") }
        val end = time.end?.let(::here)
        val shift = when (ChronoUnit.DAYS.between(there.toLocalDate(), start.toLocalDate())) {
            0L -> ""
            1L -> if (isItalian) " del giorno dopo" else " the next day"
            else -> if (isItalian) " del giorno prima" else " the day before"
        }
        val lead = if (match.groupValues[1].isEmpty()) "" else match.groupValues[1] + " "
        val result = led(lead, written(start)) + end?.let { led(time.between, written(it)) }.orEmpty() + shift
        val short = written(start) + end?.let { "–" + written(it) }.orEmpty() + shift
        return Sums.Sum(match.value, result, if (isItalian) " (qui $short)" else " ($short here)")
    }

    /** "alle 21", but "all'1". */
    private fun led(lead: String, time: String): String {
        val bare = lead.trimEnd()
        val isOne = time.startsWith("1:") || time.startsWith("1 ")
        return when {
            isOne && bare.endsWith("le", ignoreCase = true) -> bare.dropLast(1) + "'" + time
            !isOne && (bare.endsWith('\'') || bare.endsWith('’')) -> bare.dropLast(1) + "e " + time
            bare.endsWith('\'') || bare.endsWith('’') -> bare + time
            else -> lead + time
        }
    }
}
