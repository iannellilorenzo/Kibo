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
    val lights = listOf(luminance(one), luminance(other))
    return (lights.max() + 0.05f) / (lights.min() + 0.05f)
}

/** Black or white, whichever shows better on [color]. */
internal fun readableOn(color: Int) =
    if (contrast(color, Color.BLACK) >= contrast(color, Color.WHITE)) Color.BLACK else Color.WHITE

/** How light it is to the eye, from 0 to 1. */
internal fun luminance(color: Int): Float {
    fun channel(shift: Int): Float {
        val value = ((color ushr shift) and 0xFF) / 255f
        return if (value <= 0.04045f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)
    }
    return 0.2126f * channel(16) + 0.7152f * channel(8) + 0.0722f * channel(0)
}

/** How saturated an accent is that is no shade of grey: those for the dark are pale. */
private const val FULL_COLOR = 0.25f

/** The hue of [color] in a lighter or deeper tone; the greys stay greys. */
internal fun tone(color: Int, saturation: Float, value: Float): Int {
    val (hue, full) = hsvOf(color)
    return ofHsv(hue, saturation * minOf(full / FULL_COLOR, 1f), value)
}

/** [color] with its hue [degrees] further. */
internal fun turned(color: Int, degrees: Float): Int {
    val (hue, saturation, value) = hsvOf(color)
    return ofHsv((hue + degrees + 360) % 360, saturation, value)
}

private fun hsvOf(color: Int): FloatArray {
    val red = ((color ushr 16) and 0xFF) / 255f
    val green = ((color ushr 8) and 0xFF) / 255f
    val blue = (color and 0xFF) / 255f
    val most = maxOf(red, green, blue)
    val range = most - minOf(red, green, blue)
    val sixth = when {
        range == 0f -> 0f
        most == red -> (green - blue) / range + 6
        most == green -> (blue - red) / range + 2
        else -> (red - green) / range + 4
    }
    return floatArrayOf(sixth * 60 % 360, if (most == 0f) 0f else range / most, most)
}

private fun ofHsv(hue: Float, saturation: Float, value: Float): Int {
    fun channel(from: Int): Int {
        val at = (from + hue / 60) % 6
        return (255 * value * (1 - saturation * minOf(at, 4 - at, 1f).coerceAtLeast(0f))).roundToInt()
    }
    return opaque((channel(5) shl 16) or (channel(3) shl 8) or channel(1))
}
