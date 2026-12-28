package com.iannox.kibo.clipboard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import android.text.format.DateUtils
import com.iannox.kibo.R
import com.iannox.kibo.answers.AnswerSettings
import com.iannox.kibo.answers.CalendarEvents
import com.iannox.kibo.answers.Reminders
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/** Something to do with what a clip has in it, other than pasting it. */
internal data class ClipAction(val kind: Kind, val target: String, val event: CalendarEvents.Event? = null, val reminder: Reminders.Reminder? = null) {
    enum class Kind(val label: Int, val icon: Int = 0) {
        ALARM(R.string.clip_alarm, R.drawable.ic_clip_alarm),
        TIMER(R.string.clip_timer, R.drawable.ic_clip_timer),
        EVENT(R.string.clip_event, R.drawable.ic_clip_event),
        OPEN(R.string.clip_open),
        CALL(R.string.clip_call),
        WRITE(R.string.clip_write),
        MAP(R.string.clip_map)
    }

    /** What its button says of it: of a link, where it really goes. */
    val shown: String get() = if (kind == Kind.OPEN) CleanLinks.hostOf(target).removePrefix("www.") else target

    /** The day and the time of its [event], or those of its [reminder], as the phone writes them. */
    fun moment(context: Context): String {
        if (reminder != null) return reminder.alarm?.let {
            DateUtils.formatDateTime(context, millis(LocalDate.now().atTime(it)), DateUtils.FORMAT_SHOW_TIME)
        } ?: lengthOf(reminder.seconds)
        val event = event ?: return shown
        val time = if (event.start == null) 0 else DateUtils.FORMAT_SHOW_TIME
        val year = if (event.day < LocalDate.now().plusMonths(YEAR_AFTER_MONTHS)) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR
        return DateUtils.formatDateTime(
            context, millis(event.day.atTime(event.start ?: LocalTime.NOON)),
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL or time or year
        )
    }

    fun intent(context: Context): Intent = when (kind) {
        Kind.ALARM -> Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, reminder!!.alarm!!.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, reminder.alarm.minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, AnswerSettings.ALARMS_AT_ONCE.get(context))
        Kind.TIMER -> Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, reminder!!.seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, AnswerSettings.ALARMS_AT_ONCE.get(context))
        Kind.EVENT -> Intent(Intent.ACTION_INSERT, Events.CONTENT_URI).apply {
            val event = event!!
            // Calendars read a whole day here or in Greenwich: at noon it is the same one almost everywhere.
            val start = event.day.atTime(event.start ?: LocalTime.NOON)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, millis(start))
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, millis(event.end ?: start))
            putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, event.start == null)
            putExtra(Events.TITLE, event.title)
            putExtra(Events.DESCRIPTION, target)
            event.place?.let { putExtra(Events.EVENT_LOCATION, it) }
        }
        Kind.OPEN -> Intent(Intent.ACTION_VIEW, Uri.parse(if ("://" in target) target else "https://$target"))
        // The number is only written: calling is up to the user.
        Kind.CALL -> Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", target, null))
        Kind.WRITE -> Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", target, null))
        Kind.MAP -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(target)))
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        /** More would leave no room for the rest of the card. */
        private const val MOST = 3
        /** Any further, the day and the month alone may be of another year. */
        private const val YEAR_AFTER_MONTHS = 6L
        /** An app can only be handed so much. */
        private const val MAX_DESCRIPTION = 4_000

        private fun millis(time: LocalDateTime) = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        /** What the user wants to be offered for a clip that says [text], [copiedAtMs]. */
        fun offered(context: Context, text: String, copiedAtMs: Long): List<ClipAction> = listOfNotNull(timely(context, text, copiedAtMs, inBar = false)) +
            if (ClipboardSettings.CLIP_ACTIONS.get(context)) of(ClipboardSettings.cleanLinks(context, text)) else emptyList()

        /** For the clock, or else for the calendar, when [text] tells of a time: "tomorrow" is the day after it was copied. */
        fun timely(context: Context, text: String, copiedAtMs: Long, inBar: Boolean): ClipAction? {
            val copiedAt = LocalDateTime.ofInstant(Instant.ofEpochMilli(copiedAtMs), ZoneId.systemDefault())
            if (AnswerSettings.ALARMS.get(context) == AnswerSettings.ALARMS_CLIPS_TOO) Reminders.find(text, copiedAt)?.let {
                return it.after(gone = (System.currentTimeMillis() - copiedAtMs) / 1000)?.let(::of)
            }
            val events = ClipboardSettings.CLIP_EVENTS.get(context)
            if (events == ClipboardSettings.EVENTS_NEVER || inBar && events != ClipboardSettings.EVENTS_IN_BAR) return null
            return CalendarEvents.find(text, copiedAt, ClipboardSettings.CLIP_EVENT_MINUTES.get(context), monthFirst = Locale.getDefault().country == "US")
                ?.let { ClipAction(Kind.EVENT, text.take(MAX_DESCRIPTION), it) }
        }

        fun of(reminder: Reminders.Reminder) = ClipAction(if (reminder.alarm != null) Kind.ALARM else Kind.TIMER, "", reminder = reminder)

        /** "1 h 30 min", in no language. */
        internal fun lengthOf(seconds: Int): String =
            listOf(seconds / 3600 to "h", seconds / 60 % 60 to "min", seconds % 60 to "s")
                .filter { it.first > 0 }.joinToString(" ") { (count, unit) -> "$count $unit" }

        fun of(text: String): List<ClipAction> {
            val pieces = ClipPieces.find(text).mapNotNull {
                when (it.kind) {
                    ClipPieces.Kind.LINK -> ClipAction(Kind.OPEN, it.text)
                    ClipPieces.Kind.EMAIL -> ClipAction(Kind.WRITE, it.text)
                    ClipPieces.Kind.PHONE -> ClipAction(Kind.CALL, it.text)
                    ClipPieces.Kind.OTHER -> null
                }
            }
            return (pieces + listOfNotNull(Addresses.find(text)?.let { ClipAction(Kind.MAP, it) })).distinct().take(MOST)
        }
    }
}

