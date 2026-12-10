package com.iannox.kibo

import android.content.Context

/** [value] dp in whole pixels. */
internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
