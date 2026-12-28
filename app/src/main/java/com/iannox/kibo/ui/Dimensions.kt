package com.iannox.kibo.ui

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.widget.TextView

/** [value] dp in whole pixels. */
internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

internal fun View.dp(value: Int): Int = context.dp(value)

/** How far text follows the system's font size on the keyboard, whose rows and keys do not grow with it. */
private const val MAX_FONT_SCALE = 1.3f

/** Whether text is so large that a button next to it would leave it a few letters a line. */
internal val Context.hasLargeFont: Boolean
    get() = resources.configuration.fontScale > MAX_FONT_SCALE

/** [sp] in pixels, up to what fits a bar or a key of a fixed size. */
internal fun Context.fittingTextPx(sp: Float): Float {
    val metrics = resources.displayMetrics
    val wanted = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)
    return minOf(wanted, sp * MAX_FONT_SCALE * metrics.density)
}

/** Like textSize, up to what [fittingTextPx] allows. */
internal fun TextView.setFittingTextSize(sp: Float) = setTextSize(TypedValue.COMPLEX_UNIT_PX, context.fittingTextPx(sp))

/** Shrinks a label too long for its place, in a longer language or a larger font. */
internal fun TextView.shrinkToFit(maxSp: Int = 13, lines: Int = 1) {
    maxLines = lines
    setAutoSizeTextTypeUniformWithConfiguration(5, maxSp, 1, TypedValue.COMPLEX_UNIT_SP)
}
