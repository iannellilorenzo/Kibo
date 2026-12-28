package com.iannox.kibo.keyboard

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.iannox.kibo.themes.ThemeLooks
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.ui.blend
import com.iannox.kibo.ui.withAlpha
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Starts over from the point [from], and stops short of the last one. Through the middle of each stretch: no
 * corners, however far apart a fast finger leaves the points.
 */
internal fun Path.curveThrough(xs: SampleBuffer, ys: SampleBuffer, from: Int = 0) {
    rewind()
    moveTo(xs[from], ys[from])
    for (i in from + 1 until xs.size - 1) quadTo(xs[i], ys[i], (xs[i] + xs[i + 1]) / 2, (ys[i] + ys[i + 1]) / 2)
}

/** Draws a [GlideTrail]. Allocates nothing: it runs at every move of a glide. */
internal class TrailPainter(private val density: Float) {
    var trail = GlideTrail(GlideTrails.TAPERED, GlideTrails.DEFAULT_COLOR)
        private set
    private var color = 0
    private var widthScale = 1f

    fun setLook(trail: GlideTrail, theme: ThemePick, accent: Int, widthPct: Int) {
        this.trail = trail
        color = if (theme.setsAccent) accent else trail.color
        widthScale = widthPct / 100f
    }

    private val line = Path()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hsv = floatArrayOf(0f, 0.85f, 1f)
    private val isRainbow get() = trail.color == ThemeLooks.RAINBOW
    private val rainbow by lazy(LazyThreadSafetyMode.NONE) { rainbow(white = 0f) }
    private val paleRainbow by lazy(LazyThreadSafetyMode.NONE) { rainbow(NEON_WHITE) }

    /** The colors of [colorAt], for a line to go through them without steps. */
    private fun rainbow(white: Float): LinearGradient {
        // Along the diagonal x + y grows by both.
        val end = RAINBOW_DP * density / 2
        val colors = IntArray(13) { blend(Color.HSVToColor(floatArrayOf(it * 30f % 360, hsv[1], hsv[2])), Color.WHITE, white) }
        return LinearGradient(0f, 0f, end, end, colors, null, Shader.TileMode.REPEAT)
    }

    /** Four points, one pixel from the middle. */
    private val star = Path().apply {
        moveTo(0f, -1f)
        for ((x, y) in listOf(1f to 0f, 0f to 1f, -1f to 0f, 0f to -1f)) quadTo(0f, 0f, x, y)
        close()
    }

    /** The points from [from] on, the last one under the finger. [strength] goes from 1 to 0 as the trail fades. */
    fun draw(canvas: Canvas, xs: SampleBuffer, ys: SampleBuffer, from: Int, strength: Float) {
        if (xs.size - from < 2) return
        when (trail.style) {
            GlideTrails.SMOOTH -> drawLine(canvas, xs, ys, from, SMOOTH_DP, 0.82f * strength, white = 0f)
            GlideTrails.NEON -> {
                drawLine(canvas, xs, ys, from, SMOOTH_DP * 3.6f, 0.2f * strength, white = 0f)
                drawLine(canvas, xs, ys, from, SMOOTH_DP * 2f, 0.45f * strength, white = 0f)
                drawLine(canvas, xs, ys, from, SMOOTH_DP * 0.8f, strength, NEON_WHITE)
            }
            GlideTrails.DOTS -> drawDots(canvas, xs, ys, from, strength)
            GlideTrails.SPARKS -> drawSparks(canvas, xs, ys, from, strength)
            else -> drawTapered(canvas, xs, ys, from, strength)
        }
    }

    private fun drawTapered(canvas: Canvas, xs: SampleBuffer, ys: SampleBuffer, from: Int, strength: Float) {
        val widest = 7 * density * (0.45f + 0.55f * strength) * widthScale
        val thinnest = density * widthScale
        val last = xs.size - 1
        linePaint.shader = if (isRainbow) rainbow else null
        for (i in from + 1..last) {
            val near = (i - from).toFloat() / (last - from)
            linePaint.color = withAlpha(color, alphaOf(strength * (0.14f + 0.69f * near * near)))
            linePaint.strokeWidth = thinnest + (widest - thinnest) * near
            canvas.drawLine(xs[i - 1], ys[i - 1], xs[i], ys[i], linePaint)
        }
    }

