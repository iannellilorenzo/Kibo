package com.iannox.kibo.stickers.design

import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import com.iannox.kibo.R

/** How the colors of a sticker's picture change: each from -100 to 100, over a [filter]. */
internal data class StickerTone(
    val filter: Filter = Filter.NONE,
    val brightness: Int = 0,
    val contrast: Int = 0,
    val saturation: Int = 0
) {
    enum class Filter(val label: Int, val matrix: FloatArray?) {
        NONE(R.string.filter_none, null),
        BLACK_WHITE(R.string.filter_black_white, grays(1f, 1f, 1f)),
        SEPIA(R.string.filter_sepia, grays(1.15f, 0.95f, 0.72f)),
        WARM(R.string.filter_warm, channels(1.12f, 1.02f, 0.86f)),
        COLD(R.string.filter_cold, channels(0.88f, 1.0f, 1.14f)),
        FADED(R.string.filter_faded, channels(0.78f, 0.78f, 0.8f, 38f)),
        NEGATIVE(R.string.filter_negative, channels(-1f, -1f, -1f, 255f)),
        NEON(R.string.filter_neon, floatArrayOf(
            1.6f, -0.5f, 0.3f, 0f, -20f,
            -0.4f, 1.5f, 0.2f, 0f, -20f,
            0.4f, -0.3f, 1.8f, 0f, -20f,
            0f, 0f, 0f, 1f, 0f
        ))
    }

    /** Null to leave them as they are. */
    fun colorFilter(): ColorFilter? {
        if (this == StickerTone()) return null
        val matrix = ColorMatrix()
        filter.matrix?.let { matrix.postConcat(ColorMatrix(it)) }
        if (saturation != 0) matrix.postConcat(ColorMatrix().apply { setSaturation(1 + saturation / 100f) })
        // Around the middle gray, for the picture not to get darker or lighter with it.
        val scale = 1 + contrast * (if (contrast > 0) 0.01f else 0.008f)
        matrix.postConcat(ColorMatrix(channels(scale, scale, scale, 128 * (1 - scale) + brightness * 1.2f)))
        return ColorMatrixColorFilter(matrix)
    }
}

private fun channels(red: Float, green: Float, blue: Float, plus: Float = 0f) = floatArrayOf(
    red, 0f, 0f, 0f, plus,
    0f, green, 0f, 0f, plus,
    0f, 0f, blue, 0f, plus,
    0f, 0f, 0f, 1f, 0f
)

/** Of one color, as bright as each channel looks to the eye. */
private fun grays(red: Float, green: Float, blue: Float) = floatArrayOf(red, green, blue).flatMap {
    listOf(0.213f * it, 0.715f * it, 0.072f * it, 0f, 0f)
}.toFloatArray() + floatArrayOf(0f, 0f, 0f, 1f, 0f)
