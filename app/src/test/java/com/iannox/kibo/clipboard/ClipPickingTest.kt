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
        for (id in listOf(3L, 1L, 2L)) picking.toggle(text(id))
        assertEquals(listOf(3L, 1L, 2L), picking.ids)
        picking.toggle(text(1))
        assertEquals(listOf(3L, 2L), picking.ids)
    }

    @Test
    fun textsArePastedAndPicturesJoinedButNeverTogether() {
        assertFalse("nothing to paste", picking.canPaste)
        picking.toggle(text(1))
        assertTrue(picking.canPaste)
        picking.toggle(picture(2))
        assertFalse(picking.canPaste || picking.canJoin)
        picking.toggle(text(1))
        assertFalse("one alone", picking.canJoin)
        picking.toggle(picture(3))
        assertTrue(picking.canJoin)
        for (id in 4L..JoinActivity.MOST + 2) picking.toggle(picture(id))
        assertFalse("too many", picking.canJoin)
    }

    @Test
    fun aWholeSectionIsPickedAndLeftAtOnce() {
        val section = listOf(text(1), text(2), text(3))
        picking.toggle(section[1])
        assertFalse(picking.hasAll(section))
        picking.toggleAll(section)
        assertEquals(listOf(2L, 1L, 3L), picking.ids)
        picking.toggleAll(section)
        assertEquals(emptyList<Long>(), picking.ids)
    }

    @Test
    fun whatExpiresIsNoLongerPicked() {
        for (id in 1L..3) picking.toggle(text(id))
        picking.keepOnly(listOf(text(3), text(1)))
        assertEquals(listOf(1L, 3L), picking.ids)
    }

    @Test
    fun theTimeLeftIsRoundedUp() {
        assertEquals("1m", ClipCardContent.timeLeft(1))
        assertEquals("0m", ClipCardContent.timeLeft(-5))
        assertEquals("1h", ClipCardContent.timeLeft(60 * 60_000L))
        assertEquals("1h 1m", ClipCardContent.timeLeft(60 * 60_000L + 1))
    }
}
