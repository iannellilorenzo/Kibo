package com.iannox.kibo.stickers.design

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.SampleBuffer
import com.iannox.kibo.keyboard.curveThrough
import com.iannox.kibo.ui.withAlpha
import kotlin.math.ceil
import kotlin.math.hypot

/** What a finger draws with. */
internal enum class Brush(val label: Int) {
    PEN(R.string.brush_pen),
    HIGHLIGHTER(R.string.brush_highlighter),
    DASHED(R.string.brush_dashed),
    NEON(R.string.brush_neon),
    ERASER(R.string.brush_eraser),
    /** In all of its [Hues], one after the other. */
    RAINBOW(R.string.brush_rainbow),
    /** An emoji again and again. */
    STAMP(R.string.brush_stamp);

    /** Whether there is something along the line, closer or further apart. */
    val hasGap get() = this == DASHED || this == RAINBOW || this == STAMP
    val hasColor get() = this != ERASER && this != RAINBOW && this != STAMP
}

/** A line a finger drew, in the units of its sheet. */
internal class Stroke(val color: Int, val width: Float, val brush: Brush = Brush.PEN, val tip: Tip = Tip()) {
    /** What only some brushes have: [gapPct] is how far apart what is along the line is, next to the usual. */
    data class Tip(val gapPct: Int = 100, val hues: Hues = Hues.RAINBOW, val emoji: String = USUAL_EMOJI)

    val xs = SampleBuffer(64)
    val ys = SampleBuffer(64)
    private val path by lazy(LazyThreadSafetyMode.NONE) { Path() }
    private var drawn = 0
    private val paint by lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            if (brush == Brush.DASHED) pathEffect = DashPathEffect(floatArrayOf(width * 1.2f, width * (1 + 1.2f * tip.gapPct / 100)), 0f)
            if (brush == Brush.ERASER) xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
    }
    private val glow by lazy(LazyThreadSafetyMode.NONE) { BlurMaskFilter(width * 0.7f, BlurMaskFilter.Blur.NORMAL) }

    /** How far from the line its ink goes. */
    val reach get() = when (brush) {
        Brush.NEON -> width * 1.5f
        // The corners of the widest emoji included.
        Brush.STAMP -> stampSize * 0.65f
        else -> width / 2
    }

    private val stampSize get() = width * STAMP_WIDTHS
    /** Points along [path], [step] apart: where each is, across and then down. */
    private var marks = FloatArray(0)
    private var step = 0f
    private var marked = 0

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
    fun copy() = Stroke(color, width, brush, tip).also { for (i in 0 until xs.size) it.add(xs[i], ys[i]) }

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

    private fun marks(): FloatArray {
        val path = path()
        if (marked == xs.size) return marks
        marked = xs.size
        val measure = PathMeasure(path, false)
        // Colors change so little at a time that they look like shades.
        val wanted = if (brush == Brush.STAMP) stampSize * 1.15f * tip.gapPct / 100 else width / 6
        // Someone else's drawing may be of a line without end.
        step = maxOf(wanted, measure.length / MAX_MARKS)
        val at = FloatArray(2)
        // A color goes up to the end of the line, but no emoji is drawn halfway.
        val count = (measure.length / step).let { if (brush == Brush.STAMP) it.toInt() else ceil(it).toInt() } + 1
        marks = FloatArray(count * 2)
        for (i in 0 until count) {
            measure.getPosTan(minOf(i * step, measure.length), at, null)
            at.copyInto(marks, i * 2)
        }
        return marks
    }

    private fun drawStamps(canvas: Canvas, part: Float) {
        val marks = marks()
        val stamp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            textSize = stampSize
            textAlign = Paint.Align.CENTER
        }
        val below = -(stamp.ascent() + stamp.descent()) / 2
        for (i in 0 until ceil(marks.size / 2 * part).toInt()) canvas.drawText(tip.emoji, marks[i * 2], marks[i * 2 + 1] + below, stamp)
    }

    private fun drawRainbow(canvas: Canvas, part: Float) {
        val marks = marks()
        paint.strokeWidth = width
        val turn = width * RAINBOW_WIDTHS * tip.gapPct / 100
        for (i in 0 until ceil((marks.size / 2 - 1) * part).toInt()) {
            paint.color = tip.hues.at(i * step / turn)
            canvas.drawLine(marks[i * 2], marks[i * 2 + 1], marks[i * 2 + 2], marks[i * 2 + 3], paint)
        }
    }

    /** Only the first [part] of it, up to 1. An eraser wipes all that is on [canvas], which has to be a layer of its own. */
    fun draw(canvas: Canvas, part: Float = 1f) {
        if (brush == Brush.STAMP) return drawStamps(canvas, part)
        if (brush == Brush.RAINBOW) return drawRainbow(canvas, part)
        val path = path(part)
        if (brush == Brush.NEON) {
            paint.maskFilter = glow
            line(canvas, path, color, width * 1.5f)
            paint.maskFilter = null
        }
        line(canvas, path, if (brush == Brush.HIGHLIGHTER) withAlpha(color, 0x73) else color, width)
        if (brush == Brush.NEON) line(canvas, path, Color.WHITE, width * 0.45f)
    }

    /** Only the way it goes, as [paint] has it. */
    fun drawWith(canvas: Canvas, paint: Paint) = canvas.drawPath(path(), paint)

    /** What shows all around it, [border] wide, once it is drawn over this. */
    fun drawBorder(canvas: Canvas, color: Int, border: Float) = line(canvas, path(), color, width + 2 * border)

    private fun line(canvas: Canvas, path: Path, color: Int, width: Float) {
        paint.color = color
        paint.strokeWidth = width
        canvas.drawPath(path, paint)
    }

    companion object {
        val GAPS_PCT = 40..300
        const val USUAL_EMOJI = "❤️"
        /** Of the longest emoji, made of others joined into one. */
        const val MAX_EMOJI_LENGTH = 40
        /** How large an emoji is, in widths of the line. */
        private const val STAMP_WIDTHS = 4
        /** In how many it goes through all of its colors. */
        private const val RAINBOW_WIDTHS = 14
        private const val MAX_MARKS = 2_000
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
