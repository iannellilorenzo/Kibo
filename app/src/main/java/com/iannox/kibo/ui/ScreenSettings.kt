package com.iannox.kibo.ui

import android.content.Context
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup

/** Kibo's own screens. */
internal object ScreenSettings : SettingsArea() {
    const val APP_LANGUAGE_SYSTEM = 0
    const val APP_LANGUAGE_ENGLISH = 1
    const val APP_LANGUAGE_ITALIAN = 2

    /** The language of Kibo's own text, whatever languages are typed in. */
    val APP_LANGUAGE = int("app_language", APP_LANGUAGE_SYSTEM, APP_LANGUAGE_SYSTEM..APP_LANGUAGE_ITALIAN, group = null)

    /** Whether Kibo's own screens are forced dark with pure black surfaces. */
    val SETTINGS_AMOLED = bool("settings_amoled", false, SettingsGroup.APPEARANCE)
    private val KEY_RECENT_COLORS = kept("recent_colors")
    private const val MAX_RECENT_COLORS = 8

    /** Colors picked in the color picker, most recent first. */
    fun getRecentColors(context: Context): IntArray =
        KiboPrefs.prefs(context).getString(KEY_RECENT_COLORS, "").orEmpty()
            .split(',').mapNotNull { it.toLongOrNull(16)?.toInt() }.toIntArray()

    fun addRecentColor(context: Context, color: Int) {
        val recent = (listOf(color) + getRecentColors(context).filter { it != color }).take(MAX_RECENT_COLORS)
        KiboPrefs.prefs(context).edit()
            .putString(KEY_RECENT_COLORS, recent.joinToString(",") { Integer.toHexString(it) })
            .apply()
    }
}
