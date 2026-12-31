package com.iannox.kibo.themes

import android.graphics.Color
import com.iannox.kibo.ui.blend
import com.iannox.kibo.ui.contrast
import com.iannox.kibo.ui.luminance
import com.iannox.kibo.ui.opaque
import kotlin.math.abs

/** The four colors an [OwnTheme] is made of. */
internal data class ThemeColors(val background: Int, val keys: Int, val text: Int, val accent: Int) {
    companion object {
        fun isLight(background: Int) = luminance(background) > 0.4f

        /**
         * Themes that go with a picture whose [main] colors are these, the most common first: the dark
         * ones, then the light ones. All of them are easy to read, whatever the picture.
         */
        fun matching(main: List<Int>): List<List<ThemeColors>> {
            val seeds = main.map(::opaque).fold(emptyList<Int>()) { kept, color ->
                if (kept.any { distance(it, color) < ALIKE }) kept else kept + color
            }
            return listOf(seeds.map { dark(it, accentFor(it, seeds)) }, seeds.map { light(it, accentFor(it, seeds)) })
                .map { it.distinct() }.filter { it.isNotEmpty() }
        }

        private fun dark(seed: Int, accent: Int): ThemeColors {
            val background = towards(Color.BLACK, seed) { contrast(it, Color.WHITE) >= 14 }
            return ThemeColors(
                background = background,
                keys = blend(background, Color.WHITE, 0.14f),
                text = blend(Color.WHITE, seed, 0.1f),
                accent = towards(Color.WHITE, accent) { contrast(it, background) >= 5 }
            )
        }

        private fun light(seed: Int, accent: Int): ThemeColors {
            val background = towards(Color.WHITE, seed) { contrast(it, Color.BLACK) >= 15 }
            val keys = blend(background, Color.WHITE, 0.75f)
            return ThemeColors(
                background = background,
                keys = keys,
                text = towards(Color.BLACK, seed) { contrast(it, keys) >= 10 },
                accent = towards(Color.BLACK, accent) { contrast(it, background) >= 4 }
            )
        }

        /** The liveliest of the other colors, for Enter to stand out, unless they are all grays. */
        private fun accentFor(seed: Int, seeds: List<Int>) =
            seeds.filter { it != seed }.maxByOrNull(::liveliness)?.takeIf { liveliness(it) >= LIVELY } ?: seed

        /** [from], moved no further towards [end] than it takes to be [enough]. */
        private fun towards(end: Int, from: Int, enough: (Int) -> Boolean) =
            (0..STEPS).map { blend(from, end, it / STEPS.toFloat()) }.firstOrNull(enough) ?: end

        private fun channels(color: Int) = listOf(16, 8, 0).map { (color ushr it) and 0xFF }

        private fun liveliness(color: Int) = channels(color).run { max() - min() }

        private fun distance(one: Int, other: Int) = channels(one).zip(channels(other)) { a, b -> abs(a - b) }.sum()

        private const val STEPS = 25
        private const val ALIKE = 48
        private const val LIVELY = 48
    }
}