/** Finds a street address by how it is written in Italian or in English. */
internal object Addresses {
    private const val MAX_CHARS_READ = 4_000
    private const val NAME = "\\p{Lu}[\\p{L}'’.]*"
    // "S. Donato", but not the start of the next sentence.
    private const val CITY_NAME = "\\p{Lu}(?:[\\p{L}'’]+|\\.)"
    private const val CITY = "$CITY_NAME(?: $CITY_NAME){0,2}(?: \\([A-Z]{2}\\))?"
    private const val LINKING = "(?:(?:di|da|de|dei|del|della|delle|degli|dello|e) |d['’]|dell['’])*"

    // "Via Mario" may be how something was sent: a number, a postal code or a city makes it a place.
    private val ITALIAN = Regex(
        "(?<!\\p{L})(?i:via|viale|v\\.le|piazza|p\\.zza|piazzale|piazzetta|corso|c\\.so|largo|vicolo|strada|contrada|lungomare|lungotevere|lungarno) " +
            "(?:\\d{1,2}°? )?$LINKING$NAME(?: $LINKING$NAME){0,5}" +
            "(?:(?:,? ?(?:n\\.? ?)?\\d{1,4}(?: ?/ ?\\w|[a-zA-Z])?(?![\\p{L}\\d]))(?:(?:,| -)?\\s\\d{5} $CITY|, $CITY)?|(?:,| -)?\\s\\d{5} $CITY|, $CITY)"
    )
    private val ENGLISH = Regex(
        "(?<![\\p{L}\\d.,])\\d{1,5}[A-Za-z]? (?:(?:$NAME|\\d{1,3}(?:st|nd|rd|th)) ){1,4}" +
            "(?:Street|St|Road|Rd|Avenue|Ave|Boulevard|Blvd|Lane|Ln|Drive|Dr|Square|Sq|Court|Ct|Place|Pl|Way|Highway|Hwy)(?!\\p{L})\\.?" +
            "(?:,\\s[\\p{Lu}\\d][\\p{L}\\d'’]+(?: [\\p{Lu}\\d][\\p{L}\\d'’]+){0,2}){0,3}"
    )

    fun find(text: String): String? = match(text)?.let { tidy(it.value) }

    fun match(text: String): MatchResult? = text.take(MAX_CHARS_READ).let { ITALIAN.find(it) ?: ENGLISH.find(it) }

    /** In one line, though it was written in two. */
    fun tidy(address: String) = address.replace(Regex("\\s+"), " ")
}
