package com.iannox.kibo.stickers.design

import java.text.BreakIterator

/** The letters or the words of a text, by where they are in it, that come on one after the other. */
internal class TextPieces private constructor(
    private val ranges: List<IntRange>,
    private val entrance: StickerLayer.Entrance
) : Iterable<IntRange> by ranges {
    /** From how far below each comes, in heights of the text. */
    val rise = when (entrance) {
        StickerLayer.Entrance.WAVE -> 0.9f
        StickerLayer.Entrance.WORDS -> 0.3f
        else -> 0f
    }

    /** How much of the [i]th is there once [shown] of the whole is, both from 0 to 1. */
    fun shownAt(i: Int, shown: Float): Float = when (entrance) {
        // Rounded, the last one may be a little less than due.
        StickerLayer.Entrance.TYPE -> if (shown * ranges.size > i + 0.001f) 1f else 0f
        StickerLayer.Entrance.WORDS -> (shown * ranges.size - i).coerceIn(0f, 1f)
        // Each one starts before those ahead of it are done.
        else -> ((shown - (1 - WAVE_LENGTH) * i / ranges.size) / WAVE_LENGTH).coerceIn(0f, 1f)
    }

    companion object {
        private const val WAVE_LENGTH = 0.4f
        private val WORD = Regex("\\S+")

        /** Null for an [entrance] that takes the text as a whole. */
        fun of(text: String, entrance: StickerLayer.Entrance): TextPieces? = when (entrance) {
            StickerLayer.Entrance.TYPE, StickerLayer.Entrance.WAVE -> TextPieces(letters(text), entrance)
            StickerLayer.Entrance.WORDS -> TextPieces(WORD.findAll(text).map { it.range }.toList(), entrance)
            else -> null
        }

        /** As they are read: an accent is of its letter. Spaces take no time. */
        fun letters(text: String): List<IntRange> {
            val ends = BreakIterator.getCharacterInstance().apply { setText(text) }
            return generateSequence(0) { ends.next().takeIf { end -> end != BreakIterator.DONE } }
                .zipWithNext { start, end -> start until end }.filter { text.substring(it).isNotBlank() }.toList()
        }
    }
}
