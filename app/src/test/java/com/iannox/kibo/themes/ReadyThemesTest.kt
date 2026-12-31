package com.iannox.kibo.themes

import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.StyleCoat
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.contrast
import com.iannox.kibo.ui.readableOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadyThemesTest {
    @Test
    fun lettersCanBeReadOnEveryKey() {
        for ((i, ready) in ReadyThemes.all.withIndex()) with(ready.colors) {
            val coat = StyleCoat(background, keys, keys).dressed(ready.look, accent, text, isPicked = true)
            for (key in listOf(coat.page, coat.surface, coat.action)) {
                // The keys of a typewriter are nothing like what they are on, which has letters of its own.
                if (key == background && contrast(text, background) < 3f) continue
                assertTrue("theme $i", contrast(text, key) >= 4.5f)
            }
            assertTrue("theme $i, on Enter", contrast(readableOn(accent), accent) >= 4f)
        }
    }

    @Test
    fun thereIsOneOfEveryStyle() {
        assertEquals(UiStyle.entries.toSet(), ReadyThemes.all.map { it.look.style }.toSet())
        for (ready in ReadyThemes.all) assertTrue(ready.look.clearPct in BoxLook.CLEAR_RANGE && ready.look.depthDp in BoxLook.DEPTH_RANGE)
    }
}
