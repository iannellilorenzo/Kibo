package com.iannox.kibo.answers

import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup


/** What Kibo works out from the text being written. */
internal object AnswerSettings : SettingsArea() {
    /** Whether the suggestion bar works out the sum being written. */
    val SUMS = bool("sums", true, SettingsGroup.HELPERS)

    /** Whether the suggestion bar tells the date of a day it takes counting to find, see [Dates]. */
    val DATES = bool("dates", true, SettingsGroup.HELPERS)

    /** Whether the suggestion bar tells what time it is here when it is another somewhere else, see [TimeZones]. */
    val TIME_ZONES = bool("time_zones", true, SettingsGroup.HELPERS)

    const val ALARMS_NEVER = 0
    const val ALARMS_AS_WRITTEN = 1
    const val ALARMS_CLIPS_TOO = 2

    /** Where [Reminders] are looked for, to set them in the phone's clock. */
    val ALARMS = int("alarms", ALARMS_CLIPS_TOO, ALARMS_NEVER..ALARMS_CLIPS_TOO, SettingsGroup.HELPERS)

    /** Whether the clock sets them without coming up. */
    val ALARMS_AT_ONCE = bool("alarms_at_once", true, SettingsGroup.HELPERS)

    const val CONVERT_NOTHING = 0
    const val CONVERT_TO_METRIC = 1
    const val CONVERT_BOTH_WAYS = 2

    /** Which measures the suggestion bar puts in the other system. */
    val CONVERSIONS = int("conversions", CONVERT_TO_METRIC, CONVERT_NOTHING..CONVERT_BOTH_WAYS, SettingsGroup.HELPERS)
}
