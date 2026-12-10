package com.iannox.kibo

import android.content.Context
import android.view.View

/** [value] dp in whole pixels. */
internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

internal fun View.dp(value: Int): Int = context.dp(value)
