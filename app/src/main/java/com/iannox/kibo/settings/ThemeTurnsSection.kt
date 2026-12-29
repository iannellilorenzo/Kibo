package com.iannox.kibo.settings

import android.app.TimePickerDialog
import android.text.format.DateFormat
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.themes.DayHours
import com.iannox.kibo.themes.ThemeHours
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.themes.ThemeSlot
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.rowSubtitle
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One theme for good, or two and what makes them take turns. */
internal class ThemeTurnsSection(private val activity: SettingsActivity, private val onChange: () -> Unit) {
    private val clock = activity.column {
        addView(hourRow(R.string.theme_day_from, ThemeSettings.THEME_DAY_FROM))
        addView(hourRow(R.string.theme_night_from, ThemeSettings.THEME_NIGHT_FROM))
    }
    private val sunHours = activity.rowSubtitle("", bottomDp = 8)
    private val sunShift = activity.sliderRow(R.string.theme_sun_shift, R.string.theme_sun_shift_desc, ThemeSettings.THEME_SUN_SHIFT_MIN, "min", step = 5)
    private val turns = activity.column {
        val ways = listOf(
            ThemeHours.AS_PHONE to context.getString(R.string.theme_turns_phone),
            ThemeHours.BY_CLOCK to context.getString(R.string.theme_turns_clock),
            ThemeHours.BY_SUN to context.getString(R.string.theme_turns_sun)
        )
        addView(activity.segmentedSelector(R.string.theme_turns, ThemeSettings.THEME_TURNS, ways, onPick = ::changed).apply {
            layoutParams = fullWidth().apply { bottomMargin = context.dp(8) }
        })
        addView(sunHours)
        addView(sunShift)
        addView(clock)
    }
    val view = activity.column {
        addView(activity.switchRow(R.string.theme_follows_phone, R.string.theme_follows_phone_desc, ThemeSettings.THEME_FOLLOWS_PHONE) { on ->
            if (on) ThemeSlot.startPair(activity, now = ThemeSlot.current(activity))
            changed()
        })
        addView(turns)
    }

    init {
        refresh()
        activity.settingRowRefreshers += ::refresh
    }

    private fun changed() {
        refresh()
        onChange()
    }

    private fun refresh() {
        turns.isVisible = ThemeSettings.THEME_FOLLOWS_PHONE.get(activity)
        val way = ThemeSettings.THEME_TURNS.get(activity)
        val sun = if (way == ThemeHours.BY_SUN) ThemeHours.sun(activity) else null
        sunHours.isVisible = way == ThemeHours.BY_SUN
        sunShift.isVisible = sun != null
        // With no sun to go by, the hours decide.
        clock.isVisible = way == ThemeHours.BY_CLOCK || way == ThemeHours.BY_SUN && sun == null
        if (way == ThemeHours.BY_SUN) sunHours.text = sunText(sun)
    }

    private fun sunText(sun: DayHours?): String = with(activity) {
        when (sun) {
            null -> getString(R.string.theme_sun_unknown)
            DayHours.ALWAYS -> getString(R.string.theme_sun_always)
            DayHours.NEVER -> getString(R.string.theme_sun_never)
            else -> {
                val shifted = ThemeHours.of(this)
                val city = ZoneId.systemDefault().id.substringAfterLast('/').replace('_', ' ')
                getString(R.string.theme_sun_hours, city, hour(shifted.from), hour(shifted.to))
            }
        }
    }

    private fun hourRow(title: Int, setting: IntSetting): View {
        fun pick(minutes: Int) {
            setting.set(activity, minutes)
            changed()
        }
        activity.changeables.add(setting, activity.getString(title), ::hour, ::pick)
        return activity.tapRow(title, { hour(setting.get(activity)) }) {
            val now = setting.get(activity)
            val dialog = TimePickerDialog(activity, { _, hour, minute -> pick(hour * 60 + minute) }, now / 60, now % 60, DateFormat.is24HourFormat(activity))
            dialog.show()
            ScreenTheme.styleDialog(dialog)
        }
    }

    private fun hour(minutes: Int): String =
        LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(activity)) "H:mm" else "h:mm a"))
}
