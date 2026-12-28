package com.iannox.kibo.ui

import android.graphics.Color
import kotlin.math.pow
import kotlin.math.roundToInt

internal fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

internal fun withAlpha(color: Int, alpha: Float) = withAlpha(color, (alpha * 255).toInt())

internal fun opaque(color: Int) = color or (0xFF shl 24)

/** As #RRGGBB, without its alpha. */
internal fun hexOf(color: Int) = "#%06X".format(color and 0xFFFFFF)

/** [from] moved towards [to] by [amount], opaque. */
internal fun blend(from: Int, to: Int, amount: Float): Int {
    fun channel(shift: Int): Int {
        val start = (from ushr shift) and 0xFF
        val end = (to ushr shift) and 0xFF
        return (start + (end - start) * amount).roundToInt() shl shift
    }
    return opaque(channel(16) or channel(8) or channel(0))
}

/** How far apart two opaque colors are to the eye, by WCAG: from 1, the same, to 21, black on white. */
internal fun contrast(one: Int, other: Int): Float {
    val lights = listOf(light(one), light(other))
    return (lights.max() + 0.05f) / (lights.min() + 0.05f)
}

/** Black or white, whichever shows better on [color]. */
internal fun readableOn(color: Int) =
    if (contrast(color, Color.BLACK) >= contrast(color, Color.WHITE)) Color.BLACK else Color.WHITE

private fun light(color: Int): Float {
    fun channel(shift: Int): Float {
        val value = ((color ushr shift) and 0xFF) / 255f
        return if (value <= 0.04045f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)
    }
    return 0.2126f * channel(16) + 0.7152f * channel(8) + 0.0722f * channel(0)
}
