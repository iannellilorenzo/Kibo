package com.iannox.kibo.bar

import com.iannox.kibo.answers.Reminders.Reminder

/** The alarm or the timer that what was just written asks for, until it is handed to the clock. */
internal class ReminderOffer {
    var shown: Reminder? = null
        private set
    // Handing it to the clock may start the field over, with its text still asking for it.
    private var handed: Reminder? = null

    /** True when that changes what is [shown]. */
    fun ask(asked: Reminder?): Boolean {
        if (asked == null) handed = null
        val next = asked.takeIf { it != handed }
        if (next == shown) return false
        shown = next
        return true
    }

    /** The clock has [reminder] now. True when that changes what is [shown]. */
    fun handOver(reminder: Reminder): Boolean {
        handed = reminder
        return ask(reminder)
    }
}
