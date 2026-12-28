package com.iannox.kibo.stickers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickersTest {
    private val still = "12.webp"
    private val moving = "12.moving.webp"
    private val gif = "12.gif"

    @Test
    fun whatsappGetsAStickerAndNotAPhoto() {
        val whatsapp = listOf("image/png", "image/gif", "image/webp", "image/webp.wasticker")
        assertEquals("image/webp.wasticker", Stickers.kindToSend(still, whatsapp))
        assertEquals("image/gif", Stickers.kindToSend(gif, whatsapp))
        assertEquals("not one it would take as a sticker", "image/webp", Stickers.kindToSend(moving, whatsapp))
    }

    @Test
    fun otherAppsGetTheFileAsItIsIfTheyCan() {
        for (accepted in listOf("image/*", "*/*")) {
            assertEquals("image/webp", Stickers.kindToSend(still, listOf(accepted)))
            assertEquals("image/gif", Stickers.kindToSend(gif, listOf("text/plain", accepted)))
        }
    }

    @Test
    fun anAppThatReadsOnlyPngGetsOne() {
        assertEquals("image/png", Stickers.kindToSend(still, listOf("image/png")))
        assertEquals("image/png", Stickers.kindToSend(gif, listOf("image/jpeg", "image/png")))
    }

    @Test
    fun onlyAnAppThatTakesVideosGetsTheSound() {
        for (accepted in listOf("video/*", "video/mp4", "*/*")) assertTrue(accepted, Stickers.takesVideo(listOf("image/png", accepted)))
        for (accepted in listOf("image/*", "video/webm")) assertFalse(accepted, Stickers.takesVideo(listOf(accepted)))
    }

    @Test
    fun anAppThatTakesNoPicturesGetsNone() {
        assertNull(Stickers.kindToSend(still, emptyList()))
        assertNull(Stickers.kindToSend(gif, listOf("text/plain", "video/*")))
    }
}
