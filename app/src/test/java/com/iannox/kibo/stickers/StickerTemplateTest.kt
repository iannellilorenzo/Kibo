package com.iannox.kibo.stickers

import com.iannox.kibo.stickers.design.StickerCut
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerDrawing
import com.iannox.kibo.stickers.design.StickerEffect
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerMask
import com.iannox.kibo.stickers.design.StickerTone
import com.iannox.kibo.stickers.design.StickerTurn
import org.junit.Assert.assertEquals
import org.junit.Test

class StickerTemplateTest {
    private val layers = listOf(StickerLayer(StickerDrawing()))
    private val heart = StickerCut.Frame(StickerCut.FrameShape.HEART, 0.2f, 0.9f, 3f)

    @Test
    fun itHasNothingOfWhichPartWasKept() {
        val design = StickerDesign(heart, StickerTurn(1, mirrored = true), StickerTone(brightness = 20), 5, 7, 9, layers = layers)
        assertEquals(StickerDesign(StickerCut.Frame(heart.shape), StickerTurn(), StickerTone(brightness = 20), 5, 7, 9, layers = layers), design.template())
        assertEquals(StickerCut.Whole, StickerDesign(cut = StickerCut.Outline(floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f))).template().cut)
    }

    @Test
    fun theOneWearingItKeepsItsPart() {
        val template = StickerDesign(StickerCut.Frame(StickerCut.FrameShape.STAR), borderPct = 4, layers = layers)
        val turn = StickerTurn(2)
        val worn = StickerDesign(heart, turn, borderPct = 1).wearing(template)
        assertEquals(template.copy(cut = heart.copy(shape = StickerCut.FrameShape.STAR), turn = turn), worn)
        assertEquals("without a shape of its own", heart, StickerDesign(heart).wearing(StickerDesign(layers = layers)).cut)
        assertEquals(template.cut, StickerDesign().wearing(template).cut)
    }

    @Test
    fun whatWasRubbedOutIsOfOnePictureAndAnEffectOfAny() {
        val mask = StickerMask() + StickerMask.everything()
        val effect = StickerEffect(StickerEffect.Kind.HEARTS)
        val template = StickerDesign(mask = mask, effect = effect).template()
        assertEquals(StickerDesign(effect = effect), template)
        assertEquals(StickerDesign(mask = mask, effect = effect), StickerDesign(mask = mask).wearing(template))
    }

    @Test
    fun aFrameGoesFromEdgeToEdge() {
        val frame = StickerCut.Frame(StickerCut.FrameShape.SQUARE)
        // Of a picture twice as wide as tall, a square is half of it across and all of it down.
        assertEquals(StickerCut.Area(50f, 50f, 100f, 100f), frame.placed(0f, 0f, 200, 100).area(200, 100))
        assertEquals(StickerCut.Area(150f, 50f, 100f, 100f), frame.placed(1f, 1f, 200, 100).area(200, 100))
        assertEquals(0.5f to 0.5f, frame.place(200, 100))
        assertEquals(1f to 0.5f, frame.placed(1f, 0f, 200, 100).place(200, 100))
        assertEquals(StickerCut.Area(175f, 25f, 50f, 50f), frame.zoomed(2f).placed(1f, 0f, 200, 100).area(200, 100))
    }
}
