package com.iannox.kibo.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StyleCoatTest {
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    /** A theme, with what is written in it and an accent of its kind. */
    private class Theme(val name: String, val coat: StyleCoat, val ink: Int, val accent: Int)

    private val themes = listOf(
        Theme("light", StyleCoat(0xFFE8EAED.toInt(), white, 0xFFD3D7DD.toInt()), 0xFF1F1F1F.toInt(), 0xFF0B57D0.toInt()),
        Theme("dark", StyleCoat(0xFF1B1C1F.toInt(), 0xFF303236.toInt(), 0xFF26282B.toInt()), 0xFFE8EAED.toInt(), 0xFFA8C7FA.toInt()),
        Theme("amoled", StyleCoat(black, 0xFF141414.toInt(), 0xFF0D0D0D.toInt()), 0xFFF5F5F5.toInt(), 0xFFA8C7FA.toInt())
    )

    @Test
    fun whateverTheAccentWordsCanBeRead() {
        for (theme in themes) for (style in UiStyle.entries) for (degrees in 0 until 360 step 15) {
            val coat = theme.coat.dressed(BoxLook(style), turned(theme.accent, degrees.toFloat()), theme.ink)
            val case = "${theme.name} $style $degrees"
            for (box in listOf(coat.page, coat.surface, coat.action)) assertTrue(case, contrast(theme.ink, box) >= 4.5f)
            // The descriptions are written in a fainter ink.
            assertTrue("$case, faint", contrast(blend(coat.surface, theme.ink, 0.7f), coat.surface) >= 4.5f)
        }
    }

    @Test
    fun whateverTheSecondColorButtonsCanBeRead() {
        for (theme in themes) for (style in UiStyle.entries) for (second in listOf(black, white, 0xFFFF0000.toInt(), 0xFFFFFF00.toInt(), 0xFF0000FF.toInt())) {
            val action = theme.coat.dressed(BoxLook(style, second = second), theme.accent, theme.ink).action
            assertTrue("${theme.name} $style", contrast(theme.ink, action) >= 4.5f)
        }
    }

    @Test
    fun whateverTheColorOfTheGlassWordsCanBeRead() {
        for (theme in themes) for (tint in listOf(white, 0xFFFF0000.toInt(), 0xFFFFFF00.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFF808080.toInt())) {
            val coat = theme.coat.dressed(BoxLook(UiStyle.GLASS, tint = tint), theme.accent, theme.ink)
            val case = "${theme.name} ${Integer.toHexString(tint)}"
            for (box in listOf(coat.surface, coat.action)) assertTrue(case, contrast(theme.ink, box) >= 4.5f)
            assertTrue("$case, titles", contrast(theme.accent, coat.surface) >= 4.5f)
            assertTrue("$case, faint", contrast(blend(coat.surface, theme.ink, 0.7f), coat.surface) >= 4.5f)
        }
    }

    @Test
    fun glassTakesItsColorButNotFromTheKeysTheUserPicked() {
        val light = themes.first()
        val look = BoxLook(UiStyle.GLASS, tint = 0xFFFFD0E0.toInt())
        assertEquals(look.tint, light.coat.dressed(look, light.accent, light.ink).surface)
        assertEquals(light.coat.dressed(BoxLook(UiStyle.GLASS), light.accent, light.ink, isPicked = true), light.coat.dressed(look, light.accent, light.ink, isPicked = true))
        assertEquals(light.coat.dressed(BoxLook(UiStyle.RAISED), light.accent, light.ink), light.coat.dressed(look.copy(style = UiStyle.RAISED), light.accent, light.ink))
    }

    @Test
    fun aBlackPageStaysBlack() {
        val amoled = themes.last()
        for (style in UiStyle.entries) assertEquals(style.name, black, amoled.coat.dressed(BoxLook(style), amoled.accent, amoled.ink).page)
    }

    @Test
    fun colorsPickedByTheUserAreKept() {
        val light = themes.first()
        for (style in UiStyle.entries - UiStyle.OUTLINE) {
            val coat = light.coat.dressed(BoxLook(style), light.accent, light.ink, isPicked = true)
            assertEquals(style.name, light.coat.page to light.coat.surface, coat.page to coat.surface)
        }
        // Lines have no surface, only the page.
        assertEquals(light.coat.page, light.coat.dressed(BoxLook(UiStyle.OUTLINE), light.accent, light.ink, isPicked = true).surface)
    }

    @Test
    fun greysStayGreys() {
        val grey = 0xFF808080.toInt()
        assertEquals(0xFFCCCCCC.toInt(), tone(grey, 0.5f, 0.8f))
        assertEquals(grey, turned(grey, 90f))
        assertEquals(0xFF00FF00.toInt(), turned(0xFFFF0000.toInt(), 120f))
    }
}
