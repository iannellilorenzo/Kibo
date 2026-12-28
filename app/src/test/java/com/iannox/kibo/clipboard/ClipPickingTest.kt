package com.iannox.kibo.clipboard

import com.iannox.kibo.pictures.JoinActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipPickingTest {
    private val picking = ClipPicking()

    private fun text(id: Long) = ClipboardHistory.Entry(id = id, text = "text $id", pinned = false, createdAtMs = id)
    private fun picture(id: Long) = ClipboardHistory.Entry(id = id, text = "", imageFileName = "clip_$id.png", pinned = false, createdAtMs = id)

    @Test
    fun clipsStayInTheOrderTheyWereTapped() {
        for (id in listOf(3L, 1L, 2L)) assertTrue(picking.toggle(text(id)))
        assertEquals(listOf(3L, 1L, 2L), picking.ids)
        picking.toggle(text(1))
        assertEquals(listOf(3L, 2L), picking.ids)
    }

    @Test
    fun textsAndPicturesAreNotMixed() {
        picking.toggle(text(1))
        assertTrue(picking.takes(text(2)))
        assertFalse(picking.takes(picture(3)))
        picking.toggle(text(1))
        assertTrue("with none left, either will do", picking.takes(picture(3)))
        picking.toggle(picture(3))
        assertTrue(picking.isOfPictures)
        assertFalse(picking.takes(text(1)))
    }

    @Test
    fun onlySoManyPicturesAreJoined() {
        for (id in 1L..JoinActivity.MOST) assertTrue(picking.toggle(picture(id)))
        assertFalse(picking.toggle(picture(100)))
        assertEquals(JoinActivity.MOST, picking.ids.size)
        assertTrue("one of them can still leave", picking.toggle(picture(1)))
    }

    @Test
    fun theTimeLeftIsRoundedUp() {
        assertEquals("1m", ClipCardContent.timeLeft(1))
        assertEquals("0m", ClipCardContent.timeLeft(-5))
        assertEquals("1h", ClipCardContent.timeLeft(60 * 60_000L))
        assertEquals("1h 1m", ClipCardContent.timeLeft(60 * 60_000L + 1))
    }
}
