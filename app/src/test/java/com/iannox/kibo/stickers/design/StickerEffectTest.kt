package com.iannox.kibo.stickers.design

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerEffectTest {
    private val width = 512f
    private val height = 300f

    /** What can be seen of them: one that is past an edge may be anywhere there. */
    private fun StickerEffect.seen(passed: Float, lastsMs: Int) =
        specks(width, height, passed, lastsMs).map { it.takeIf { it.size > 0.5f && it.y > -it.size / 2 && it.y < height + it.size / 2 } }

    @Test
    fun itStartsOverWhereItEnds() {
        for (kind in StickerEffect.Kind.entries) for (lastsMs in listOf(500, 2_400, 10_000)) {
            val effect = StickerEffect(kind)
            val start = effect.seen(0f, lastsMs)
            val end = effect.seen(0.9999f, lastsMs)
            for ((from, to) in start.zip(end)) if (from != null && to != null) {
                assertEquals("$kind in $lastsMs", from.x, to.x, 2f)
                assertEquals("$kind in $lastsMs", from.y, to.y, 2f)
                assertEquals(from.size, to.size, 1f)
            }
        }
    }

    @Test
    fun snowFallsAndHeartsRise() {
        fun moves(kind: StickerEffect.Kind) = StickerEffect(kind).run { specks(width, height, 0.5f, 4_000).zip(specks(width, height, 0.501f, 4_000)) }
            .map { (from, to) -> to.y - from.y }.filter { abs(it) < height / 2 }
        assertTrue(moves(StickerEffect.Kind.SNOW).all { it > 0 })
        assertTrue(moves(StickerEffect.Kind.HEARTS).all { it < 0 })
    }

    @Test
    fun theyAreAsManyAsLargeAndOfTheColorsPicked() {
        val effect = StickerEffect(StickerEffect.Kind.CONFETTI, listOf(1, 2, 3), amount = 90)
        val specks = effect.specks(width, height, 0.3f, 3_000)
        assertEquals(90, specks.size)
        assertEquals(setOf(1, 2, 3), specks.map { it.color }.toSet())
        val twice = effect.copy(sizePct = 200).specks(width, height, 0.3f, 3_000)
        for ((one, other) in specks.zip(twice)) assertEquals(one.size * 2, other.size, 0.01f)
    }

    @Test
    fun anEffectMakesAStickerMove() {
        assertTrue(StickerDesign(effect = StickerEffect(StickerEffect.Kind.SNOW)).overMoves)
        assertEquals(false, StickerDesign().overMoves)
    }
}
