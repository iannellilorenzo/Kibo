package com.iannox.kibo.stickers.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerMaskTest {
    private fun rub() = StickerMask.Rub(Stroke(0, 10f).apply { add(1f, 2f) }, restores = false, softPct = 20)

    @Test
    fun theBoxHoldsAllThatCanBeSeen() {
        // Rows may be longer than the picture is wide: what is past it is not of the picture.
        val alphas = ByteArray(6 * 4)
        alphas[1 * 6 + 1] = -1
        alphas[2 * 6 + 2] = 100
        alphas[0] = 5
        alphas[3 * 6 + 5] = -1
        assertEquals(StickerMask.Box(0.25f, 0.25f, 0.75f, 0.75f), StickerMask.boxOf(alphas, row = 6, width = 4, height = 4))
        assertNull(StickerMask.boxOf(ByteArray(16), 4, 4, 4))
    }

    @Test
    fun itTurnsWithThePicture() {
        val corner = StickerMask.Box(0f, 0f, 0.25f, 0.5f)
        assertEquals(corner, corner.turned(StickerTurn()))
        assertEquals("clockwise, from the top left to the top right", StickerMask.Box(0.5f, 0f, 1f, 0.25f), corner.turned(StickerTurn(1)))
        assertEquals(StickerMask.Box(0.75f, 0.5f, 1f, 1f), corner.turned(StickerTurn(2)))
        assertEquals(StickerMask.Box(0f, 0f, 0.5f, 0.25f), corner.turned(StickerTurn(1, mirrored = true)))
        assertEquals(StickerCut.Area(25f, 50f, 50f, 100f), corner.area(200, 200))
    }

    @Test
    fun aRubIsUndoneAlone() {
        val first = rub()
        val mask = StickerMask() + first + rub()
        assertEquals(listOf(first), mask.undone().rubs)
        assertTrue(mask.undone().undone().isEmpty)
        assertTrue(StickerMask().undone().isEmpty)
        assertFalse(mask.trimming(false).undone().trims)
    }

    @Test
    fun aCopyDoesNotGoOnWithTheFinger() {
        val rub = rub()
        val copy = (StickerMask() + rub).copy()
        rub.stroke.add(3f, 4f)
        assertEquals(1, copy.rubs.single().stroke.xs.size)
    }

    @Test
    fun aPictureNeverRubbedIsLeftAsItIs() {
        assertTrue(StickerDesign(mask = StickerMask(trims = false)).changesNothing)
        assertFalse(StickerDesign(mask = StickerMask() + rub()).changesNothing)
        assertNotEquals(StickerMask() + rub(), StickerMask())
    }
}
