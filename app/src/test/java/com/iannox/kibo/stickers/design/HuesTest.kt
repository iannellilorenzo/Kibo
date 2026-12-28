package com.iannox.kibo.stickers.design

import com.iannox.kibo.ui.blend
import org.junit.Assert.assertEquals
import org.junit.Test

class HuesTest {
    @Test
    fun colorsGoRoundWithoutAJump() {
        for (hues in Hues.entries) {
            assertEquals(hues.colors[0], hues.at(0f))
            assertEquals("again from the start", hues.colors[0], hues.at(3f))
            assertEquals(hues.colors[1], hues.at(1f / hues.colors.size + 1e-6f))
            assertEquals("halfway back", blend(hues.colors.last(), hues.colors[0], 0.5f), hues.at(1 - 0.5f / hues.colors.size))
        }
    }
}