    /** Of one width, its color moved towards white by [white]. */
    private fun drawLine(canvas: Canvas, xs: SampleBuffer, ys: SampleBuffer, from: Int, widthDp: Float, opacity: Float, white: Float) {
        line.curveThrough(xs, ys, from)
        line.lineTo(xs[xs.size - 1], ys[ys.size - 1])
        linePaint.strokeWidth = widthDp * density * widthScale
        linePaint.shader = when {
            !isRainbow -> null
            white > 0 -> paleRainbow
            else -> rainbow
        }
        linePaint.color = withAlpha(if (isRainbow) Color.BLACK else blend(color, Color.WHITE, white), alphaOf(opacity))
        canvas.drawPath(line, linePaint)
    }

    private fun drawDots(canvas: Canvas, xs: SampleBuffer, ys: SampleBuffer, from: Int, strength: Float) =
        alongTrail(xs, ys, from, stepPx = (6 + 5 * widthScale) * density) { x, y, _, near ->
            dotPaint.color = colorAt(x, y, strength * (0.3f + 0.65f * near))
            canvas.drawCircle(x, y, (1.2f + 2.6f * near) * density * widthScale * (0.45f + 0.55f * strength), dotPaint)
        }

    /** Scattered around the path, and falling from it as the finger goes on. */
    private fun drawSparks(canvas: Canvas, xs: SampleBuffer, ys: SampleBuffer, from: Int, strength: Float) =
        alongTrail(xs, ys, from, stepPx = 5 * density) { x, y, n, near ->
            val old = 1 - near * strength
            val angle = 2 * PI.toFloat() * chance(n, 1)
            val away = (2 + 13 * chance(n, 2) * (0.3f + old)) * density * widthScale
            val size = (3.5f + 7 * chance(n, 3)) * density * widthScale * (1 - 0.5f * old)
            val twinkle = 0.65f + 0.35f * sin(n + 14 * old)
            canvas.save()
            canvas.translate(x + away * cos(angle), y + away * sin(angle) + 12 * density * old * old)
            canvas.scale(size, size)
            dotPaint.color = colorAt(x, y, strength * twinkle * (0.45f + 0.55f * near))
            canvas.drawPath(star, dotPaint)
            canvas.restore()
        }

    /**
     * Every [stepPx] of the path, how near to the finger from 0 to 1. Measured from its start, for each
     * to stay where it is as the finger goes on.
     */
    private inline fun alongTrail(xs: SampleBuffer, ys: SampleBuffer, from: Int, stepPx: Float, each: (x: Float, y: Float, n: Int, near: Float) -> Unit) {
        val last = xs.size - 1
        var walked = 0f
        var n = 0
        for (i in 1..last) {
            val dx = xs[i] - xs[i - 1]
            val dy = ys[i] - ys[i - 1]
            val length = hypot(dx, dy)
            while (n * stepPx < walked + length) {
                val part = (n * stepPx - walked) / length
                if (i > from) each(xs[i - 1] + dx * part, ys[i - 1] + dy * part, n, (i - 1 - from + part) / (last - from))
                n++
            }
            walked += length
        }
    }

    /** By place, so that each point keeps its color as the finger goes on. */
    private fun colorAt(x: Float, y: Float, opacity: Float): Int {
        if (!isRainbow) return withAlpha(color, alphaOf(opacity))
        hsv[0] = abs(x + y) / (RAINBOW_DP * density) * 360 % 360
        return Color.HSVToColor(alphaOf(opacity), hsv)
    }

    private fun alphaOf(opacity: Float) = (opacity * 255).toInt().coerceIn(0, 255)

    private companion object {
        const val SMOOTH_DP = 4.5f
        /** How white the middle of a neon tube is. */
        const val NEON_WHITE = 0.7f
        /** How far until a color comes back. */
        const val RAINBOW_DP = 260

        /** From 0 to 1, always the same for the same numbers: a spark must not jump at every frame. */
        fun chance(n: Int, of: Int): Float {
            val wild = sin(n * 12.9898f + of * 78.233f) * 43758.547f
            return wild - floor(wild)
        }
    }
}
