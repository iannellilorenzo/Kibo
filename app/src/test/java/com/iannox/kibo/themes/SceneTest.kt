package com.iannox.kibo.themes

import com.iannox.kibo.FakeContext
import com.iannox.kibo.ui.contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SceneTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun whatIsWrittenOnTheBarCanBeReadOverEveryColor() {
        val ready = ReadyThemes.all.map { it.colors.run { OwnTheme(0, "", background, keys, text, accent).palette(hasPhoto = false) } }
        for (palette in listOf(KeyboardPalette.dark(), KeyboardPalette.light(), KeyboardPalette.amoled()) + ready) with(palette) {
            val enough = minOf(4.5f, contrast(background, barText) * 0.7f)
            for (color in DrawnScene.colors(background, barText, keyEnterBg, look.secondOf(keyEnterBg))) {
                assertTrue(contrast(color, barText) >= enough)
                assertNotEquals("there is something to see", background, color)
            }
        }
    }

    @Test
    fun amoledStaysBlackAndAThemeWithItsOwnKeepsIt() {
        val context = FakeContext(folder.root)
        assertNull(ScenePick.of(context, ThemePick(ThemeSettings.THEME_DARK)))
        ThemeSettings.THEME_SCENE.set(context, Scene.BUBBLES.number)
        assertEquals(Scene.BUBBLES, ScenePick.of(context, ThemePick(ThemeSettings.THEME_DARK))?.scene)
        assertNull(ScenePick.of(context, ThemePick(ThemeSettings.THEME_AMOLED)))
        val own = ThemePick(ThemeSettings.THEME_OWN, 1)
        OwnThemes.add(context, ThemeSlot.ALWAYS, OwnTheme(0, "", 0, 0, 0, 0))
        assertEquals("as the others", Scene.BUBBLES, ScenePick.of(context, own)?.scene)
        OwnThemes.change(context, 1) { copy(scene = Scene.NONE) }
        assertNull(ScenePick.of(context, own))
        OwnThemes.change(context, 1) { copy(scene = Scene.AURORA.number, veil = 30, keyOpacity = 55) }
        assertEquals(ScenePick(Scene.AURORA, 70, 55), ScenePick.of(context, own))
    }

    @Test
    fun aSceneOfANewerKiboIsNone() {
        assertNull(Scene.of(99))
        assertNull(Scene.of(-1))
        assertEquals(OwnTheme.SCENE_AS_OTHERS, OwnThemes.sceneOf(99))
    }
}
