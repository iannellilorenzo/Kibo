package com.iannox.kibo.stickers.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerFrameTest {
    @Test
    fun aStickerIsAsLargeWithAnyFrameAndShowsItsPicture() {
        for (kind in StickerFrame.Kind.entries) for (pct in StickerFrame.SIZES_PCT) for ((wide, tall) in listOf(300 to 400, 400 to 300, 1000 to 200)) {
            val design = StickerDesign(borderPct = StickerDesign.BORDERS_PCT.last, frame = StickerFrame(kind, sizePct = pct))
            val (width, height) = design.size(wide, tall, 500)
            assertEquals("$kind $pct", 500, maxOf(width, height))
            val around = design.frame!!.insets(500f).plus(100f)
            assertTrue("$kind $pct", width - around.across > 0 && height - around.down > 0)
            assertEquals("the picture keeps its shape", wide / tall.toFloat(), (width - around.across) / (height - around.down), 0.2f * wide / tall)
        }
    }

    @Test
    fun withoutOneNothingChanges() {
        assertEquals(375 to 500, StickerDesign().size(300, 400, 500))
        assertTrue(StickerDesign().changesNothing)
        assertTrue(!StickerDesign(frame = StickerFrame(StickerFrame.Kind.TAPE)).changesNothing)
    }
}
