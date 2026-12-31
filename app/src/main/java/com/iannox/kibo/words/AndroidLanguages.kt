package com.iannox.kibo.words

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype

/** Kibo's languages as Android has them: which are turned on in its settings, and the one in use. */
internal class AndroidLanguages(private val service: InputMethodService) {
    private val manager get() = service.getSystemService(InputMethodManager::class.java)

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
        val enabled = enabled()
        // Android stays on the one it was on even once that is turned off.
        enabled[previous]?.takeIf { language !in enabled }?.let { return switchTo(it) }
        // From a language just turned off it was Android that switched, not the user.
        if (LanguageSettings.LANGUAGE_PER_APP.get(service) && previous in enabled) {
            AppLanguages.onSwitched(service, writtenIn, language)
        }
        LanguageSettings.setActiveLanguage(service, language)
    }

    /** Goes back to the language last written in [app]. */
    fun follow(app: String) {
        if (!LanguageSettings.LANGUAGE_PER_APP.get(service)) return
        val enabled = enabled()
        val language = AppLanguages.languageFor(service, app, enabled.keys)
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

    companion object {
        /** Whether Kibo may turn on its own languages in Android's settings, or the user has to. */
        val CAN_TURN_ON = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

        private fun languageOf(subtype: InputMethodSubtype?): String? =
            (subtype?.languageTag?.takeIf { it.isNotBlank() } ?: @Suppress("DEPRECATION") subtype?.locale)?.let(Languages::normalize)

        /**
         * Turns on the languages last picked in Kibo and no other: left to itself, Android has it write in that of the phone.
         * They wait for the keyboard to be turned on itself, or Android would not listen.
         */
        fun turnOnPicked(context: Context) {
            val picked = LanguageSettings.TO_TURN_ON.get(context)
            if (picked == 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
            val manager = context.getSystemService(InputMethodManager::class.java)
            val kibo = manager.enabledInputMethodList.firstOrNull { it.packageName == context.packageName } ?: return
            val languages = Languages.SUPPORTED.filter { Languages.mask(it) and picked != 0 }
            val subtypes = (0 until kibo.subtypeCount).map(kibo::getSubtypeAt).filter { languageOf(it) in languages }
            manager.setExplicitlyEnabledInputMethodSubtypes(kibo.id, subtypes.map { it.hashCode() }.toIntArray())
            LanguageSettings.TO_TURN_ON.set(context, 0)
        }
    }
}
