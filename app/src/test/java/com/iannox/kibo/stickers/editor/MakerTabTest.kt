package com.iannox.kibo.stickers.editor

import com.iannox.kibo.FakeContext
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.LayerPicture
import com.iannox.kibo.stickers.design.StickerDrawing
import com.iannox.kibo.stickers.design.StickerLayer
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MakerTabTest {
    private val draft = StickerDraft(FakeContext(File(".")))
    private val collage = Collage(List(2) { Collage.Cell(LayerPicture(ByteArray(1))) })

    @Test
    fun onlyACollageHasATabForItsPictures() {
        assertFalse(MakerTab.COLLAGE in MakerTab.of(draft, isOfMany = false))
        draft.collage = collage
        assertEquals(MakerTab.entries, MakerTab.of(draft, isOfMany = false))
        assertEquals(R.string.sticker_tab_collage, MakerTab.COLLAGE.label(draft))
        draft.collage = collage.copy(inTurn = true)
        assertEquals(R.string.sticker_tab_scenes, MakerTab.COLLAGE.label(draft))
    }

    @Test
    fun manyThatMoveEachKeepTheirOwnPart() {
        assertTrue(MakerTab.MOTION in MakerTab.of(draft, isOfMany = true))
        draft.motion = StickerDraft.Motion(8_000, showsOrder = true)
        assertFalse(MakerTab.MOTION in MakerTab.of(draft, isOfMany = true))
        assertTrue(MakerTab.MOTION in MakerTab.of(draft, isOfMany = false))
        assertFalse(MakerTab.SOUND in MakerTab.of(draft, isOfMany = true))
    }

    @Test
    fun itOpensOnWhatIsMostLikelyWanted() {
        assertEquals(MakerTab.SHAPE, MakerTab.first(draft, isOfMany = false, hasTemplates = true))
        assertEquals(MakerTab.SHAPE, MakerTab.first(draft, isOfMany = true, hasTemplates = false))
        assertEquals(MakerTab.TEMPLATES, MakerTab.first(draft, isOfMany = true, hasTemplates = true))
        draft.collage = collage
        assertEquals(MakerTab.COLLAGE, MakerTab.first(draft, isOfMany = false, hasTemplates = true))
        draft.add(StickerLayer(StickerDrawing()))
        assertEquals(MakerTab.LAYERS, MakerTab.first(draft, isOfMany = false, hasTemplates = true))
    }
}
