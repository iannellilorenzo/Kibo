package com.iannox.kibo.themes

import com.iannox.kibo.FakeContext
import com.iannox.kibo.ui.blend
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
    fun keysAreNeverSoThinThatTheirLettersAreHardToRead() {
        // Dark letters on light keys, over a dark page: nothing of it could be read through them.
        val far = OwnTheme(0, "", 0xFF101010.toInt(), 0xFFF0F0F0.toInt(), 0xFF202020.toInt(), 0xFFD02030.toInt()).palette(hasPhoto = false)
        val ready = ReadyThemes.all.map { it.colors.run { OwnTheme(0, "", background, keys, text, accent).palette(hasPhoto = false) } }
        for (palette in ready + far + KeyboardPalette.dark() + KeyboardPalette.light()) for (scene in Scene.entries) with(palette) {
            val over = over(ScenePick(scene, strengthPct = 100, keyOpacityPct = 20))
            val share = (over.keyBg ushr 24) / 255f
            val enough = minOf(4.5f, contrast(keyBg, keyText) * 0.75f) * 0.97f
            for (behind in DrawnScene.of(scene, this).colors + background) assertTrue(contrast(blend(behind, keyBg, share), keyText) >= enough)
        }
    }

    @Test
    fun asThinAsAskedWhereThatIsEnough() {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        assertEquals(30, KeyboardPalette.readableShare(black, white, listOf(black), 30))
        assertEquals("nothing to be read behind it", 100, KeyboardPalette.readableShare(white, white, listOf(black, white), 100))
        assertTrue(KeyboardPalette.readableShare(black, white, listOf(white), 30) in 50..75)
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
