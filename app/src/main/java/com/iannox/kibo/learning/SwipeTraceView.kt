package com.iannox.kibo.learning

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.ui.errorColor
import com.iannox.kibo.ui.uiColor
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * A recorded swipe drawn over the keys it was drawn on, rebuilt from the key centres saved with
 * it. The letters of the word it was kept as are tinted, so a stray corner stands out.
 */
class SwipeTraceView(context: Context) : View(context) {

    private var sample: GlideSampleRecorder.Sample? = null
    // Keys of the word Kibo read instead, in order, to draw the path that word would take.
    private var misreadKeys = IntArray(0)
    private var keyW = 0.1f
    private var keyH = 0.25f
    // The band of the keyboard drawn, as fractions of its height: the keys and the swipe, not the
    // suggestion bar above them.
    private var bandTop = 0f
    private var span = 1f
    private var heightPerWidth = 0.6f

    private val density = resources.displayMetrics.density
    private val accent = context.uiColor(R.color.key_enter_bg)
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.uiColor(R.color.key_bg) }
    private val wordKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (accent and 0x00FFFFFF) or (0x55 shl 24) }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.uiColor(R.color.key_text)
        textAlign = Paint.Align.CENTER
        textSize = 13 * density
    }
    private val tracePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val endPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val misreadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.errorColor()
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        pathEffect = DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f)
    }
    private val misreadDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.errorColor() }
    private val path = Path()
    private val rect = RectF()

    /** [readAs] is the word Kibo read the swipe as, when that is not its word. */
    fun show(sample: GlideSampleRecorder.Sample, readAs: String? = null) {
        this.sample = sample
        val t = sample.trace
        misreadKeys = keysOf(readAs.orEmpty(), t)
        // The gaps between neighbouring key centres give the key size.
        keyW = smallestGap(t.keyXs, t.keyYs, horizontal = true) ?: 0.1f
        keyH = smallestGap(t.keyXs, t.keyYs, horizontal = false) ?: 0.25f
        // Swipes recorded before 0.29.2 lack the keyboard's proportions: keys are about 1.4 times
        // taller than wide.
        val aspect = t.aspect.takeIf { it > 0f } ?: (1.4f * keyW / keyH)
        val keysTop = (t.keyYs.minOrNull() ?: 0f) - keyH / 2
        val keysBottom = (t.keyYs.maxOrNull() ?: 1f) + keyH / 2
        bandTop = minOf(keysTop, t.ys.min()).coerceIn(0f, 1f)
        span = (maxOf(keysBottom, t.ys.max()).coerceIn(0f, 1f) - bandTop).coerceAtLeast(0.05f)
        heightPerWidth = (aspect * span).coerceIn(0.2f, 1.2f)
        requestLayout()
        invalidate()
    }

    // Accented letters sit on their base letter's key; a letter typed twice is one stop.
    private fun keysOf(word: String, t: GlideSampleRecorder.Trace): IntArray {
        val keys = ArrayList<Int>()
        for (c in Normalizer.normalize(word.lowercase(Locale.ROOT), Normalizer.Form.NFD)) {
            val k = t.keyChars.indexOf(c)
            if (k in 0 until minOf(t.keyXs.size, t.keyYs.size) && keys.lastOrNull() != k) keys += k
        }
        return keys.toIntArray()
    }

    private fun smallestGap(xs: FloatArray, ys: FloatArray, horizontal: Boolean): Float? {
        var best = Float.MAX_VALUE
        for (i in xs.indices) for (j in xs.indices) {
            if (i == j) continue
            val along = if (horizontal) xs[j] - xs[i] else ys[j] - ys[i]
            val across = if (horizontal) abs(ys[j] - ys[i]) else abs(xs[j] - xs[i])
            if (along > 0.01f && across < along * 0.6f && along < best) best = along
        }
        return best.takeIf { it < Float.MAX_VALUE }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * heightPerWidth).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val s = sample ?: return
        val t = s.trace
        val w = width.toFloat()
        val h = height / span
        fun py(y: Float) = (y - bandTop) * h
        val gap = 2.5f * density
        val radius = 6 * density
        val wordLetters = s.word.lowercase(Locale.ROOT).toSet()
        for (i in 0 until minOf(t.keyChars.length, t.keyXs.size, t.keyYs.size)) {
            val cx = t.keyXs[i] * w
            val cy = py(t.keyYs[i])
            rect.set(cx - keyW * w / 2 + gap, cy - keyH * h / 2 + gap, cx + keyW * w / 2 - gap, cy + keyH * h / 2 - gap)
            val c = t.keyChars[i]
            canvas.drawRoundRect(rect, radius, radius, if (c in wordLetters) wordKeyPaint else keyPaint)
            canvas.drawText(c.toString(), cx, cy - (labelPaint.ascent() + labelPaint.descent()) / 2, labelPaint)
        }
        if (misreadKeys.isNotEmpty()) {
            path.reset()
            for ((n, k) in misreadKeys.withIndex()) {
                val x = t.keyXs[k] * w
                val y = py(t.keyYs[k])
                if (n == 0) path.moveTo(x, y) else path.lineTo(x, y)
                canvas.drawCircle(x, y, 3.5f * density, misreadDot)
            }
            canvas.drawPath(path, misreadPaint)
        }
        path.reset()
        path.moveTo(t.xs[0] * w, py(t.ys[0]))
        for (i in 1 until t.xs.size) path.lineTo(t.xs[i] * w, py(t.ys[i]))
        canvas.drawPath(path, tracePaint)
        canvas.drawCircle(t.xs[0] * w, py(t.ys[0]), 5.5f * density, dotPaint)
        canvas.drawCircle(t.xs.last() * w, py(t.ys.last()), 6.5f * density, endPaint)
    }
}
