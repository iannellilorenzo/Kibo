package com.iannox.kibo.stickers.design

import com.iannox.kibo.stickers.design.StickerShade.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerShadeTest {
    @Test
    fun aShadowTakesRoomWhereItFalls() {
        val below = StickerShade(Kind.SHADOW, degrees = 90, distancePct = 10, softPct = 4).insets(100f)
        assertEquals(4f, below.left, 0.01f)
        assertEquals(4f, below.right, 0.01f)
        assertEquals(0f, below.top, 0.01f)
        assertEquals(14f, below.bottom, 0.01f)
        assertEquals(StickerFrame.NO_INSETS, StickerShade(Kind.RELIEF).insets(100f))
    }

    @Test
    fun aPictureWithItStaysInTheSticker() {
        for (kind in Kind.entries) {
            val design = StickerDesign(shade = StickerShade(kind, distancePct = 30, softPct = 30))
            val (width, height) = design.size(400, 100, 512)
            assertEquals(512, maxOf(width, height))
            assertTrue(height > 0)
            assertFalse(design.changesNothing)
        }
    }
}
