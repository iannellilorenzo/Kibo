package com.iannox.kibo.settings

import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.themes.OwnTheme
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.themes.ThemeSlot
import com.iannox.kibo.words.LanguageSettings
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
        LanguageSettings.LANGUAGE_PER_APP.set(context, true)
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
        assertFalse(Incognito.isOn(context))
        PerApp.onEntered(context, "bank")
        assertEquals(Long.MAX_VALUE, Incognito.untilMs(context))
        val copiedAt = System.currentTimeMillis()
        PerApp.onEntered(context, "chat")
        assertFalse(Incognito.isOn(context))
        assertTrue(Incognito.untilMs(context) >= copiedAt)
    }

    @Test
    fun theToolSwitchesOffWhatCameOnByItselfAndLeavingTheAppLeavesTheUsersOwnOn() {
        PerApp.setIncognito(context, "bank", true)
        PerApp.onEntered(context, "bank")
        Incognito.toggle(context)
        assertFalse(Incognito.isOn(context))
        Incognito.toggle(context)
        PerApp.onEntered(context, "bank")
        PerApp.onEntered(context, "chat")
        assertTrue(Incognito.isOn(context))
    }

    @Test
    fun anAppWithAThemeWearsItAndTheOthersTheUsualOne() {
        ThemeSettings.THEME_MODE.set(context, ThemeSettings.THEME_LIGHT)
        PerApp.setTheme(context, "chat", ThemePick(ThemeSettings.THEME_AMOLED))
        PerApp.onEntered(context, "chat")
        assertEquals(ThemeSettings.THEME_AMOLED, ThemePick.current(context).mode)
        assertFalse("Material You shows in no app", ThemeSettings.everyThemeSetsAccent(context))
        PerApp.onEntered(context, "mail")
        assertEquals(ThemeSettings.THEME_LIGHT, ThemePick.current(context).mode)
        PerApp.setTheme(context, "chat", null)
        assertTrue(PerApp.themes(context).isEmpty())
    }

    @Test
    fun aDeletedThemeLeavesTheAppsItWasIn() {
        val look = OwnTheme(0, "Night", 1, 2, 3, 4)
        repeat(2) { OwnThemes.add(context, ThemeSlot.ALWAYS, look) }
        PerApp.setTheme(context, "chat", ThemePick(ThemeSettings.THEME_OWN, 1))
        PerApp.setTheme(context, "mail", ThemePick(ThemeSettings.THEME_OWN, 2))
        PerApp.setTheme(context, "maps", ThemePick(ThemeSettings.THEME_DARK))
        OwnThemes.delete(context, 2)
        OwnThemes.add(context, ThemeSlot.ALWAYS, look)
        assertEquals(setOf("chat", "maps"), PerApp.themes(context).keys)
    }

    @Test
    fun aKeyboardStartedAgainEntersTheAppAnew() {
        PerApp.onEntered(context, "chat")
        PerApp.onKeyboardStarted()
        assertEquals(null, PerApp.front)
    }

    @Test
    fun aThemeByAppThatMakesNoSenseIsLeftOut() {
        FakePreferences.edit().putString(PerApp.KEY_THEMES, "chat=4:9,mail=7,maps,=,web=x:1,bank=1").apply()
        assertEquals(mapOf("bank" to ThemePick(ThemeSettings.THEME_AMOLED)), PerApp.themes(context))
    }
}
