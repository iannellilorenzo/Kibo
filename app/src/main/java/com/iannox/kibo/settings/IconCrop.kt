package com.iannox.kibo.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.json.JSONObject

/**
 * Where a picture of [width] by [height] goes in an icon, measured in sides of the square the icon is cut from: its middle
 * is [x], [y] away from the one of the square, and at a [zoom] of 1 it just fills it.
 */
internal data class IconCrop(val width: Int, val height: Int, val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    private val shortSide = min(width, height)

    /** What shows all of the picture, with some room for the corners a round icon cuts. */
    private val wholeZoom = shortSide.toFloat() / max(width, height) * WHOLE_SIZE

    /** The picture filling the icon, or all of it in sight. */
    fun filling() = copy(zoom = 1f, x = 0f, y = 0f)
    fun whole() = copy(zoom = wholeZoom, x = 0f, y = 0f)

    /** Moved by [dx], [dy] and made [factor] times larger around [focusX], [focusY], where the fingers are. */
    fun changed(dx: Float, dy: Float, factor: Float = 1f, focusX: Float = 0f, focusY: Float = 0f): IconCrop {
        val newZoom = (zoom * factor).coerceIn(min(MIN_ZOOM, wholeZoom), MAX_ZOOM)
        val grown = newZoom / zoom
        return copy(
            zoom = newZoom,
            x = kept(focusX + (x - focusX) * grown + dx, width * newZoom / shortSide),
            y = kept(focusY + (y - focusY) * grown + dy, height * newZoom / shortSide)
        )
    }

    /** A side longer than the icon never leaves part of it empty, a shorter one never goes out of it. */
    private fun kept(offset: Float, side: Float): Float {
        val room = abs(side - 1) / 2
        return offset.coerceIn(-room, room)
    }

    /** Draws [picture] around the middle of [canvas], for a square of [side] pixels. */
    fun draw(canvas: Canvas, picture: Bitmap, side: Float) {
        val scale = zoom * side / shortSide
        val matrix = Matrix().apply {
            setTranslate(-width / 2f, -height / 2f)
            postScale(scale, scale)
            postTranslate(canvas.width / 2f + x * side, canvas.height / 2f + y * side)
        }
        canvas.drawBitmap(picture, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    fun write(): JSONObject = JSONObject().put("zoom", zoom.toDouble()).put("x", x.toDouble()).put("y", y.toDouble())

    companion object {
        /** What [write] made, for a picture of [width] by [height]; null for what does not make sense. */
        fun read(json: JSONObject, width: Int, height: Int): IconCrop? {
            fun number(key: String) = json.optDouble(key).toFloat().takeIf(Float::isFinite)
            val zoom = number("zoom")?.takeIf { it > 0 } ?: return null
            // Changed by nothing, it stays within its limits.
            return IconCrop(width, height, zoom, number("x") ?: return null, number("y") ?: return null).changed(0f, 0f)
        }

        private const val WHOLE_SIZE = 0.75f
        private const val MIN_ZOOM = 0.4f
        private const val MAX_ZOOM = 8f
    }
}
