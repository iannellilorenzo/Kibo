package com.iannox.kibo.themes

import android.content.Context
import com.iannox.kibo.prefs.PerApp

/** The apps the keyboard wears a theme of their own in. */
internal object AppThemes {
    const val KEY = "theme_by_app"

    fun all(context: Context): Map<String, ThemePick> = PerApp.read(context, KEY) { stored ->
        val numbers = stored.split(':').map { it.toIntOrNull() ?: return@read null }
        val theme = ThemePick(mode = numbers[0], own = numbers.getOrElse(1) { 0 })
        val exists = when (theme.mode) {
            ThemeSettings.THEME_OWN -> OwnThemes.find(context, theme.own) != null
            else -> theme.mode in ThemeSettings.THEME_DARK..ThemeSettings.THEME_DYNAMIC
        }
        theme.takeIf { exists }
    }

    /** Null takes the theme of [app] away. */
    fun set(context: Context, app: String, theme: ThemePick?) =
        write(context, all(context).let { if (theme == null) it - app else it + (app to theme) })

    /** Returns the apps it was the theme of. */
    fun forgetOwn(context: Context, id: Int): Set<String> {
        val (gone, kept) = all(context).entries.partition { it.value.own == id }
        write(context, kept.associate { it.toPair() })
        return gone.mapTo(HashSet()) { it.key }
    }

    private fun write(context: Context, themes: Map<String, ThemePick>) =
        PerApp.write(context, KEY, themes.mapValues { (_, theme) -> "${theme.mode}:${theme.own}" })

    /** The one of the app in front, if it has one. */
    fun current(context: Context): ThemePick? = PerApp.front?.let { all(context)[it] }
}
