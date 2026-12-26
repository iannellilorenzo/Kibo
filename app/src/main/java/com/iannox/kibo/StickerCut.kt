package com.iannox.kibo

import android.graphics.Path

/** The part of a picture a sticker keeps, in fractions of its sides, so that it holds for a copy of any size. */
internal sealed interface StickerCut {
    /** The square of a picture that fills the sticker: its centre and its side, in pixels. */
    data class Area(val centerX: Float, val centerY: Float, val side: Float)

    fun area(width: Int, height: Int): Area

    /** What is kept of a picture of that size, in its pixels. */
    fun path(width: Int, height: Int): Path

    data object Whole : StickerCut {
        override fun area(width: Int, height: Int) = Area(width / 2f, height / 2f, maxOf(width, height).toFloat())
        override fun path(width: Int, height: Int) = Path().apply { addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW) }
    }

    /** A square, or the circle inside it, [zoom] times smaller than the largest one, centred in [x] and [y]. */
    data class Frame(val round: Boolean, val x: Float = 0.5f, val y: Float = 0.5f, val zoom: Float = 1f) : StickerCut {
        override fun area(width: Int, height: Int): Area {
            val side = minOf(width, height) / zoom
            return Area(x * width, y * height, side)
        }

        override fun path(width: Int, height: Int): Path {
            val (centerX, centerY, side) = area(width, height)
            val half = side / 2
            return Path().apply {
                if (round) addCircle(centerX, centerY, half, Path.Direction.CW)
                else addRect(centerX - half, centerY - half, centerX + half, centerY + half, Path.Direction.CW)
            }
        }

        /** With the picture under it, of that size, dragged by [dx] and [dy] of the frame's side and grown [scale] times. */
        fun moved(dx: Float, dy: Float, scale: Float, width: Int, height: Int): Frame {
            val zoom = (zoom * scale).coerceIn(1f, MAX_ZOOM)
            val side = minOf(width, height) / zoom
            fun within(center: Float, drag: Float, length: Int): Float {
                val half = side / 2 / length
                // Rounded, half of the shorter side may be a little more than half.
                return (center - drag * side / length).coerceIn(minOf(half, 0.5f), maxOf(1 - half, 0.5f))
            }
            return copy(x = within(x, dx, width), y = within(y, dy, height), zoom = zoom)
        }
    }

    /** What a finger went around: the points it went through, and back to the first. */
    class Outline(private val xs: FloatArray, private val ys: FloatArray) : StickerCut {
        override fun area(width: Int, height: Int): Area {
            val left = xs.min() * width
            val right = xs.max() * width
            val top = ys.min() * height
            val bottom = ys.max() * height
            return Area((left + right) / 2, (top + bottom) / 2, maxOf(right - left, bottom - top))
        }

        override fun path(width: Int, height: Int) = Path().apply {
            val last = xs.lastIndex
            fun middle(of: FloatArray, i: Int) = (of[i] + of[if (i == last) 0 else i + 1]) / 2
            // Through the middle of each stretch, for a line without corners.
            moveTo(middle(xs, last) * width, middle(ys, last) * height)
            for (i in xs.indices) quadTo(xs[i] * width, ys[i] * height, middle(xs, i) * width, middle(ys, i) * height)
            close()
        }

        companion object {
            /** Null for a touch that went around nothing. */
            fun of(xs: FloatArray, ys: FloatArray): Outline? {
                if (xs.size < 3) return null
                fun inside(values: FloatArray) = FloatArray(values.size) { values[it].coerceIn(0f, 1f) }
                val keptX = inside(xs)
                val keptY = inside(ys)
                val isLine = keptX.max() - keptX.min() < SMALLEST || keptY.max() - keptY.min() < SMALLEST
                return if (isLine) null else Outline(keptX, keptY)
            }

            private const val SMALLEST = 0.05f
        }
    }

    companion object {
        private const val MAX_ZOOM = 5f
    }
}
