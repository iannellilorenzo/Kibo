package com.iannox.kibo.ui

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.widget.CompoundButton
import android.widget.Switch
import com.iannox.kibo.R

/**
 * A Material 3 switch drawn by hand: the platform Switch makes itself twice as wide as its
 * thumb, which leaves no room for M3's small off thumb and larger on thumb in a 52x32dp track.
 * In the other [styles][UiStyle] it is a box that slides in another.
 */
class MaterialSwitch(
    context: Context,
    private val accent: Int,
    private val onAccent: Int,
    private val outline: Int,
    private val offTrack: Int
) : CompoundButton(context), Styled {

    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()
    private val argb = ArgbEvaluator()
    // 0 off, 1 on; animated between the two.
    private var position = 0f
    private var animator: ValueAnimator? = null

    private var boxes = boxesIn(BoxLook.of(context))

    init {
        background = null
        buttonDrawable = null
        minWidth = 0
        minHeight = 0
    }

    // Little of the shadow: most of what is this small would be its own.
    private fun boxesIn(look: BoxLook) = if (look.style == UiStyle.MATERIAL) null else Boxes(look.copy(depthDp = minOf(look.depthDp, 2)))

    override fun follow(look: BoxLook) {
        boxes = boxesIn(look)
        invalidate()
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
        boxes?.let { return it.draw(canvas) }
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

    private inner class Boxes(private val look: BoxLook) {
        private val ink = context.uiColor(R.color.key_text)
        private val radius = context.dp(look.style.radiusOnScreen(16)).toFloat()
        // The buttons of blocks are of a bright color, in which it would look switched on.
        private val offColor = context.uiColor(if (look.style == UiStyle.BLOCKS) R.color.key_bg else R.color.key_action_bg)
        private val offTrack = box(look.surface(offColor), isSunken = true)
        private val onTrack = box(accent, isSunken = true)
        private val offThumb = box(blend(context.uiColor(R.color.key_bg), ink, 0.55f))
        private val onThumb = box(onAccent)

        private fun box(fill: Int, isSunken: Boolean = false) = styledBox(look, fill, radius, radius, ink, accent, isSunken = isSunken)

        fun draw(canvas: Canvas) {
            drawBoth(canvas, offTrack, onTrack, 0, 0, width, height)
            val isGlass = look.style == UiStyle.GLASS
            val margin = context.dp(if (isGlass) 3 else 5)
            // Only the track of blocks has a shadow, as much on both sides: a thick one is dug in the page.
            val room = context.dp(look.depthRightDp)
            val right = width - room
            val side = height - room - 2 * margin
            // A drop of glass is wider than it is tall.
            val wide = if (isGlass) side * 5 / 4 else side
            val left = margin + ((right - 2 * margin - wide) * position).toInt()
            drawBoth(canvas, offThumb, onThumb, left, margin, left + wide, margin + side)
        }

        private fun drawBoth(canvas: Canvas, off: Drawable, on: Drawable, left: Int, top: Int, right: Int, bottom: Int) {
            for ((drawable, share) in listOf(off to 1 - position, on to position)) {
                if (share == 0f) continue
                drawable.alpha = (share * 255).toInt()
                drawable.setBounds(left, top, right, bottom)
                drawable.draw(canvas)
            }
        }
    }

    private fun px(dp: Float) = (dp * density).toInt()

    private companion object {
        const val TRACK_W = 52f
        const val TRACK_H = 32f
        const val OFF_THUMB = 16f
        const val ON_THUMB = 24f
    }
}
