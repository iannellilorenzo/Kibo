package com.iannox.kibo.stickers.design

import com.iannox.kibo.R
import com.iannox.kibo.ui.blend

/** Colors that follow each other: along a [Stroke], or across the letters of a text. */
internal enum class Hues(val label: Int, vararg colors: Long) {
    RAINBOW(R.string.hues_rainbow, 0xFFFF1744, 0xFFFF9100, 0xFFFFEA00, 0xFF00E676, 0xFF2979FF, 0xFFD500F9),
    PASTEL(R.string.hues_pastel, 0xFFFFADAD, 0xFFFFD6A5, 0xFFFDFFB6, 0xFFCAFFBF, 0xFF9BF6FF, 0xFFBDB2FF),
    SUNSET(R.string.hues_sunset, 0xFFFFD54F, 0xFFFF7043, 0xFFEC407A, 0xFF7E57C2),
    SEA(R.string.hues_sea, 0xFFB2FFFF, 0xFF26C6DA, 0xFF1E88E5, 0xFF283593),
    GOLD(R.string.hues_gold, 0xFFFFF59D, 0xFFFFC107, 0xFFB8860B, 0xFFFFE082);

    val colors = colors.map { it.toInt() }

    /** After [turns] of all of them, the last one going back into the first. */
    fun at(turns: Float): Int {
        val place = turns.mod(1f) * colors.size
        val i = place.toInt().coerceAtMost(colors.lastIndex)
        return blend(colors[i], colors[(i + 1) % colors.size], place - i)
    }
}
