package com.iannox.kibo.stickers.design

import com.iannox.kibo.stickers.design.StickerLayer.Entrance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPiecesTest {
    private fun pieces(text: String, entrance: Entrance) = TextPieces.of(text, entrance)!!

    private fun written(text: String, entrance: Entrance) = pieces(text, entrance).map { text.substring(it) }

    @Test
    fun spacesTakeNoTimeAndAccentsStayOnTheirLetter() {
        assertEquals(listOf("p", "e\u0300", "x", "😀"), written("pe\u0300 x\n😀", Entrance.TYPE))
        assertEquals(listOf("Ciao,", "come", "va?"), written(" Ciao,  come\nva?", Entrance.WORDS))
        assertNull(TextPieces.of("ciao", Entrance.FADE))
    }

    @Test
    fun lettersComeOneAtATime() {
        val pieces = pieces("abcd", Entrance.TYPE)
        fun at(shown: Float) = (0..3).map { pieces.shownAt(it, shown) }
        assertEquals(listOf(1f, 0f, 0f, 0f), at(0.1f))
        assertEquals(listOf(1f, 1f, 0f, 0f), at(0.5f))
        assertEquals(listOf(1f, 1f, 1f, 1f), at(0.99f))
    }

    @Test
    fun wordsComeOnInTurnAndAWaveOverlaps() {
        assertEquals(listOf(1f, 0.5f, 0f), pieces("a b c", Entrance.WORDS).let { p -> (0..2).map { p.shownAt(it, 0.5f) } })
        val wave = pieces("abcdef", Entrance.WAVE)
        val half = (0..5).map { wave.shownAt(it, 0.5f) }
        assertEquals(half.sortedDescending(), half)
        assertTrue("more than one on its way", half.count { it > 0 && it < 1 } > 1)
        assertTrue((0..5).all { wave.shownAt(it, 1f) == 1f })
    }
}
