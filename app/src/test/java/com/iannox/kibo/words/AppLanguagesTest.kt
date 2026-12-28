package com.iannox.kibo.words

import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguagesTest {
    private val context = FakeContext(File("."))

    /** What the service does as a field is entered. */
    private fun writeIn(app: String, enabled: Set<String> = setOf("IT", "EN", "FR")) =
        AppLanguages.languageFor(context, app, enabled).also(::active)

    private fun switchTo(language: String, app: String?) {
        AppLanguages.onSwitched(context, app, language)
        active(language)
    }

    private fun active(language: String) = FakePreferences.edit().putString("active_language_code", language).apply()

    @Test
    fun anAppKeepsTheLanguageSwitchedToInItAndTheOthersTheirs() {
        active("EN")
        LanguageSettings.LANGUAGE_PER_APP.set(context, true)
        switchTo("IT", "chat")
        assertEquals("IT", writeIn("chat"))
        assertEquals("EN", writeIn("mail"))
        assertEquals("IT", writeIn("chat"))
        switchTo("EN", "chat")
        assertEquals("EN", writeIn("chat"))
    }

    @Test
    fun withNoFieldTheSwitchIsForTheAppsWithoutALanguage() {
        active("EN")
        LanguageSettings.LANGUAGE_PER_APP.set(context, true)
        switchTo("IT", "chat")
        switchTo("FR", null)
        assertEquals("FR", writeIn("mail"))
        assertEquals("IT", writeIn("chat"))
        AppLanguages.forget(context, "chat")
        assertEquals("FR", writeIn("chat"))
    }

    @Test
    fun aRestoredSettingStartsFromTheLanguageInUse() {
        active("EN")
        FakePreferences.edit().putBoolean("language_per_app", true).apply()
        switchTo("IT", "chat")
        assertEquals("EN", writeIn("mail"))
    }

    @Test
    fun anAppWhoseLanguageIsTurnedOffWritesInTheOneOfTheOthersUntilItIsBack() {
        active("EN")
        LanguageSettings.LANGUAGE_PER_APP.set(context, true)
        switchTo("FR", "chat")
        assertEquals("EN", writeIn("chat", enabled = setOf("IT", "EN")))
        assertEquals("FR", writeIn("chat"))
    }
}
