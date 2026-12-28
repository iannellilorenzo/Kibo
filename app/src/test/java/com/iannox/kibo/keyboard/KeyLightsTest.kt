package com.iannox.kibo.keyboard

import com.iannox.kibo.FakeContext
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyLightsTest {
    private val context = FakeContext(File("unused"))
    private val dark = ThemePick(ThemeSettings.THEME_DARK)
    private val light = ThemePick(ThemeSettings.THEME_LIGHT)
    private val own = ThemePick(ThemeSettings.THEME_OWN, own = 3)

    private fun level(style: Int, dx: Float, dy: Float, age: Float, width: Int = 100) =
        KeyLightShow.level(style, dx, dy, width, 140, reach = 600f, age = age)

    @Test
    fun keysStayDarkUntilAskedTo() = assertEquals(KeyLights.OFF, KeyLights.of(context, dark).style)

    @Test
    fun themesShareOneLight() {
        KeyLights.change(context, dark) { copy(style = KeyLights.WAVE, color = 0xFF112233.toInt()) }
        assertEquals(KeyLights.of(context, dark), KeyLights.of(context, own))
        assertEquals(0xFF112233.toInt(), KeyLights.of(context, light).color)
    }

    @Test
    fun eachThemeCanHaveItsOwn() {
        KeyLights.change(context, dark) { copy(style = KeyLights.WAVE) }
        KeyboardSettings.KEY_LIGHT_PER_THEME.set(context, true)
        KeyLights.change(context, light) { copy(style = KeyLights.GLOW) }
        KeyLights.change(context, own) { copy(style = KeyLights.OFF) }
        assertEquals(listOf(KeyLights.WAVE, KeyLights.GLOW, KeyLights.OFF), listOf(dark, light, own).map { KeyLights.of(context, it).style })
        KeyboardSettings.KEY_LIGHT_PER_THEME.set(context, false)
        assertEquals(KeyLights.WAVE, KeyLights.of(context, light).style)
    }

    @Test
    fun theLightOfADeletedThemeIsForgotten() {
        KeyboardSettings.KEY_LIGHT_PER_THEME.set(context, true)
        KeyLights.change(context, own) { copy(style = KeyLights.CROSS) }
        KeyLights.forgetOwnTheme(context, own.own)
        assertEquals(KeyLights.OFF, KeyLights.of(context, own).style)
    }

    @Test
    fun numbersStayInRange() {
        KeyLights.SPEED.of(dark).set(context, 9000)
        assertEquals(200, KeyLights.of(context, dark).speed)
        KiboPrefs.prefs(context).edit().putString(KeyLights.KEY, "all\u001F2\u001F0\u001F-5\u001Fx").apply()
        assertEquals(KeyLight(KeyLights.WAVE, strength = 20), KeyLights.of(context, dark))
        KiboPrefs.prefs(context).edit().putString(KeyLights.KEY, "all\u001F99").apply()
        assertEquals(KeyLight(), KeyLights.of(context, dark))
    }

    @Test
    fun aGlowStaysOnItsKey() {
        assertEquals(1f, level(KeyLights.GLOW, 0f, 0f, age = 0f), 0f)
        assertEquals(0f, level(KeyLights.GLOW, 100f, 0f, age = 0f), 0f)
    }

    @Test
    fun aWaveMovesAway() {
        assertEquals(1f, level(KeyLights.WAVE, 0f, 0f, age = 0f), 0f)
        assertEquals(0f, level(KeyLights.WAVE, 400f, 0f, age = 0f), 0f)
        assertTrue(level(KeyLights.WAVE, 400f, 0f, age = 0.45f) > 0.4f)
        assertEquals(0f, level(KeyLights.WAVE, 0f, 0f, age = 0.45f), 0f)
    }

    @Test
    fun aCrossTakesARowAndAColumn() {
        assertTrue(level(KeyLights.CROSS, 300f, 0f, age = 0f) > 0f)
        assertTrue(level(KeyLights.CROSS, 20f, 140f, age = 0f) > 0f)
        assertEquals(0f, level(KeyLights.CROSS, 100f, 140f, age = 0f), 0f)
    }

    @Test
    fun theSpaceBarIsAsNearAsItsNearestPart() =
        assertEquals(level(KeyLights.WAVE, 0f, 280f, age = 0.2f), level(KeyLights.WAVE, 200f, 280f, age = 0.2f, width = 540), 0f)
}
