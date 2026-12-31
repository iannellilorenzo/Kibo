package com.iannox.kibo.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.widget.SeekBar
import com.iannox.kibo.R
import kotlin.math.abs

/**
 * A thick bar that fills up to a handle, as those of the volume. Still a [SeekBar] for the touches, the arrow keys and the
 * screen readers: a finger that goes up or down scrolls the page, and takes hold of the bar only as it goes sideways.
 */
internal class VolumeBar(context: Context) : SeekBar(context), Styled {
    private var look = BoxLook.of(context)
    private val accent = context.uiColor(R.color.key_enter_bg)
    private val onAccent = context.uiColor(R.color.key_enter_text)
    private val track = context.uiColor(R.color.key_action_bg)
    private val box = context.roundedBox(track, RADIUS_DP, isSunken = true)
    private var fill = fillIn(look)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()

    /** The share that is filled, on its way to where it goes; below 0 until it is first drawn. */
    private var shown = -1f

    init {
        progressDrawable = null
        indeterminateDrawable = null
        thumb = null
        background = null
        setPadding(0, 0, 0, 0)
        // Touches would be mirrored where words go right to left, and not what is drawn.
        layoutDirection = LAYOUT_DIRECTION_LTR
    }

    // Little of the shadow: it would be most of what little there is of the bar when nearly empty.
    private fun fillIn(look: BoxLook) = (dp(context.cornersOf(RADIUS_DP)) - dp(FILL_INSET_DP)).toFloat().let { radius ->
        styledBox(look.copy(depthDp = minOf(look.depthDp, 2)), accent, radius, radius, context.uiColor(R.color.key_text), accent)
    }

    override fun follow(look: BoxLook) {
        this.look = look
        fill = fillIn(look)
        (box as? Styled)?.follow(look)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthMeasureSpec), dp(HEIGHT_DP))

    override fun onDraw(canvas: Canvas) {
        val wanted = if (max == 0) 0f else progress / max.toFloat()
        if (shown < 0 || !ValueAnimator.areAnimatorsEnabled() || abs(wanted - shown) * width < 1) shown = wanted
        else {
            shown += (wanted - shown) * EASE
            postInvalidateOnAnimation()
        }
        if (look.style == UiStyle.MATERIAL) drawParts(canvas) else drawFilledBox(canvas)
    }

    /** The two sides of the handle, apart from it. */
    private fun drawParts(canvas: Canvas) {
        val handle = dp(HANDLE_DP).toFloat()
        val gap = dp(GAP_DP).toFloat()
        val at = (width - handle) * shown
        val inset = dp(HANDLE_OUT_DP).toFloat()
        drawPart(canvas, 0f, at - gap, inset, accent, roundStart = true)
        drawPart(canvas, at + handle + gap, width.toFloat(), inset, track, roundStart = false)
        paint.color = accent
        canvas.drawRoundRect(at, 0f, at + handle, height.toFloat(), handle / 2, handle / 2, paint)
    }

    private fun drawPart(canvas: Canvas, left: Float, right: Float, inset: Float, color: Int, roundStart: Boolean) {
        if (right <= left) return
        // Near an end there is no room for the whole corner.
        val outer = minOf(dp(RADIUS_DP).toFloat(), right - left)
        val inner = minOf(dp(2).toFloat(), right - left)
        val start = if (roundStart) outer else inner
        val end = if (roundStart) inner else outer
        shape.rewind()
        shape.addRoundRect(
            left, inset, right, height - inset,
            floatArrayOf(start, start, end, end, end, end, start, start), Path.Direction.CW
        )
        paint.color = color
        canvas.drawPath(shape, paint)
    }

    /** One box with the color rising in it. */
    private fun drawFilledBox(canvas: Canvas) {
        val inset = dp(HANDLE_OUT_DP)
        box.setBounds(0, inset, width, height - inset)
        box.draw(canvas)
        val margin = dp(FILL_INSET_DP)
        // Only blocks keep room for their shadow, as much on both of these sides: a thick box is dug in the page here.
        val room = dp(look.depthRightDp)
        val right = width - margin - room
        val top = inset + margin
        val bottom = height - inset - margin - room
        // Never narrower than its handle, for an empty bar to have something to take hold of.
        val end = margin + dp(EMPTY_DP) + ((right - margin - dp(EMPTY_DP)) * shown).toInt()
        fill.setBounds(margin, top, end, bottom)
        fill.draw(canvas)
        paint.color = withAlpha(onAccent, 0xCC)
        val handle = dp(HANDLE_DP) / 2f
        val x = end - dp(EMPTY_DP) / 2f
        val half = (bottom - top) / 5f
        canvas.drawRoundRect(x - handle / 2, (top + bottom) / 2f - half, x + handle / 2, (top + bottom) / 2f + half, handle, handle, paint)
    }

    private fun dp(value: Int) = context.dp(value)

    private companion object {
        const val HEIGHT_DP = 48
        const val RADIUS_DP = 14
        const val HANDLE_DP = 4
        const val HANDLE_OUT_DP = 4
        const val GAP_DP = 5
        const val FILL_INSET_DP = 3
        const val EMPTY_DP = 20

        /** The part of the way left that each frame goes. */
        const val EASE = 0.35f
    }
}
