package com.iannox.kibo.ui

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.widget.CompoundButton
import android.widget.Switch

/**
 * A Material 3 switch drawn by hand: the platform Switch makes itself twice as wide as its
 * thumb, which leaves no room for M3's small off thumb and larger on thumb in a 52x32dp track.
 */
class MaterialSwitch(
    context: Context,
    private val accent: Int,
    private val onAccent: Int,
    private val outline: Int,
    private val offTrack: Int
) : CompoundButton(context) {

    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()
    private val argb = ArgbEvaluator()
    // 0 off, 1 on; animated between the two.
    private var position = 0f
    private var animator: ValueAnimator? = null

    init {
        background = null
        buttonDrawable = null
        minWidth = 0
        minHeight = 0
    }

    override fun getAccessibilityClassName(): CharSequence = Switch::class.java.name

    override fun setChecked(checked: Boolean) {
        val changed = checked != isChecked
        super.setChecked(checked)
        val target = if (checked) 1f else 0f
        animator?.cancel()
        if (!changed || !isAttachedToWindow) {
            position = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(position, target).apply {
            duration = 160
            addUpdateListener {
                position = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(px(TRACK_W), px(TRACK_H))
    }

    override fun onDraw(canvas: Canvas) {
        val stroke = 2 * density
        val radius = height / 2f
        track.set(stroke / 2, stroke / 2, width - stroke / 2, height - stroke / 2)
        paint.style = Paint.Style.FILL
        paint.color = argb.evaluate(position, offTrack, accent) as Int
        canvas.drawRoundRect(track, radius, radius, paint)
        if (position < 1f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.color = outline
            paint.alpha = ((1f - position) * (outline ushr 24)).toInt()
            canvas.drawRoundRect(track, radius, radius, paint)
        }
        val thumbRadius = (OFF_THUMB + (ON_THUMB - OFF_THUMB) * position) * density / 2f
        val cx = radius + (width - 2 * radius) * position
        paint.style = Paint.Style.FILL
        paint.color = argb.evaluate(position, outline, onAccent) as Int
        canvas.drawCircle(cx, height / 2f, thumbRadius, paint)
    }

    private fun px(dp: Float) = (dp * density).toInt()

    private companion object {
        const val TRACK_W = 52f
        const val TRACK_H = 32f
        const val OFF_THUMB = 16f
        const val ON_THUMB = 24f
    }
}
