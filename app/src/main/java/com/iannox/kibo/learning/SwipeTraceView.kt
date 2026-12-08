package com.iannox.kibo.learning

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.uiColor
import java.util.Locale
import kotlin.math.abs

/**
 * A recorded swipe drawn over the keys it was drawn on, rebuilt from the key centres saved with
 * it. The letters of the word it was kept as are tinted, so a stray corner stands out.
 */
class SwipeTraceView(context: Context) : View(context) {

    private var sample: GlideSampleRecorder.Sample? = null
    private var keyW = 0.1f
    private var keyH = 0.25f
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
    private val path = Path()
    private val rect = RectF()

    fun show(sample: GlideSampleRecorder.Sample) {
        this.sample = sample
        val t = sample.trace
        // Coordinates are fractions of the keyboard, whose size was not saved: the gaps between
        // neighbouring key centres give the key size, and keys are about 1.4 times taller than wide.
        keyW = smallestGap(t.keyXs, t.keyYs, horizontal = true) ?: 0.1f
        keyH = smallestGap(t.keyXs, t.keyYs, horizontal = false) ?: 0.25f
        heightPerWidth = (1.4f * keyW / keyH).coerceIn(0.3f, 1.2f)
        requestLayout()
        invalidate()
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
        val h = height.toFloat()
        val gap = 2.5f * density
        val radius = 6 * density
        val wordLetters = s.word.lowercase(Locale.ROOT).toSet()
        for (i in t.keyChars.indices) {
            if (i >= t.keyXs.size || i >= t.keyYs.size) break
            val cx = t.keyXs[i] * w
            val cy = t.keyYs[i] * h
            rect.set(cx - keyW * w / 2 + gap, cy - keyH * h / 2 + gap, cx + keyW * w / 2 - gap, cy + keyH * h / 2 - gap)
            val c = t.keyChars[i]
            canvas.drawRoundRect(rect, radius, radius, if (c in wordLetters) wordKeyPaint else keyPaint)
            canvas.drawText(c.toString(), cx, cy - (labelPaint.ascent() + labelPaint.descent()) / 2, labelPaint)
        }
        path.reset()
        path.moveTo(t.xs[0] * w, t.ys[0] * h)
        for (i in 1 until t.xs.size) path.lineTo(t.xs[i] * w, t.ys[i] * h)
        canvas.drawPath(path, tracePaint)
        canvas.drawCircle(t.xs[0] * w, t.ys[0] * h, 5.5f * density, dotPaint)
        canvas.drawCircle(t.xs.last() * w, t.ys.last() * h, 6.5f * density, endPaint)
    }
}
