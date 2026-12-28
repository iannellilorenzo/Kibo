package com.iannox.kibo.themes

import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.prefs.PerApp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppThemesTest {
    private val context = FakeContext(File("."))

    @Test
    fun anAppWithAThemeWearsItAndTheOthersTheUsualOne() {
        ThemeSettings.THEME_MODE.set(context, ThemeSettings.THEME_LIGHT)
        AppThemes.set(context, "chat", ThemePick(ThemeSettings.THEME_AMOLED))
        PerApp.onEntered(context, "chat")
        assertEquals(ThemeSettings.THEME_AMOLED, ThemePick.current(context).mode)
        assertFalse("Material You shows in no app", ThemeSettings.everyThemeSetsAccent(context))
        PerApp.onEntered(context, "mail")
        assertEquals(ThemeSettings.THEME_LIGHT, ThemePick.current(context).mode)
        AppThemes.set(context, "chat", null)
        assertTrue(AppThemes.all(context).isEmpty())
    }

    @Test
    fun aDeletedThemeLeavesTheAppsItWasIn() {
        val look = OwnTheme(0, "Night", 1, 2, 3, 4)
        repeat(2) { OwnThemes.add(context, ThemeSlot.ALWAYS, look) }
        AppThemes.set(context, "chat", ThemePick(ThemeSettings.THEME_OWN, 1))
        AppThemes.set(context, "mail", ThemePick(ThemeSettings.THEME_OWN, 2))
        AppThemes.set(context, "maps", ThemePick(ThemeSettings.THEME_DARK))
        OwnThemes.delete(context, 2)
        OwnThemes.add(context, ThemeSlot.ALWAYS, look)
        assertEquals(setOf("chat", "maps"), AppThemes.all(context).keys)
    }

    @Test
    fun aThemeByAppThatMakesNoSenseIsLeftOut() {
        FakePreferences.edit().putString(AppThemes.KEY, "chat=4:9,mail=7,maps,=,web=x:1,bank=1").apply()
        assertEquals(mapOf("bank" to ThemePick(ThemeSettings.THEME_AMOLED)), AppThemes.all(context))
    }
}
