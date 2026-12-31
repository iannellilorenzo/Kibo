package com.iannox.kibo.themes

import android.content.Context
import android.content.res.Configuration
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.PerApp

/** Where a choice of theme is kept: one for good, or two that take turns. */
enum class ThemeSlot(
    val mode: IntSetting,
    /** Which of [OwnThemes] is on with [ThemeSettings.THEME_OWN]. */
    val own: IntSetting,
    /** Which of the two it is, null for the one kept for good. */
    val night: Boolean?
) {
    ALWAYS(ThemeSettings.THEME_MODE, ThemeSettings.OWN_THEME, night = null),
    LIGHT(ThemeSettings.LIGHT_THEME_MODE, ThemeSettings.LIGHT_OWN_THEME, night = false),
    DARK(ThemeSettings.DARK_THEME_MODE, ThemeSettings.DARK_OWN_THEME, night = true);

    fun pick(context: Context) = ThemePick(mode.get(context), own.get(context), night)

    companion object {
        /** The one of the moment, in every app without a theme of its own. */
        fun current(context: Context): ThemeSlot = when {
            !ThemeSettings.THEME_FOLLOWS_PHONE.get(context) -> ALWAYS
            isDarkTurn(context) -> DARK
            else -> LIGHT
        }

        private fun isDarkTurn(context: Context) =
            if (ThemeSettings.THEME_TURNS.get(context) != ThemeHours.AS_PHONE) ThemeHours.isNight(context)
            // The app's own context: Settings may be forced dark by its AMOLED option.
            else context.applicationContext.isNight()

        fun inUse(context: Context) = if (ThemeSettings.THEME_FOLLOWS_PHONE.get(context)) listOf(LIGHT, DARK) else listOf(ALWAYS)

        /** The first time there are two themes, the one for [now] is the one already on. */
        fun startPair(context: Context, now: ThemeSlot) {
            if (listOf(LIGHT, DARK).any { KiboPrefs.prefs(context).contains(it.mode.key) }) return
            now.own.set(context, ALWAYS.own.get(context))
            now.mode.set(context, ALWAYS.mode.get(context))
        }
    }
}

/** A theme to show: [mode] is one of [ThemeSettings]' THEME_ numbers, [own] one of [OwnThemes] with [ThemeSettings.THEME_OWN]. */
data class ThemePick(
    val mode: Int,
    val own: Int = 0,
    /** Which side of Material You to take, null for the phone's. */
    val night: Boolean? = null
) {
    /** The accent then comes from Material You or from the user's theme, and the colors picked by hand rest. */
    val setsAccent get() = mode == ThemeSettings.THEME_DYNAMIC || mode == ThemeSettings.THEME_OWN

    /** What a setting kept for each theme calls it. */
    val storedName get() = if (mode == ThemeSettings.THEME_OWN) "own$own" else "$mode"

    /** Whichever turn each is for. */
    fun isSameAs(other: ThemePick) = storedName == other.storedName

    companion object {
        /** Has the keyboard wear [theme] in the app it is in, if that has one of its own, or else in all the others. */
        fun wear(context: Context, theme: ThemePick) {
            val app = PerApp.front
            if (app != null && AppThemes.current(context) != null) return AppThemes.set(context, app, theme)
            val slot = ThemeSlot.current(context)
            if (theme.mode == ThemeSettings.THEME_OWN) slot.own.set(context, theme.own)
            slot.mode.set(context, theme.mode)
        }

        /** What the keyboard wears now, in the app it is in. */
        fun current(context: Context): ThemePick = AppThemes.current(context) ?: ThemeSlot.current(context).pick(context)
    }
}

fun Context.isNight() =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
