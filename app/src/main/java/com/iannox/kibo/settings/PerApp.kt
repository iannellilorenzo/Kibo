package com.iannox.kibo.settings

import android.content.Context
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.Languages

/** What Kibo does by itself in an app, by the app's package name. */
internal object PerApp {
    const val KEY_INCOGNITO_APPS = "incognito_apps"
    const val KEY_THEMES = "theme_by_app"
    private const val KEY_LANGUAGES = "typing_language_by_app"
    private const val KEY_LANGUAGE_ELSEWHERE = "typing_language_elsewhere"

    fun incognitoApps(context: Context): Set<String> =
        KiboPrefs.prefs(context).getString(KEY_INCOGNITO_APPS, null).orEmpty().split(',').filterTo(LinkedHashSet()) { it.isNotEmpty() }

    fun setIncognito(context: Context, app: String, on: Boolean) {
        val apps = incognitoApps(context).let { if (on) it + app else it - app }
        KiboPrefs.prefs(context).edit().putString(KEY_INCOGNITO_APPS, apps.joinToString(",")).apply()
    }

    /** The app in front, null until one is entered. */
    var front: String? = null
        private set

    /** The keyboard was away, and what is to be done in an app may have changed since: the next one is entered anew. */
    fun onKeyboardStarted() {
        front = null
    }

    /** The apps with a theme of their own. */
    fun themes(context: Context): Map<String, ThemePick> = readByApp(context, KEY_THEMES) { stored ->
        val numbers = stored.split(':').map { it.toIntOrNull() ?: return@readByApp null }
        val theme = ThemePick(mode = numbers[0], own = numbers.getOrElse(1) { 0 })
        val exists = when (theme.mode) {
            ThemeSettings.THEME_OWN -> OwnThemes.find(context, theme.own) != null
            else -> theme.mode in ThemeSettings.THEME_DARK..ThemeSettings.THEME_DYNAMIC
        }
        theme.takeIf { exists }
    }

    /** Null takes the theme of [app] away. */
    fun setTheme(context: Context, app: String, theme: ThemePick?) =
        setThemes(context, themes(context).let { if (theme == null) it - app else it + (app to theme) })

    fun forgetOwnTheme(context: Context, id: Int) = setThemes(context, themes(context).filterValues { it.own != id })

    private fun setThemes(context: Context, themes: Map<String, ThemePick>) =
        writeByApp(context, KEY_THEMES, themes.mapValues { (_, theme) -> "${theme.mode}:${theme.own}" })

    /** The theme of the app in [front], if it has one. */
    fun theme(context: Context): ThemePick? = front?.let { themes(context)[it] }

    /** [app] came to the front, whether or not there is anything to write in. */
    fun onEntered(context: Context, app: String) {
        front = app
        val on = app in incognitoApps(context)
        if (on != Incognito.ON_IN_APP.get(context)) Incognito.ON_IN_APP.set(context, on)
    }

    /** The language last switched to in each app. */
    fun languages(context: Context): Map<String, String> = readByApp(context, KEY_LANGUAGES, Languages::supported)

    private fun setLanguages(context: Context, languages: Map<String, String>) =
        writeByApp(context, KEY_LANGUAGES, languages)

    fun forgetLanguage(context: Context, app: String) = setLanguages(context, languages(context) - app)

    /** The language to write in in [app]: its own if it is among the [enabled] ones, or the one of all the apps without. */
    fun languageFor(context: Context, app: String, enabled: Set<String>): String =
        languages(context)[app]?.takeIf { it in enabled } ?: languageElsewhere(context)

    private fun languageElsewhere(context: Context): String =
        Languages.supported(KiboPrefs.prefs(context).getString(KEY_LANGUAGE_ELSEWHERE, null))
            ?: LanguageSettings.getActiveLanguage(context).also { setLanguageElsewhere(context, it) }

    fun setLanguageElsewhere(context: Context, language: String) =
        KiboPrefs.prefs(context).edit().putString(KEY_LANGUAGE_ELSEWHERE, language).apply()

    /** The user switched to [language] while writing in [app], or in none (null). Kibo's own field stands for all the others. */
    fun onLanguageSwitched(context: Context, app: String?, language: String) {
        if (app == null || app == context.packageName) {
            setLanguageElsewhere(context, language)
        } else {
            // Read before the switch, or an app with no language of its own would take this one for the others'.
            languageElsewhere(context)
            setLanguages(context, languages(context) + (app to language))
        }
    }

    /** What [writeByApp] stored, without the apps whose value [parse] makes nothing of. */
    fun <T : Any> readByApp(context: Context, key: String, parse: (String) -> T?): Map<String, T> =
        KiboPrefs.prefs(context).getString(key, null).orEmpty().split(',').mapNotNull { entry ->
            parse(entry.substringAfter('=', ""))?.let { entry.substringBefore('=') to it }
        }.toMap()

    fun writeByApp(context: Context, key: String, values: Map<String, String>) =
        KiboPrefs.prefs(context).edit().putString(key, values.entries.joinToString(",") { "${it.key}=${it.value}" }).apply()
}
