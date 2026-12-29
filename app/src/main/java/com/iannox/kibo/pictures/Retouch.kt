package com.iannox.kibo.pictures

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.Stroke
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.opaque
import com.iannox.kibo.ui.readableOn
import kotlin.math.abs
import kotlin.math.hypot

/** What the user does to a copied picture before sending it. Everything is in the pixels of the picture, [width] by [height]. */
internal data class Retouch(
    val width: Int,
    val height: Int,
    val crop: Crop = Crop(0f, 0f, width.toFloat(), height.toFloat()),
    val marks: List<Mark> = emptyList()
) {
    enum class Tool(val label: Int) {
        CROP(R.string.retouch_crop),
        COVER(R.string.retouch_cover),
        ARROW(R.string.retouch_arrow),
        PEN(R.string.brush_pen),
        HIGHLIGHTER(R.string.brush_highlighter),
        WORDS(R.string.retouch_words)
    }

    /** The part that stays. */
    data class Crop(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width get() = right - left
        val height get() = bottom - top

        /** The sides a finger is on, [reach] away at most; all of them from inside, and null from outside. */
        fun gripAt(x: Float, y: Float, reach: Float): Grip? {
            if (x < left - reach || x > right + reach || y < top - reach || y > bottom + reach) return null
            // On a narrow one the nearer side is meant.
            val onLeft = abs(x - left) <= reach && abs(x - left) <= abs(x - right)
            val onTop = abs(y - top) <= reach && abs(y - top) <= abs(y - bottom)
            val grip = Grip(onLeft, onTop, !onLeft && abs(x - right) <= reach, !onTop && abs(y - bottom) <= reach)
            return if (grip == Grip(false, false, false, false)) Grip(true, true, true, true) else grip
        }

        /** Inside a picture [width] by [height], and never too small to be seen. */
        fun dragged(grip: Grip, dx: Float, dy: Float, width: Int, height: Int): Crop {
            if (grip.isWhole) {
                val x = dx.coerceIn(-left, width - right)
                val y = dy.coerceIn(-top, height - bottom)
                return Crop(left + x, top + y, right + x, bottom + y)
            }
            val least = minOf(MIN_SIDE, this.width, this.height)
            return Crop(
                if (grip.left) (left + dx).coerceIn(0f, right - least) else left,
                if (grip.top) (top + dy).coerceIn(0f, bottom - least) else top,
                if (grip.right) (right + dx).coerceIn(left + least, width.toFloat()) else right,
                if (grip.bottom) (bottom + dy).coerceIn(top + least, height.toFloat()) else bottom
            )
        }
    }

    data class Grip(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean) {
        val isWhole get() = left && top && right && bottom
    }

    /** What it was made in, one thing after the other, for each to be undone. */
    fun past(): List<Retouch> {
        val blank = Retouch(width, height)
        return (listOf(blank) + List(marks.size + 1) { copy(marks = marks.take(it)) }).distinct() - this
    }

    sealed interface Mark {
        fun draw(canvas: Canvas)
    }

    class Line(val stroke: Stroke) : Mark {
        override fun draw(canvas: Canvas) = stroke.draw(canvas)
    }

    /** Solid: what is blurred or made of large squares can be read again with some patience. */
    data class Cover(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val color: Int) : Mark {
        override fun draw(canvas: Canvas) =
            canvas.drawRect(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2), Paint().apply { color = opaque(this@Cover.color) })
    }

    data class Arrow(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val color: Int, val width: Float) : Mark {
        override fun draw(canvas: Canvas) {
            val length = hypot(x2 - x1, y2 - y1)
            if (length < 1) return
            val head = minOf(width * 4.5f, length * 0.6f)
            val alongX = (x2 - x1) / length
            val alongY = (y2 - y1) / length
            val neckX = x2 - alongX * head
            val neckY = y2 - alongY * head
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = this@Arrow.color
                strokeWidth = this@Arrow.width
                strokeCap = Paint.Cap.ROUND
            }
            // A little into the head, or a thin gap would show between the two.
            canvas.drawLine(x1, y1, neckX + alongX * head * 0.1f, neckY + alongY * head * 0.1f, paint)
            canvas.drawPath(Path().apply {
                moveTo(x2, y2)
                lineTo(neckX - alongY * head * 0.45f, neckY + alongX * head * 0.45f)
                lineTo(neckX + alongY * head * 0.45f, neckY - alongX * head * 0.45f)
                close()
            }, paint)
        }
    }

    /** Centered on [x] and [y]. */
    data class Words(val text: String, val x: Float, val y: Float, val size: Float, val color: Int) : Mark {
        private val lines get() = text.lines()

        override fun draw(canvas: Canvas) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size
                textAlign = Paint.Align.CENTER
                typeface = MEDIUM_FONT
                strokeJoin = Paint.Join.ROUND
                strokeWidth = size * 0.16f
            }
            // It has to be read on anything.
            for ((ink, style) in listOf(readableOn(opaque(color)) to Paint.Style.STROKE, color to Paint.Style.FILL)) {
                paint.color = ink
                paint.style = style
                for ((i, line) in lines.withIndex()) {
                    val middle = y + (i - (lines.size - 1) / 2f) * size * LINE
                    canvas.drawText(line, x, middle - (paint.ascent() + paint.descent()) / 2, paint)
                }
            }
        }

        fun isUnder(x: Float, y: Float, reach: Float): Boolean {
            val paint = Paint().apply {
                textSize = size
                typeface = MEDIUM_FONT
            }
            return abs(x - this.x) <= lines.maxOf(paint::measureText) / 2 + reach && abs(y - this.y) <= lines.size * size * LINE / 2 + reach
        }
    }

    /** What the sizes are for: the same on a small picture and on a large one, once they are shown. */
    private val unit get() = minOf(width, height) / 1080f

    fun lineWidth(tool: Tool, size: Int) = unit * SIZES[size] * if (tool == Tool.HIGHLIGHTER) 4 else 1

    fun wordsSize(size: Int) = unit * (30 + SIZES[size] * 4)

    /** With nothing left of what is cropped or covered. */
    fun toBitmap(picture: Bitmap): Bitmap {
        val left = crop.left.toInt()
        val top = crop.top.toInt()
        val made = Bitmap.createBitmap(
            (crop.right.toInt() - left).coerceAtLeast(1), (crop.bottom.toInt() - top).coerceAtLeast(1), Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(made)
        canvas.translate(-left.toFloat(), -top.toFloat())
        canvas.drawBitmap(picture, 0f, 0f, null)
        for (mark in marks) mark.draw(canvas)
        return made
    }

    companion object {
        /** How wide a line is, on a screen 1080 pixels wide. */
        val SIZES = listOf(7, 14, 26)
        private const val MIN_SIDE = 40f
        private const val LINE = 1.2f
    }
}
