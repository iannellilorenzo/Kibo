package com.iannox.kibo

import android.content.Context

/** What Kibo does by itself in an app, by the app's package name. */
internal object PerApp {
    const val KEY_INCOGNITO_APPS = "incognito_apps"
    private const val KEY_LANGUAGES = "typing_language_by_app"
    private const val KEY_LANGUAGE_ELSEWHERE = "typing_language_elsewhere"

    fun incognitoApps(context: Context): Set<String> =
        KiboPrefs.prefs(context).getString(KEY_INCOGNITO_APPS, null).orEmpty().split(',').filterTo(LinkedHashSet()) { it.isNotEmpty() }

    fun setIncognito(context: Context, app: String, on: Boolean) {
        val apps = incognitoApps(context).let { if (on) it + app else it - app }
        KiboPrefs.prefs(context).edit().putString(KEY_INCOGNITO_APPS, apps.joinToString(",")).apply()
    }

    /** [app] came to the front, whether or not there is anything to write in. */
    fun onEntered(context: Context, app: String) {
        val on = app in incognitoApps(context)
        if (on != KiboPrefs.INCOGNITO_IN_APP.get(context)) KiboPrefs.INCOGNITO_IN_APP.set(context, on)
    }

    /** The language last switched to in each app. */
    fun languages(context: Context): Map<String, String> =
        KiboPrefs.prefs(context).getString(KEY_LANGUAGES, null).orEmpty().split(',').mapNotNull { pair ->
            Languages.supported(pair.substringAfter('=', ""))?.let { pair.substringBefore('=') to it }
        }.toMap()

    private fun setLanguages(context: Context, languages: Map<String, String>) =
        KiboPrefs.prefs(context).edit().putString(KEY_LANGUAGES, languages.entries.joinToString(",") { "${it.key}=${it.value}" }).apply()

    fun forgetLanguage(context: Context, app: String) = setLanguages(context, languages(context) - app)

    /** The language to write in in [app]: its own if it is among the [enabled] ones, or the one of all the apps without. */
    fun languageFor(context: Context, app: String, enabled: Set<String>): String =
        languages(context)[app]?.takeIf { it in enabled } ?: languageElsewhere(context)

    private fun languageElsewhere(context: Context): String =
        Languages.supported(KiboPrefs.prefs(context).getString(KEY_LANGUAGE_ELSEWHERE, null))
            ?: KiboPrefs.getActiveLanguage(context).also { setLanguageElsewhere(context, it) }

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
}
