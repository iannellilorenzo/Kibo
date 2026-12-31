package com.iannox.kibo.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.CheckedTextView
import android.widget.CompoundButton
import android.widget.ListView
import com.iannox.kibo.R

/** Has the marks of a list in a dialog, one to pick or many, in the [style][UiStyle] of the screen. */
internal fun ListView.styleMarks() {
    val look = BoxLook.of(context)
    val color = context.uiColor(R.color.key_enter_bg)
    // The rows are made as they are scrolled to.
    setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
        override fun onChildViewAdded(parent: View, child: View) {
            if (child !is CheckedTextView) return
            val mark = StyledCheck(context, look, color, isOneOfMany = choiceMode == ListView.CHOICE_MODE_SINGLE)
            child.setCompoundDrawablesRelativeWithIntrinsicBounds(mark, null, null, null)
        }

        override fun onChildViewRemoved(parent: View, child: View) {}
    })
}

/** Has the box to tick in the [style][UiStyle] of the screen, and in [color] once it is ticked. */
internal fun CompoundButton.styleTick(color: Int = context.uiColor(R.color.key_enter_bg)) {
    val look = BoxLook.of(context)
    if (look.style == UiStyle.MATERIAL) buttonTintList = ColorStateList.valueOf(color)
    else buttonDrawable = StyledCheck(context, look, color)
}

private class StyledCheck(
    private val context: Context, private var look: BoxLook, color: Int, private val isOneOfMany: Boolean = false
) : Drawable(), Styled {
    private val radius = context.dp(context.cornersOf(if (isOneOfMany) BOX_DP / 2 else 6)).toFloat()
    private val ink = context.uiColor(R.color.key_text)
    // Darker than the boxes it is in, for an empty one to be seen where nothing outlines it.
    private val off = styledBox(look, blend(context.uiColor(R.color.key_action_bg), ink, 0.15f), radius, radius, ink, color)
    private val on = styledBox(look, color, radius, radius, ink, color)
    private val mark = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = inkOver(color)
        style = Paint.Style.STROKE
        strokeWidth = context.resources.displayMetrics.density * 2.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dot = Paint(paint).apply { strokeWidth = context.dp(10).toFloat() }
    private var isTicked = false

    override fun follow(look: BoxLook) {
        this.look = look
        for (box in listOf(off, on)) (box as? Styled)?.follow(look)
        invalidateSelf()
    }

    // As wide as Android's, for the label to start at the same place.
    override fun getIntrinsicWidth() = context.dp(SIZE_DP)
    override fun getIntrinsicHeight() = context.dp(SIZE_DP)

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val ticked = android.R.attr.state_checked in state
        if (ticked == isTicked) return false
        isTicked = ticked
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        val side = context.dp(BOX_DP)
        val left = bounds.centerX() - side / 2
        val top = bounds.centerY() - side / 2
        val box = if (isTicked) on else off
        box.setBounds(left, top, left + side, top + side)
        box.draw(canvas)
        if (!isTicked) return
        // Little of the shadow, as [StyledBox] does in what is this small.
        val width = side - context.dp(minOf(look.depthRightDp, 2))
        val height = side - context.dp(minOf(look.depthBottomDp, 2))
        if (isOneOfMany) return canvas.drawPoint(left + width / 2f, top + height / 2f, dot)
        mark.rewind()
        mark.moveTo(left + width * 0.27f, top + height * 0.52f)
        mark.lineTo(left + width * 0.44f, top + height * 0.69f)
        mark.lineTo(left + width * 0.74f, top + height * 0.33f)
        canvas.drawPath(mark, paint)
    }

    override fun setAlpha(alpha: Int) {
        off.alpha = alpha
        on.alpha = alpha
        paint.alpha = alpha
        dot.alpha = alpha
    }

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
        dot.colorFilter = filter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val SIZE_DP = 32
        const val BOX_DP = 22
    }
}
