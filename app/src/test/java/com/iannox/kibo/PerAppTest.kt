package com.iannox.kibo

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerAppTest {
    private val context = FakeContext(File("."))

    /** What the service does as a field is entered. */
    private fun writeIn(app: String, enabled: Set<String> = setOf("IT", "EN", "FR")) =
        PerApp.languageFor(context, app, enabled).also(::active)

    private fun switchTo(language: String, app: String?) {
        PerApp.onLanguageSwitched(context, app, language)
        active(language)
    }
    private fun active(language: String) = FakePreferences.edit().putString("active_language_code", language).apply()

    @Test
    fun anAppKeepsTheLanguageSwitchedToInItAndTheOthersTheirs() {
        active("EN")
        KiboPrefs.LANGUAGE_PER_APP.set(context, true)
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
        KiboPrefs.LANGUAGE_PER_APP.set(context, true)
        switchTo("IT", "chat")
        switchTo("FR", null)
        assertEquals("FR", writeIn("mail"))
        assertEquals("IT", writeIn("chat"))
        PerApp.forgetLanguage(context, "chat")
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
        KiboPrefs.LANGUAGE_PER_APP.set(context, true)
        switchTo("FR", "chat")
        assertEquals("EN", writeIn("chat", enabled = setOf("IT", "EN")))
        assertEquals("FR", writeIn("chat"))
    }

    @Test
    fun incognitoComesOnInTheAppsPickedAndGoesWithThem() {
        PerApp.setIncognito(context, "bank", true)
        PerApp.setIncognito(context, "chat", true)
        PerApp.setIncognito(context, "chat", false)
        PerApp.onEntered(context, "chat")
        assertFalse(KiboPrefs.isIncognito(context))
        PerApp.onEntered(context, "bank")
        assertEquals(Long.MAX_VALUE, KiboPrefs.incognitoUntilMs(context))
        val copiedAt = System.currentTimeMillis()
        PerApp.onEntered(context, "chat")
        assertFalse(KiboPrefs.isIncognito(context))
        assertTrue(KiboPrefs.incognitoUntilMs(context) >= copiedAt)
    }

    @Test
    fun theToolSwitchesOffWhatCameOnByItselfAndLeavingTheAppLeavesTheUsersOwnOn() {
        PerApp.setIncognito(context, "bank", true)
        PerApp.onEntered(context, "bank")
        KiboPrefs.toggleIncognito(context)
        assertFalse(KiboPrefs.isIncognito(context))
        KiboPrefs.toggleIncognito(context)
        PerApp.onEntered(context, "bank")
        PerApp.onEntered(context, "chat")
        assertTrue(KiboPrefs.isIncognito(context))
    }
}
