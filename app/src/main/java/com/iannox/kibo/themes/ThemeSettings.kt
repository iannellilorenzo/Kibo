package com.iannox.kibo.themes

import android.content.Context
import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup

/** Which theme the keyboard has, and when. */
internal object ThemeSettings : SettingsArea() {
    const val THEME_DARK = 0
    const val THEME_AMOLED = 1
    const val THEME_LIGHT = 2
    const val THEME_DYNAMIC = 3
    /** One of [OwnThemes]. */
    const val THEME_OWN = 4

    val THEME_MODE = int("theme_mode", THEME_DYNAMIC, THEME_DARK..THEME_OWN, SettingsGroup.APPEARANCE)

    val OWN_THEME = int("own_theme", 0, group = SettingsGroup.APPEARANCE)

    /** Two themes instead, taking turns as [THEME_TURNS] tells: see [ThemeSlot]. */
    val THEME_FOLLOWS_PHONE = bool("theme_follows_phone", false, SettingsGroup.APPEARANCE)

    /** Whether what is behind the keys moves, if it can. */
    val THEME_MOTION = bool("theme_motion", true, SettingsGroup.APPEARANCE)
    /** Only while a finger is on the keyboard, and a moment longer. */
    val THEME_MOTION_TYPING = bool("theme_motion_typing", false, SettingsGroup.APPEARANCE)
    /** How far the photo of a theme goes as the phone leans; 0 to stay in its place. */
    val THEME_TILT_PCT = int("theme_tilt_pct", 0, 0..100, SettingsGroup.APPEARANCE)
    /** Below this charge it stands still, as it does while the phone saves power; 0 for never. */
    val THEME_MOTION_BATTERY_PCT = int("theme_motion_battery_pct", 20, 0..50, SettingsGroup.APPEARANCE)

    /** What moves behind the keys of every theme without a photo or a scene of its own: a [Scene] by its number, or [Scene.NONE]. */
    val THEME_SCENE = int("theme_scene", Scene.NONE, Scene.NONE..Scene.entries.size, SettingsGroup.APPEARANCE)
    val SCENE_STRENGTH_PCT = int("scene_strength_pct", 80, 10..100, SettingsGroup.APPEARANCE)
    val SCENE_KEY_OPACITY_PCT = int("scene_key_opacity_pct", 70, 20..100, SettingsGroup.APPEARANCE)

    /** With the phone's own light and dark, or by one of [ThemeHours]. */
    val THEME_TURNS = int("theme_turns", ThemeHours.AS_PHONE, ThemeHours.AS_PHONE..ThemeHours.BY_SUN, SettingsGroup.APPEARANCE)
    // In minutes from midnight.
    val THEME_DAY_FROM = int("theme_day_from", 7 * 60, 0 until DayHours.MINUTES, SettingsGroup.APPEARANCE)
    val THEME_NIGHT_FROM = int("theme_night_from", 20 * 60, 0 until DayHours.MINUTES, SettingsGroup.APPEARANCE)
    val THEME_SUN_SHIFT_MIN = int("theme_sun_shift_min", 0, -120..120, SettingsGroup.APPEARANCE)
    val LIGHT_THEME_MODE = int("light_theme_mode", THEME_LIGHT, THEME_DARK..THEME_OWN, SettingsGroup.APPEARANCE)
    val LIGHT_OWN_THEME = int("light_own_theme", 0, group = SettingsGroup.APPEARANCE)
    val DARK_THEME_MODE = int("dark_theme_mode", THEME_DARK, THEME_DARK..THEME_OWN, SettingsGroup.APPEARANCE)
    val DARK_OWN_THEME = int("dark_own_theme", 0, group = SettingsGroup.APPEARANCE)

    /** One of [KeyFonts], for every theme without its own. */
    val KEY_FONT = int("key_font", KeyFonts.KIBO, KeyFonts.KIBO..Int.MAX_VALUE, SettingsGroup.APPEARANCE)

    /** Whether the accents picked by hand never show. */
    fun everyThemeSetsAccent(context: Context): Boolean =
        (ThemeSlot.inUse(context).map { it.pick(context) } + AppThemes.all(context).values).all { it.setsAccent }

    init {
        kept(OwnThemes.KEY)
        kept(AppThemes.KEY, SettingsGroup.APPEARANCE)
    }
}
