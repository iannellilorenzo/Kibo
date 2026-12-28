package com.iannox.kibo.keyboard

import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.themes.ThemeLooks
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class GlideTrailsTest {
    private val context = FakeContext(File("unused"))
    private val dark = ThemePick(ThemeSettings.THEME_DARK)
    private val light = ThemePick(ThemeSettings.THEME_LIGHT)
    private val own = ThemePick(ThemeSettings.THEME_OWN, own = 3)
    private val red = 0xFFFF0000.toInt()

    private fun styles() = listOf(dark, light, own).map { GlideTrails.of(context, it).style }

    @Test
    fun aTrailPickedBeforeStaysForEveryTheme() {
        FakePreferences.edit().putInt("glide_trail_style", 1).putInt("glide_trail_color", red).apply()
        assertEquals(GlideTrail(GlideTrails.SMOOTH, red), GlideTrails.of(context, own))
        GlideTrails.change(context, dark) { copy(style = GlideTrails.NEON) }
        assertEquals(List(3) { GlideTrails.NEON }, styles())
    }

    @Test
    fun eachThemeCanHaveItsOwn() {
        GlideSettings.GLIDE_TRAIL_PER_THEME.set(context, true)
        GlideTrails.change(context, light) { copy(style = GlideTrails.DOTS) }
        GlideTrails.change(context, own) { copy(style = GlideTrails.SPARKS, color = ThemeLooks.RAINBOW) }
        assertEquals(listOf(GlideTrails.TAPERED, GlideTrails.DOTS, GlideTrails.SPARKS), styles())
        assertEquals(ThemeLooks.RAINBOW, GlideTrails.COLOR.of(own).get(context))
        GlideSettings.GLIDE_TRAIL_PER_THEME.set(context, false)
        assertEquals(List(3) { GlideTrails.TAPERED }, styles())
    }

    @Test
    fun theTrailOfADeletedThemeIsForgotten() {
        GlideSettings.GLIDE_TRAIL_PER_THEME.set(context, true)
        GlideTrails.change(context, own) { copy(style = GlideTrails.SPARKS) }
        GlideTrails.forgetOwnTheme(context, own.own)
        assertEquals(GlideTrails.TAPERED, GlideTrails.of(context, own).style)
    }

    @Test
    fun aBrokenTrailIsTheSharedOne() {
        GlideSettings.GLIDE_TRAIL_PER_THEME.set(context, true)
        FakePreferences.edit().putString(GlideTrails.KEY, "0\u001F99\u001F1\u001Ex\u001E2\u001F3").apply()
        assertEquals(GlideTrails.TAPERED, GlideTrails.of(context, ThemePick(0)).style)
        assertEquals(GlideTrail(GlideTrails.DOTS, GlideTrails.DEFAULT_COLOR), GlideTrails.of(context, ThemePick(2)))
    }
}
