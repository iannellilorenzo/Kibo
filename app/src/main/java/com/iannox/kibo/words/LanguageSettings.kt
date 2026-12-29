package com.iannox.kibo.words

import android.content.Context
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup

/** Which languages are written in, and with which words. */
internal object LanguageSettings : SettingsArea() {
    private const val KEY_ACTIVE_LANGUAGE = "active_language_code"

    fun getActiveLanguage(context: Context): String =
        Languages.normalize(KiboPrefs.prefs(context).getString(KEY_ACTIVE_LANGUAGE, "IT"))

    /** The dictionaries of every language are loaded already: switching only tells the engine which to use. */
    fun setActiveLanguage(context: Context, langCode: String) = synchronized(KiboPrefs) {
        val language = Languages.normalize(langCode)
        KiboPrefs.prefs(context).edit().putString(KEY_ACTIVE_LANGUAGE, language).apply()
        syncLanguages(context)
    }

    /** Mask of the languages suggested and corrected together while the keyboard is on one of them. */
    val LANGUAGES_TOGETHER = int(
        "languages_together",
        0,
        0..KrustBridge.LANG_MASK_ALL,
        SettingsGroup.TYPING,
        onChange = { context, _ -> syncLanguages(context) }
    )

    /** Whether switching language in an app keeps it for that app alone. */
    val LANGUAGE_PER_APP = bool("language_per_app", false, SettingsGroup.TYPING) { context, on ->
        if (on) AppLanguages.setElsewhere(context, getActiveLanguage(context))
    }

    /** The language of the keyboard, then those written together with it. */
    fun getWritingLanguages(context: Context): List<String> =
        Languages.writtenWith(getActiveLanguage(context), LANGUAGES_TOGETHER.get(context))

    internal fun syncLanguages(context: Context) =
        KrustBridge.safeSetActiveLanguageMask(Languages.mask(getWritingLanguages(context).toSet()))

    // No group: a reset would reload every dictionary.
    val BASE_DICT_ENABLED = bool("base_dict_enabled", true, group = null)

    /** Whether the engine knows the [ContactNames]. Not portable: each phone has its own permission for them. */
    val CONTACT_NAMES = bool("contact_names", false, group = null, portable = false)
}
