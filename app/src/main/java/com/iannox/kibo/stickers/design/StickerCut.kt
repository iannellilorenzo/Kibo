package com.iannox.kibo.stickers.design

import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The part of a picture a sticker keeps, in fractions of its sides, so that it holds for a copy of any size. */
internal sealed interface StickerCut {
    /** The part of a picture that fills the sticker: its centre and its sides, in pixels. */
    data class Area(val centerX: Float, val centerY: Float, val width: Float, val height: Float)

    fun area(width: Int, height: Int): Area

    /** The same part, once the picture is turned by a quarter clockwise. */
    fun rotated(): StickerCut

    /** The same part of the picture seen in a mirror. */
    fun flipped(): StickerCut

    /** The same part in another shape; the largest one, if it had none. */
    fun shaped(shape: FrameShape) = if (this is Frame) copy(shape = shape) else Frame(shape)

    /** What is kept of a picture of that size, in its pixels. */
    fun path(width: Int, height: Int): Path

    data object Whole : StickerCut {
        override fun rotated() = this
        override fun flipped() = this
        override fun area(width: Int, height: Int) = Area(width / 2f, height / 2f, width.toFloat(), height.toFloat())
        override fun path(width: Int, height: Int) = Path().apply { addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW) }
    }

    enum class FrameShape { SQUARE, ROUNDED, ROUND, HEART, STAR }

    /** A square, or the [shape] inside it, [zoom] times smaller than the largest one, centred in [x] and [y]. */
    data class Frame(val shape: FrameShape, val x: Float = 0.5f, val y: Float = 0.5f, val zoom: Float = 1f) : StickerCut {
        override fun rotated() = copy(x = 1 - y, y = x)
        override fun flipped() = copy(x = 1 - x)

        override fun area(width: Int, height: Int): Area {
            val side = minOf(width, height) / zoom
            // Rounded, half of the shorter side may be a little more than half.
            fun within(center: Float, length: Int) = center.coerceIn(minOf(side / 2 / length, 0.5f), maxOf(1 - side / 2 / length, 0.5f)) * length
            return Area(within(x, width), within(y, height), side, side)
        }

        /** Where it is between the edges of a picture of that size, across and down: from 0 to 1. */
        fun place(width: Int, height: Int): Pair<Float, Float> {
            val area = area(width, height)
            fun along(center: Float, side: Float, length: Int) = if (length - side < 1) 0.5f else (center - side / 2) / (length - side)
            return along(area.centerX, area.width, width) to along(area.centerY, area.height, height)
        }

        fun placed(across: Float, down: Float, width: Int, height: Int): Frame {
            val side = area(width, height).width
            return copy(x = (side / 2 + (width - side) * across) / width, y = (side / 2 + (height - side) * down) / height)
        }

        fun zoomed(zoom: Float) = copy(zoom = zoom.coerceIn(1f, MAX_ZOOM))

        override fun path(width: Int, height: Int): Path {
            val (centerX, centerY, side) = area(width, height)
            val half = side / 2
            return Path().apply {
                when (shape) {
                    FrameShape.SQUARE -> addRect(centerX - half, centerY - half, centerX + half, centerY + half, Path.Direction.CW)
                    FrameShape.ROUNDED ->
                        addRoundRect(centerX - half, centerY - half, centerX + half, centerY + half, half * 0.4f, half * 0.4f, Path.Direction.CW)
                    FrameShape.ROUND -> addCircle(centerX, centerY, half, Path.Direction.CW)
                    FrameShape.HEART -> addHeart(centerX, centerY, half)
                    FrameShape.STAR -> addStar(centerX, centerY, half)
                }
            }
        }

        private fun Path.addHeart(centerX: Float, centerY: Float, half: Float) {
            fun x(of: Float) = centerX + of * half
            fun y(of: Float) = centerY + of * half
            moveTo(x(0f), y(0.95f))
            cubicTo(x(-0.55f), y(0.5f), x(-1f), y(0.12f), x(-1f), y(-0.38f))
            cubicTo(x(-1f), y(-1.05f), x(-0.22f), y(-1.1f), x(0f), y(-0.52f))
            cubicTo(x(0.22f), y(-1.1f), x(1f), y(-1.05f), x(1f), y(-0.38f))
            cubicTo(x(1f), y(0.12f), x(0.55f), y(0.5f), x(0f), y(0.95f))
            close()
        }

        private fun Path.addStar(centerX: Float, centerY: Float, half: Float) {
            for (i in 0 until 10) {
                val angle = PI.toFloat() * i / 5
                val reach = half * (if (i % 2 == 0) 1f else 0.52f)
                // A little lower: its points reach further up than down.
                val x = centerX + reach * sin(angle)
                val y = centerY + half * 0.06f - reach * cos(angle)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }

        /** With the picture under it, of that size, dragged by [dx] and [dy] of the frame's side and grown [scale] times. */
        fun moved(dx: Float, dy: Float, scale: Float, width: Int, height: Int): Frame {
            val zoomed = zoomed(zoom * scale)
            val (centerX, centerY, side) = zoomed.area(width, height)
            // Where it is seen, not to drag for nothing what was already against an edge.
            val (movedX, movedY) = zoomed.copy(x = (centerX - dx * side) / width, y = (centerY - dy * side) / height).area(width, height)
            return zoomed.copy(x = movedX / width, y = movedY / height)
        }
    }

    /** What a finger went around: the points it went through, and back to the first. */
    class Outline(val xs: FloatArray, val ys: FloatArray) : StickerCut {
        override fun rotated() = Outline(mirrored(ys), xs)
        override fun flipped() = Outline(mirrored(xs), ys)
        private fun mirrored(values: FloatArray) = FloatArray(values.size) { 1 - values[it] }

        override fun area(width: Int, height: Int): Area {
            val left = xs.min() * width
            val right = xs.max() * width
            val top = ys.min() * height
            val bottom = ys.max() * height
            return Area((left + right) / 2, (top + bottom) / 2, right - left, bottom - top)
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
        const val MAX_ZOOM = 5f
    }
}
