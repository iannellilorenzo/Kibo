package com.iannox.kibo.pictures

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Pictures joined in one: in a column, as wide as the widest, or side by side, as tall as the tallest. */
internal class PictureStrip(sizes: List<Size>, isDown: Boolean, seams: List<ScreenSeam?>) {
    data class Size(val width: Int, val height: Int)

    /** The rows [from] to [to] of a picture, and the place they go in, from its [left] and [top]. */
    data class Part(val from: Int, val to: Int, val left: Int, val top: Int, val right: Int, val bottom: Int)

    val parts: List<Part>
    val width: Int
    val height: Int

    init {
        val from = sizes.indices.map { if (it == 0) 0 else seams.getOrNull(it - 1)?.start ?: 0 }
        val to = sizes.indices.map { seams.getOrNull(it)?.end ?: sizes[it].height }
        // A seam high in a picture and the next one higher leave nothing of it.
        val rows = sizes.indices.map { (to[it] - from[it]).coerceAtLeast(0) }
        val across = if (isDown) sizes.maxOf { it.width } else rows.max()
        val lengths = sizes.indices.map { if (isDown) rows[it].toFloat() * across / sizes[it].width else sizes[it].width.toFloat() * across / rows[it].coerceAtLeast(1) }
        val scale = minOf(1f, sqrt(MAX_PIXELS / (lengths.sum() * across)))
        val thick = (across * scale).toInt()
        var at = 0f
        parts = sizes.indices.map {
            val start = (at * scale).roundToInt()
            at += lengths[it]
            val end = (at * scale).roundToInt()
            if (isDown) Part(from[it], from[it] + rows[it], 0, start, thick, end) else Part(from[it], from[it] + rows[it], start, 0, end, thick)
        }
        width = parts.maxOf { it.right }
        height = parts.maxOf { it.bottom }
    }

    /** Draws the picture at [index], which may be a smaller copy, of a strip [scale] times as large. */
    fun draw(canvas: Canvas, index: Int, picture: Bitmap, fullHeight: Int, scale: Float = 1f) {
        val part = parts[index]
        val shown = picture.height.toFloat() / fullHeight
        canvas.drawBitmap(
            picture,
            Rect(0, (part.from * shown).roundToInt(), picture.width, (part.to * shown).roundToInt()),
            Rect((part.left * scale).roundToInt(), (part.top * scale).roundToInt(), (part.right * scale).roundToInt(), (part.bottom * scale).roundToInt()),
            SMOOTH
        )
    }

    companion object {
        /** The most a canvas on the screen draws, for it to be retouched afterwards. */
        const val MAX_PIXELS = 24_000_000f
        private val SMOOTH = Paint(Paint.FILTER_BITMAP_FLAG)
    }
}
