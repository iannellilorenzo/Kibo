package com.iannox.kibo

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode

/** What a finger draws with. */
internal enum class Brush(val label: Int) {
    PEN(R.string.brush_pen),
    HIGHLIGHTER(R.string.brush_highlighter),
    DASHED(R.string.brush_dashed),
    NEON(R.string.brush_neon),
    ERASER(R.string.brush_eraser)
}

/** A line a finger drew, in the units of its sheet. */
internal class Stroke(val color: Int, val width: Float, val brush: Brush = Brush.PEN) {
    val xs = SampleBuffer(64)
    val ys = SampleBuffer(64)
    private val path by lazy(LazyThreadSafetyMode.NONE) { Path() }
    private var drawn = 0
    private val paint by lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            if (brush == Brush.DASHED) pathEffect = DashPathEffect(floatArrayOf(width * 1.2f, width * 2.2f), 0f)
            if (brush == Brush.ERASER) xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
    }
    private val glow by lazy(LazyThreadSafetyMode.NONE) { BlurMaskFilter(width * 0.7f, BlurMaskFilter.Blur.NORMAL) }

    /** How far from the line its ink goes. */
    val reach get() = if (brush == Brush.NEON) width * 1.5f else width / 2

    fun add(x: Float, y: Float) {
        xs.add(x)
        ys.add(y)
    }

    /** The same one, for another thread to draw: a finger may go on with this one meanwhile. */
    fun copy() = Stroke(color, width, brush).also { for (i in 0 until xs.size) it.add(xs[i], ys[i]) }

    private fun path(): Path {
        if (drawn == xs.size) return path
        drawn = xs.size
        val last = xs.size - 1
        path.curveThrough(xs, ys)
        // A tap is a dot, but a line that goes nowhere may not be drawn.
        path.lineTo(xs[last] + 0.01f, ys[last])
        return path
    }

    /** An eraser wipes all that is on [canvas], which has to be a layer of its own. */
    fun draw(canvas: Canvas) {
        if (brush == Brush.NEON) {
            paint.maskFilter = glow
            line(canvas, color, width * 1.5f)
            paint.maskFilter = null
        }
        line(canvas, if (brush == Brush.HIGHLIGHTER) withAlpha(color, 0x73) else color, width)
        if (brush == Brush.NEON) line(canvas, Color.WHITE, width * 0.45f)
    }

    /** What shows all around it, [border] wide, once it is drawn over this. */
    fun drawBorder(canvas: Canvas, color: Int, border: Float) = line(canvas, color, width + 2 * border)

    private fun line(canvas: Canvas, color: Int, width: Float) {
        paint.color = color
        paint.strokeWidth = width
        canvas.drawPath(path(), paint)
    }
}

/** What holds all of their ink, with a [border] around it; null without any. */
internal fun List<Stroke>.area(border: Float = 0f): StickerCut.Area? {
    var left = Float.MAX_VALUE
    var top = Float.MAX_VALUE
    var right = -Float.MAX_VALUE
    var bottom = -Float.MAX_VALUE
    for (stroke in this) {
        if (stroke.brush == Brush.ERASER) continue
        val around = stroke.reach + border
        for (i in 0 until stroke.xs.size) {
            left = minOf(left, stroke.xs[i] - around)
            right = maxOf(right, stroke.xs[i] + around)
            top = minOf(top, stroke.ys[i] - around)
            bottom = maxOf(bottom, stroke.ys[i] + around)
        }
    }
    return if (left > right) null else StickerCut.Area((left + right) / 2, (top + bottom) / 2, right - left, bottom - top)
}
