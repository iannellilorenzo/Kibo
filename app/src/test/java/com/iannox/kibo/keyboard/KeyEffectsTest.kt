package com.iannox.kibo.keyboard

import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.themes.ThemeLooks
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyEffectsTest {
    private val context = FakeContext(File("unused"))
    private val dark = ThemePick(ThemeSettings.THEME_DARK)
    private val own = ThemePick(ThemeSettings.THEME_OWN, own = 3)

    @Test
    fun eachThemeCanHaveItsOwn() {
        assertEquals(KeyEffect(), KeyEffects.of(context, dark))
        KeyEffects.change(context, dark) { copy(style = KeyEffects.RIPPLE) }
        assertEquals(KeyEffects.RIPPLE, KeyEffects.of(context, own).style)
        KeyboardSettings.KEY_EFFECT_PER_THEME.set(context, true)
        KeyEffects.change(context, own) { copy(style = KeyEffects.PARTICLES, color = ThemeLooks.RAINBOW) }
        assertEquals(KeyEffects.RIPPLE, KeyEffects.of(context, dark).style)
        assertEquals(KeyEffect(KeyEffects.PARTICLES, ThemeLooks.RAINBOW), KeyEffects.of(context, own))
        KeyEffects.forgetOwnTheme(context, own.own)
        assertEquals(KeyEffects.RIPPLE, KeyEffects.of(context, own).style)
    }

    @Test
    fun whatIsStoredStaysInRange() {
        FakePreferences.edit().putString(KeyEffects.KEY, "all\u001F3\u001F1\u001F900").apply()
        assertEquals(KeyEffect(KeyEffects.PARTICLES, ThemeLooks.RAINBOW, strength = 100), KeyEffects.of(context, dark))
        FakePreferences.edit().putString(KeyEffects.KEY, "all\u001F9").apply()
        assertEquals(KeyEffect(), KeyEffects.of(context, dark))
    }

    @Test
    fun aSpeckKeepsItsWay() {
        val specks = List(1000) { KeyEffectShow.chance(123_456L, it) }
        assertEquals(specks, List(1000) { KeyEffectShow.chance(123_456L, it) })
        assertTrue(specks.all { it in 0f..1f })
        assertEquals(0.5, specks.average(), 0.05)
    }
}
