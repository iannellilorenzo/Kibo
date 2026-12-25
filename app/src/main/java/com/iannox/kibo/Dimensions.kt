package com.iannox.kibo

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.widget.TextView

/** [value] dp in whole pixels. */
internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

internal fun View.dp(value: Int): Int = context.dp(value)

/** How far text follows the system's font size on the keyboard, whose rows and keys do not grow with it. */
private const val MAX_FONT_SCALE = 1.3f

/** Like textSize, up to what fits a bar or a key of a fixed size. */
internal fun TextView.setFittingTextSize(sp: Float) {
    val metrics = resources.displayMetrics
    val wanted = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)
    setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(wanted, sp * MAX_FONT_SCALE * metrics.density))
}
