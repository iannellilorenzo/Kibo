package com.iannox.kibo

import android.content.Context
import android.content.res.Configuration

/** Where a choice of theme is kept: one for good, or one for each way the phone looks. */
enum class ThemeSlot(
    val mode: KiboPrefs.IntSetting,
    /** Which of [OwnThemes] is on with [KiboPrefs.THEME_OWN]. */
    val own: KiboPrefs.IntSetting,
    /** How the phone looks while it is on, null for either way. */
    val night: Boolean?
) {
    ALWAYS(KiboPrefs.THEME_MODE, KiboPrefs.OWN_THEME, night = null),
    LIGHT(KiboPrefs.LIGHT_THEME_MODE, KiboPrefs.LIGHT_OWN_THEME, night = false),
    DARK(KiboPrefs.DARK_THEME_MODE, KiboPrefs.DARK_OWN_THEME, night = true);

    companion object {
        /** The one the keyboard follows now. */
        fun current(context: Context): ThemeSlot = when {
            !KiboPrefs.THEME_FOLLOWS_PHONE.get(context) -> ALWAYS
            // The app's own context: Settings may be forced dark by its AMOLED option.
            context.applicationContext.isNight() -> DARK
            else -> LIGHT
        }

        fun inUse(context: Context) = if (KiboPrefs.THEME_FOLLOWS_PHONE.get(context)) listOf(LIGHT, DARK) else listOf(ALWAYS)

        /** The first time there are two themes, the one for how the phone looks [now] is the one already on. */
        fun startPair(context: Context, now: ThemeSlot) {
            if (listOf(LIGHT, DARK).any { KiboPrefs.prefs(context).contains(it.mode.key) }) return
            now.own.set(context, ALWAYS.own.get(context))
            now.mode.set(context, ALWAYS.mode.get(context))
        }
    }
}

fun Context.isNight() =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
