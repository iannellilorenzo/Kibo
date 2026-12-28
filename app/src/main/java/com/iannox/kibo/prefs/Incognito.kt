package com.iannox.kibo.prefs

import android.content.Context

/** While it is on, Kibo learns no words and keeps no copies or picked emoji. Other areas ask [isOn]. */
internal object Incognito : SettingsArea() {
    private const val KEY_APPS = "incognito_apps"
    private const val KEY_UNTIL_MS = "incognito_until_ms"

    /** A state, so no backup turns it on. */
    val ON = bool("incognito", false, group = null, portable = false, onChange = ::mark)

    /** The same, while in one of [apps]. Stored: Kibo may be restarted before another app is entered. */
    val ON_IN_APP = bool("incognito_in_app", false, group = null, portable = false, onChange = ::mark)

    /** Where it comes on by itself. */
    fun apps(context: Context): Set<String> =
        KiboPrefs.prefs(context).getString(KEY_APPS, null).orEmpty().split(',').filterTo(LinkedHashSet()) { it.isNotEmpty() }

    fun setInApp(context: Context, app: String, on: Boolean) {
        val apps = apps(context).let { if (on) it + app else it - app }
        KiboPrefs.prefs(context).edit().putString(KEY_APPS, apps.joinToString(",")).apply()
    }

    fun onEntered(context: Context, app: String) {
        val on = app in apps(context)
        if (on != ON_IN_APP.get(context)) ON_IN_APP.set(context, on)
    }

    private fun mark(context: Context, on: Boolean) =
        KiboPrefs.prefs(context).edit().putLong(KEY_UNTIL_MS, if (on) Long.MAX_VALUE else System.currentTimeMillis()).apply()

    fun isOn(context: Context): Boolean = ON.get(context) || ON_IN_APP.get(context)

    /** Off means off, even where it came on by itself: until that app is entered again. */
    fun toggle(context: Context) {
        if (isOn(context)) {
            ON.set(context, false)
            ON_IN_APP.set(context, false)
        } else {
            ON.set(context, true)
        }
    }

    /** What was copied up to then stays out of the clipboard history, even if first seen later. */
    fun untilMs(context: Context): Long =
        if (isOn(context)) Long.MAX_VALUE else KiboPrefs.prefs(context).getLong(KEY_UNTIL_MS, 0L)

    init {
        kept(KEY_APPS)
    }
}
