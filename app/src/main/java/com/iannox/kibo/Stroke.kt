package com.iannox.kibo

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import kotlin.math.hypot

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

    /** How much ink it takes; an eraser has none. */
    fun length(): Float {
        if (brush == Brush.ERASER) return 0f
        // A dot takes some too.
        var length = width
        for (i in 1 until xs.size) length += hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        return length
    }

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

    /** As it is drawn, from its start on. */
    private fun path(part: Float): Path {
        val whole = path()
        if (part >= 1) return whole
        val measure = PathMeasure(whole, false)
        return Path().also { measure.getSegment(0f, measure.length * part, it, true) }
    }

    /** Only the first [part] of it, up to 1. An eraser wipes all that is on [canvas], which has to be a layer of its own. */
    fun draw(canvas: Canvas, part: Float = 1f) {
        val path = path(part)
        if (brush == Brush.NEON) {
            paint.maskFilter = glow
            line(canvas, path, color, width * 1.5f)
            paint.maskFilter = null
        }
        line(canvas, path, if (brush == Brush.HIGHLIGHTER) withAlpha(color, 0x73) else color, width)
        if (brush == Brush.NEON) line(canvas, path, Color.WHITE, width * 0.45f)
    }

    /** What shows all around it, [border] wide, once it is drawn over this. */
    fun drawBorder(canvas: Canvas, color: Int, border: Float) = line(canvas, path(), color, width + 2 * border)

    private fun line(canvas: Canvas, path: Path, color: Int, width: Float) {
        paint.color = color
        paint.strokeWidth = width
        canvas.drawPath(path, paint)
    }
}

/**
 * How much of each is there once [traced] of all the ink is, both from 0 to 1. Erasers are there from the start: what
 * they took is not drawn to be taken away again.
 */
internal fun List<Stroke>.partsAt(traced: Float): List<Float> {
    val lengths = map(Stroke::length)
    var left = lengths.sum() * traced
    return lengths.map { length ->
        val part = if (length <= left) 1f else left / length
        left = maxOf(0f, left - length)
        part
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
