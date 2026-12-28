package com.iannox.kibo.ui

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import com.iannox.kibo.KiboPrefs
import java.util.Locale

/** The language Kibo's own text is in, which is separate from the languages typed in. */
internal object AppLanguage {

    /** The configuration that puts [context] in the chosen language, or null to follow the phone. */
    fun override(context: Context): Configuration? {
        val locale = when (KiboPrefs.APP_LANGUAGE.get(context)) {
            KiboPrefs.APP_LANGUAGE_ENGLISH -> Locale.ENGLISH
            KiboPrefs.APP_LANGUAGE_ITALIAN -> Locale.ITALIAN
            else -> return null
        }
        return Configuration().apply { setLocale(locale) }
    }

    /** [base] in the chosen language, for views whose context cannot be recreated like an activity. */
    fun localize(base: Context): Context {
        val override = override(base) ?: return base
        return ContextThemeWrapper(base, base.theme).apply { applyOverrideConfiguration(override) }
    }
}
