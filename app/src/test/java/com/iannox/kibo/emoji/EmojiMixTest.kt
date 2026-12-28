package com.iannox.kibo.emoji

import com.iannox.kibo.stickers.design.StickerCut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiMixTest {
    private val mix = EmojiMix("😀", "🎩", x = 0f, y = 0f, sizePct = 60)

    @Test
    fun theStickerIsAsLargeAsBothTogether() {
        assertEquals("one inside the other", StickerCut.Area(0f, 0f, 1f, 1f), mix.area())
        val above = mix.moved(0f, -0.5f).area()
        assertEquals(1.3f, above.height, 0.001f)
        assertEquals(above.height, above.width, 0f)
        assertEquals(-0.15f, above.centerY, 0.001f)
        assertEquals("nothing over it yet", 1f, EmojiMix("😀", x = 0.6f).area().width, 0f)
    }

    @Test
    fun theSecondOneNeverLeavesThePaper() {
        val far = mix.moved(9f, -9f)
        assertEquals(EmojiMix.SEEN / 2 - 0.3f, far.x, 0.001f)
        assertEquals(-far.x, far.y, 0.001f)
        val large = far.resized(900f)
        assertEquals(EmojiMix.SIZES_PCT.last, large.sizePct)
        assertEquals(EmojiMix.SEEN / 2 - 0.75f, large.x, 0.001f)
        assertTrue("a corner sticks out more than a side", far.turned(45f).x < far.x)
    }

    @Test
    fun turningGoesAllTheWayAround() {
        assertEquals(-165f, mix.copy(angle = 180f).turned(15f).angle, 0.001f)
        assertEquals(0f, (1..24).fold(mix) { turned, _ -> turned.turned(15f) }.angle, 0.001f)
    }
}
