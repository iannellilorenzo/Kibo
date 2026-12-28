package com.iannox.kibo.words

import android.content.ComponentName
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import com.iannox.kibo.settings.PerApp

/** Kibo's languages as Android has them: which are turned on in its settings, and the one in use. */
internal class AndroidLanguages(private val service: InputMethodService) {
    private val manager get() = service.getSystemService(InputMethodManager::class.java)

    private fun languageOf(subtype: InputMethodSubtype?): String? =
        (subtype?.languageTag?.takeIf { it.isNotBlank() } ?: @Suppress("DEPRECATION") subtype?.locale)?.let(Languages::normalize)

    /** Those turned on in Android's settings. */
    private fun enabled(): Map<String, InputMethodSubtype> {
        val manager = manager ?: return emptyMap()
        val kibo = manager.enabledInputMethodList.firstOrNull { it.packageName == service.packageName } ?: return emptyMap()
        return manager.getEnabledInputMethodSubtypeList(kibo, true).mapNotNull { s -> languageOf(s)?.let { it to s } }.toMap()
    }

    private fun switchTo(subtype: InputMethodSubtype) =
        service.switchInputMethod(ComponentName(service, service.javaClass).flattenToShortString(), subtype)

    /** Takes over Android's language, switched to while writing in [writtenIn], or in no app. */
    fun sync(writtenIn: String?) {
        val language = languageOf(manager?.currentInputMethodSubtype) ?: return
        // Kibo's own switches are in the settings before Android tells of them.
        val previous = LanguageSettings.getActiveLanguage(service)
        if (previous == language) return
        // From a language just turned off it was Android that switched, not the user.
        if (LanguageSettings.LANGUAGE_PER_APP.get(service) && previous in enabled()) {
            PerApp.onLanguageSwitched(service, writtenIn, language)
        }
        LanguageSettings.setActiveLanguage(service, language)
    }

    /** Goes back to the language last written in [app]. */
    fun follow(app: String) {
        if (!LanguageSettings.LANGUAGE_PER_APP.get(service)) return
        val enabled = enabled()
        val language = PerApp.languageFor(service, app, enabled.keys)
        if (language == LanguageSettings.getActiveLanguage(service)) return
        val subtype = enabled[language] ?: return
        LanguageSettings.setActiveLanguage(service, language)
        switchTo(subtype)
    }

    /** With only one turned on, there is where to turn on another. */
    fun switchToNext() {
        val enabled = enabled()
        val languages = Languages.SUPPORTED.filter(enabled::containsKey)
        if (languages.size < 2) {
            service.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val next = languages[(languages.indexOf(LanguageSettings.getActiveLanguage(service)) + 1) % languages.size]
        switchTo(enabled.getValue(next))
    }
}
