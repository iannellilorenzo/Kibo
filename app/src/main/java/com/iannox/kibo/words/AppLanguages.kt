package com.iannox.kibo.words

import android.content.Context
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.PerApp

/** The language last switched to in each app, for [LanguageSettings.LANGUAGE_PER_APP]. */
internal object AppLanguages {
    private const val KEY = "typing_language_by_app"
    private const val KEY_ELSEWHERE = "typing_language_elsewhere"

    fun all(context: Context): Map<String, String> = PerApp.read(context, KEY, Languages::supported)

    fun forget(context: Context, app: String) = PerApp.write(context, KEY, all(context) - app)

    /** The language to write in in [app]: its own if it is among the [enabled] ones, or the one of all the apps without. */
    fun languageFor(context: Context, app: String, enabled: Set<String>): String =
        all(context)[app]?.takeIf { it in enabled } ?: elsewhere(context)

    private fun elsewhere(context: Context): String =
        Languages.supported(KiboPrefs.prefs(context).getString(KEY_ELSEWHERE, null))
            ?: LanguageSettings.getActiveLanguage(context).also { setElsewhere(context, it) }

    fun setElsewhere(context: Context, language: String) =
        KiboPrefs.prefs(context).edit().putString(KEY_ELSEWHERE, language).apply()

    /** The user switched to [language] while writing in [app], or in none (null). Kibo's own field stands for all the others. */
    fun onSwitched(context: Context, app: String?, language: String) {
        if (app == null || app == context.packageName) {
            setElsewhere(context, language)
        } else {
            // Read before the switch, or an app with no language of its own would take this one for the others'.
            elsewhere(context)
            PerApp.write(context, KEY, all(context) + (app to language))
        }
    }
}
