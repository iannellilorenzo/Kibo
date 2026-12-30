package com.iannox.kibo.keyboard

import kotlin.math.ceil
import kotlin.math.min

/** How the keyboard fills a window of [widthDp] by [heightDp], without ever taking most of it. */
internal class KeyboardSizes(val widthDp: Float, private val heightDp: Float, splitAllowed: Boolean) {
    private val isLandscape = widthDp > heightDp

    /** Whether the keys part under the two thumbs. */
    val isSplit = splitAllowed && isLandscape && widthDp >= 560f

    /** The weight of the space between the halves, 0 for a keyboard in one piece. */
    val splitGap = if (isSplit) ((widthDp - 480f) / 140f).coerceIn(1.3f, 3.2f) else 0f

    val toolbarRowDp = if (isLandscape) 30 else 34

    /** The rows [acrossDp] wide it takes to show all of [tools] at once. */
    fun toolbarRows(tools: Int, acrossDp: Float = widthDp): Int {
        val slotDp = if (acrossDp < 360f) 40f else 44f
        val perRow = ((acrossDp - 8f) / slotDp).toInt().coerceAtLeast(4)
        return ceil(tools.toDouble() / perRow).toInt().coerceAtLeast(1)
    }

    /**
     * The height of an unscaled row of keys: [wantedDp], or less where rows scaled by [rowScales]
     * below [toolbarRows] rows of tools would take too much of the window. On its side that has no room
     * to spare: the row of words, [wordsDp] high, is counted too, or the field written in would be covered.
     */
    fun keyHeightDp(wantedDp: Int, rowScales: FloatArray, toolbarRows: Int, wordsDp: Int = 0): Int {
        val maxRatio = if (isLandscape) 0.58f else 0.52f
        val availableDp = (heightDp * maxRatio - toolbarRows * toolbarRowDp - if (isLandscape) wordsDp else 0).coerceAtLeast(124f)
        val safeDp = (availableDp / rowScales.sum().coerceAtLeast(1f)).toInt().coerceAtLeast(31)
        val desiredDp = if (isLandscape) (wantedDp * 0.85f).toInt().coerceAtLeast(34) else wantedDp
        return min(desiredDp, safeDp)
    }
}
