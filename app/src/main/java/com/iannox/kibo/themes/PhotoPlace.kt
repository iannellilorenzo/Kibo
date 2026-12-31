package com.iannox.kibo.themes

import kotlin.math.roundToInt

/** Which part of a photo fills the keyboard: how far it is from its left and its top to its other ends, and how much larger than it has to be. */
internal data class PhotoPlace(val x: Float = MIDDLE, val y: Float = MIDDLE, val zoom: Float = 1f) {
    /** What makes a photo of [wide] by [tall] fill [width] by [height]. */
    fun scale(wide: Int, tall: Int, width: Int, height: Int) = maxOf(width / wide.toFloat(), height / tall.toFloat()) * zoom

    /** Moved by [dx], [dy] and made [factor] times larger around [focusX], [focusY], where the fingers are. */
    fun moved(wide: Int, tall: Int, width: Int, height: Int, dx: Float, dy: Float, factor: Float = 1f, focusX: Float = 0f, focusY: Float = 0f): PhotoPlace {
        val changed = copy(zoom = (zoom * factor).coerceIn(1f, MAX_ZOOM))
        val before = scale(wide, tall, width, height)
        val after = changed.scale(wide, tall, width, height)
        fun along(at: Float, photo: Int, side: Int, by: Float, focus: Float): Float {
            val start = (side - photo * before) * at
            val room = side - photo * after
            // As long as the keyboard, it has nowhere to go.
            return if (room > -1) at else ((focus + (start - focus) * after / before + by) / room).coerceIn(0f, 1f)
        }
        return changed.copy(x = along(x, wide, width, dx, focusX), y = along(y, tall, height, dy, focusY))
    }

    /** For [read]. */
    fun write() = "$x:$y:$zoom"

    /** All there was once: one number for both sides, from 0 to 100. That of the longer side of most photos. */
    val percent get() = (y * 100).roundToInt()

    companion object {
        private const val MIDDLE = 0.5f
        private const val MAX_ZOOM = 5f

        /** As it was with one number alone. */
        fun at(percent: Int) = (percent.coerceIn(0, 100) / 100f).let { PhotoPlace(it, it) }

        /** Null for what is not a place. */
        fun of(x: Double, y: Double, zoom: Double): PhotoPlace? {
            if (!x.isFinite() || !y.isFinite() || !zoom.isFinite()) return null
            return PhotoPlace(x.toFloat().coerceIn(0f, 1f), y.toFloat().coerceIn(0f, 1f), zoom.toFloat().coerceIn(1f, MAX_ZOOM))
        }

        fun read(written: List<String>): PhotoPlace? =
            written.mapNotNull(String::toDoubleOrNull).takeIf { it.size == 3 }?.let { (x, y, zoom) -> of(x, y, zoom) }
    }
}
