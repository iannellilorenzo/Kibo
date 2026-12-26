package com.iannox.kibo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path

/** What a finger draws, a stroke at a time, in the pixels of its sheet. */
internal class Drawing {
    private class Stroke(val color: Int, val width: Float) {
        val xs = SampleBuffer(64)
        val ys = SampleBuffer(64)
        private val path by lazy(LazyThreadSafetyMode.NONE) { Path() }
        private var drawn = 0

        fun path(): Path {
            if (drawn == xs.size) return path
            drawn = xs.size
            val last = xs.size - 1
            path.rewind()
            path.moveTo(xs[0], ys[0])
            // Through the middle of each stretch, for a line without corners.
            for (i in 1 until last) path.quadTo(xs[i], ys[i], (xs[i] + xs[i + 1]) / 2, (ys[i] + ys[i + 1]) / 2)
            // A tap is a dot, but a line that goes nowhere may not be drawn.
            path.lineTo(xs[last] + 0.01f, ys[last])
            return path
        }
    }

    private val strokes = ArrayList<Stroke>()
    val isEmpty get() = strokes.isEmpty()

    fun start(x: Float, y: Float, color: Int, width: Float) {
        strokes += Stroke(color, width)
        lineTo(x, y)
    }

    fun lineTo(x: Float, y: Float) {
        val stroke = strokes.lastOrNull() ?: return
        stroke.xs.add(x)
        stroke.ys.add(y)
    }

    fun undo() {
        strokes.removeLastOrNull()
    }

    fun clear() = strokes.clear()

    /** The square all of it fits in, with a [border] around the ink. */
    fun area(border: Float): StickerCut.Area {
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (stroke in strokes) {
            val around = stroke.width / 2 + border
            for (i in 0 until stroke.xs.size) {
                left = minOf(left, stroke.xs[i] - around)
                right = maxOf(right, stroke.xs[i] + around)
                top = minOf(top, stroke.ys[i] - around)
                bottom = maxOf(bottom, stroke.ys[i] + around)
            }
        }
        return StickerCut.Area((left + right) / 2, (top + bottom) / 2, maxOf(right - left, bottom - top))
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** With white all around the ink, [border] wide. */
    fun draw(canvas: Canvas, border: Float) {
        if (border > 0) for (stroke in strokes) draw(canvas, stroke, Color.WHITE, stroke.width + 2 * border)
        for (stroke in strokes) draw(canvas, stroke, stroke.color, stroke.width)
    }

    private fun draw(canvas: Canvas, stroke: Stroke, color: Int, width: Float) {
        paint.color = color
        paint.strokeWidth = width
        canvas.drawPath(stroke.path(), paint)
    }

    /** All of it, as large as fits in [side] pixels. */
    fun toBitmap(side: Int, border: Float): Bitmap {
        val area = area(border)
        val scale = side / area.side
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { bitmap ->
            draw(Canvas(bitmap).apply {
                translate(side / 2f, side / 2f)
                scale(scale, scale)
                translate(-area.centerX, -area.centerY)
            }, border)
        }
    }
}
