package com.iannox.kibo.bar

/** The three suggestions on show, from left to right, and how they share the bar. */
internal class WordPlaces private constructor(val words: List<String>, val weights: List<Float>, val isSmaller: Boolean) {
    companion object {
        /** Top match in the middle, the second on the left and the third on the right. */
        fun of(candidates: List<String>): WordPlaces {
            val words = listOf(1, 0, 2).map { candidates.getOrNull(it).orEmpty() }
            // A date is of several words, whose end tells the most. Single words keep to their places as they are written.
            val isUneven = words.any { ' ' in it && it.length > EVEN_CHARS }
            return WordPlaces(
                words,
                weights = words.map { if (isUneven) it.length + PADDING_CHARS else 1f },
                isSmaller = isUneven && words.sumOf { it.length } > SMALLER_FROM_CHARS
            )
        }

        /** The room around a text takes about as much as these. */
        private const val PADDING_CHARS = 4f
        /** What fits in a third of the bar. */
        private const val EVEN_CHARS = 13
        /** Three texts longer than this together are written smaller, to fit whole. */
        private const val SMALLER_FROM_CHARS = 40
    }
}
