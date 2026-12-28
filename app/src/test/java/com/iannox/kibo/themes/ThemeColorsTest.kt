package com.iannox.kibo.themes

import com.iannox.kibo.ui.contrast
import com.iannox.kibo.ui.hexOf
import com.iannox.kibo.ui.readableOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeColorsTest {
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val gray = 0xFF808080.toInt()
    private val orange = 0xFFF08040.toInt()
    private val violet = 0xFF6A3A9A.toInt()

    @Test
    fun everyThemeIsEasyToReadWhateverThePicture() {
        val colors = listOf(black, white, gray, orange, violet, 0xFFFFFF00.toInt(), 0xFF0000FF.toInt(), 0xFF00FF00.toInt())
        for (one in colors) for (other in colors) for (theme in ThemeColors.matching(listOf(one, other)).flatten()) {
            val name = "${hexOf(one)} ${hexOf(other)}: $theme"
            assertTrue(name, contrast(theme.text, theme.keys) >= 7f)
            assertTrue(name, contrast(theme.text, theme.background) >= 7f)
            assertTrue(name, contrast(theme.accent, theme.background) >= 4f)
        }
    }

    @Test
    fun aDarkRowComesBeforeALightOne() {
        val (dark, light) = ThemeColors.matching(listOf(violet, orange))
        assertEquals(2, dark.size)
        assertTrue(dark.all { readableOn(it.background) == white })
        assertTrue(light.all { readableOn(it.background) == black })
    }

    @Test
    fun enterTakesTheLiveliestOtherColor() {
        assertEquals("already clear on the dark", orange, ThemeColors.matching(listOf(gray, violet, orange))[0][0].accent)
        assertEquals("no gray while there is a color", orange, ThemeColors.matching(listOf(orange, gray))[0][0].accent)
    }

    @Test
    fun colorsAlikeMakeOneTheme() {
        assertEquals(listOf(1, 1), ThemeColors.matching(listOf(orange, orange + 0x040404)).map { it.size })
        assertEquals(emptyList<List<ThemeColors>>(), ThemeColors.matching(emptyList()))
    }
}
