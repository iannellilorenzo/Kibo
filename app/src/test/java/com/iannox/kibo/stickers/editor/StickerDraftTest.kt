package com.iannox.kibo.stickers.editor

import android.graphics.Typeface
import com.iannox.kibo.FakeContext
import com.iannox.kibo.stickers.StickerProject
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.LayerPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerDrawing
import com.iannox.kibo.stickers.design.StickerEffect
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerText
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerDraftTest {
    private val draft = StickerDraft(FakeContext(File(".")))
    private val video = StickerDraft.Motion(8_000, hasSound = true, showsOrder = false)
    private val hearts = StickerEffect(StickerEffect.Kind.HEARTS)

    // android.jar has no way to make one.
    private val typeface = Typeface::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()

    private fun text(written: String) =
        StickerLayer(StickerText(written, StickerText.Look(0, typeface, 1, StickerText.Style.OUTLINE, 0, caps = true)))
    private fun collage(pictures: Int) = Collage(List(pictures) { Collage.Cell(LayerPicture(ByteArray(it + 1))) })

    @Test
    fun aStillPictureMovesOnlyForItsEffect() {
        assertNull(draft.lastsMs)
        draft.setEffect(hearts)
        assertTrue(draft.motion!!.isStill)
        assertNull("nothing under the layers moves", draft.ownLastsMs)
        draft.setEffect(null)
        assertNull(draft.motion)
        assertEquals(StickerClip(), draft.clip)
    }

    @Test
    fun aVideoGoesOnMovingWithoutAnEffect() {
        draft.motion = video
        draft.setEffect(hearts)
        draft.setEffect(null)
        assertEquals(video, draft.motion)
        assertEquals(draft.lastsMs, draft.ownLastsMs)
    }

    @Test
    fun aNewLayerIsOverTheOthersAndPicked() {
        draft.add(text("one"))
        draft.add(text("two"))
        assertEquals(1, draft.picked)
        assertEquals("two", (draft.design.layers[1].content as StickerText).written)
        repeat(StickerDraft.MAX_LAYERS - 2) { draft.add(text("more")) }
        assertFalse(draft.hasRoom)
    }

    @Test
    fun pickingALayerPutsThePenDown() {
        draft.add(StickerLayer(StickerDrawing()))
        draft.inking = true
        draft.picked = 0
        assertFalse(draft.inking)
    }

    @Test
    fun aTabLeavesTheFingerOnlyWhatItTellsOf() {
        draft.add(text("one"))
        draft.turnTo(MakerTab.SHAPE)
        assertEquals(-1, draft.picked)
        draft.rubbing = true
        assertTrue(draft.takesFinger)
        draft.turnTo(MakerTab.SHAPE)
        assertTrue("still there", draft.rubbing)
        draft.turnTo(MakerTab.TONE)
        assertFalse(draft.takesFinger)
        draft.turnTo(MakerTab.COLLAGE)
        assertTrue(draft.arranging)
        draft.turnTo(MakerTab.LAYERS)
        assertFalse(draft.arranging)
    }

    @Test
    fun aPictureTouchedWhileSwappingTradesPlacesWithTheOneBeingChanged() {
        val collage = collage(3)
        draft.collage = collage
        draft.touchCell(0)
        assertEquals("only picked", collage, draft.collage)
        draft.swapping = true
        draft.touchCell(2)
        assertEquals(collage.swapped(0, 2), draft.collage)
        assertEquals(2, draft.cell)
        assertFalse(draft.swapping)
    }

    @Test
    fun aTemplateLeavesAStillPictureStillAndAVideoItsPart() {
        draft.wear(StickerProject(StickerDesign(borderPct = 3), null, ""))
        assertEquals(3, draft.design.borderPct)
        assertNull(draft.motion)

        val part = StickerClip(fromMs = 1_000, lengthMs = 2_000)
        draft.motion = video
        draft.clip = part
        draft.wear(StickerProject(StickerDesign(), StickerClip(lengthMs = 4_000, speedPct = 200), ""))
        assertEquals(part.copy(speedPct = 200), draft.clip)
    }

    @Test
    fun ofManyThatOneMovesIsNoReasonForTheOthersTo() {
        draft.motion = video
        assertNull(draft.pace())
        draft.setEffect(hearts)
        assertEquals(draft.lastsMs, draft.pace()!!.lengthMs)
    }

    @Test
    fun whatWasLeftEmptyIsNotInTheSticker() {
        draft.add(text(" "))
        draft.add(StickerLayer(StickerDrawing()))
        draft.add(text("hi"))
        assertEquals(listOf("hi"), draft.finished().layers.map { (it.content as StickerText).written })
    }
}
