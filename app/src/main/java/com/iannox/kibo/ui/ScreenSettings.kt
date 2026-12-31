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
    val SETTINGS_AMOLED = bool("settings_amoled", false, group = null)

    const val SCREEN_STYLE_AS_KEYS = -1

    /** A [UiStyle], by its place, or [SCREEN_STYLE_AS_KEYS]. */
    val SCREEN_STYLE = int("screen_style", SCREEN_STYLE_AS_KEYS, SCREEN_STYLE_AS_KEYS..UiStyle.entries.lastIndex, SettingsGroup.APPEARANCE)
    /** How strong it is, see [BoxLook]. */
    val SCREEN_CLEAR_PCT = int("screen_clear_pct", BoxLook.CLEAR_PCT, BoxLook.CLEAR_RANGE, SettingsGroup.APPEARANCE)
    val SCREEN_DEPTH_DP = int("screen_depth_dp", BoxLook.DEPTH_DP, BoxLook.DEPTH_RANGE, SettingsGroup.APPEARANCE)
    val SCREEN_BACKDROP_PCT = int("screen_backdrop_pct", BoxLook.BACKDROP_PCT, BoxLook.BACKDROP_RANGE, SettingsGroup.APPEARANCE)
    val SCREEN_SECOND_COLOR = int("screen_second_color", BoxLook.AS_ACCENT, group = SettingsGroup.APPEARANCE)
    val SCREEN_FROST_PCT = int("screen_frost_pct", BoxLook.FROST_PCT, BoxLook.FROST_RANGE, SettingsGroup.APPEARANCE)
    val SCREEN_BEND_PCT = int("screen_bend_pct", BoxLook.BEND_PCT, BoxLook.BEND_RANGE, SettingsGroup.APPEARANCE)
    val SCREEN_TINT = int("screen_tint", BoxLook.NO_TINT, group = SettingsGroup.APPEARANCE)
    /** Whether the light on their glass goes around as the phone leans. */
    val SCREEN_LIGHT_TILTS = bool("screen_light_tilts", true, SettingsGroup.APPEARANCE)
    private val KEY_RECENT_COLORS = kept("recent_colors")
    private const val MAX_RECENT_COLORS = 8

    /** Whether the first steps with Kibo are over. */
    val SETUP_DONE = bool("setup_done", false, group = null, portable = false)

    /** Whether the settings start with the pages opened last. */
    val RECENT_PAGES = bool("recent_pages_shown", true, group = null)
    /** Whether the settings pages show the beginning of a long description, and what few look for behind a row of its own. */
    val BRIEF_PAGES = bool("brief_pages", true, group = null)
    val KEY_APP_ICON = kept("app_icon")
    private val KEY_OWN_ICON = kept("own_icon")
    private val KEY_OWN_ICON_ORDER = kept("own_icon_order")
    private val KEY_RECENT_PAGES = kept("recent_pages", portable = false)
    private const val MAX_RECENT_PAGES = 4

    /** The alias of the icon the user wants Kibo to have, or null if it was never written down. */
    fun getAppIcon(context: Context): String? = KiboPrefs.prefs(context).getString(KEY_APP_ICON, null)

    fun setAppIcon(context: Context, alias: String) = KiboPrefs.prefs(context).edit().putString(KEY_APP_ICON, alias).apply()

    /** The number of the icon the user made that is in use, or null for none. */
    fun getOwnIcon(context: Context): Long? = KiboPrefs.prefs(context).getString(KEY_OWN_ICON, null)?.toLongOrNull()

    fun setOwnIcon(context: Context, icon: Long?) = KiboPrefs.prefs(context).edit().putString(KEY_OWN_ICON, icon?.toString()).apply()

    /** The numbers of the icons the user made, as they put them: a new one is not there. */
    fun getOwnIconOrder(context: Context): List<Long> =
        KiboPrefs.prefs(context).getString(KEY_OWN_ICON_ORDER, null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }

    fun setOwnIconOrder(context: Context, icons: List<Long>) =
        KiboPrefs.prefs(context).edit().putString(KEY_OWN_ICON_ORDER, icons.joinToString(",")).apply()

    /** The keys of the pages opened last, most recent first. */
    fun getRecentPages(context: Context): List<String> =
        KiboPrefs.prefs(context).getString(KEY_RECENT_PAGES, null).orEmpty().split(',').filter { it.isNotEmpty() }

    fun addRecentPage(context: Context, page: String) {
        val recent = (listOf(page) + getRecentPages(context).filter { it != page }).take(MAX_RECENT_PAGES)
        KiboPrefs.prefs(context).edit().putString(KEY_RECENT_PAGES, recent.joinToString(",")).apply()
    }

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
