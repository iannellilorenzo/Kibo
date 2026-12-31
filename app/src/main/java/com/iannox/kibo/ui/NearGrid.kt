package com.iannox.kibo.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * [cells] that scroll, in rows [rowPx] high of [perRow] each, seen through [sightPx]. Only the rows near sight have
 * their views, made as they come near and given to [onGone] once far: with hundreds of pictures, few are looked at.
 * A [header] scrolls with them.
 */
@SuppressLint("ViewConstructor")
internal class NearGrid(
    context: Context,
    cells: List<() -> View>,
    private val perRow: Int,
    private val rowPx: Int,
    private val sightPx: Int,
    private val cellParams: () -> LinearLayout.LayoutParams,
    private val onGone: (View) -> Unit,
    private val header: View? = null
) : ScrollView(context) {
    private val cellsOfRows = cells.chunked(perRow)
    private val rows = cellsOfRows.map { context.row() }
    private var near = IntRange.EMPTY

    /** The rows, and what comes before and after them. */
    val body = context.column {
        header?.let(::addView)
        for (row in rows) addView(row, fullWidth(rowPx))
    }

    init {
        overScrollMode = OVER_SCROLL_NEVER
        addView(body)
        showNear()
    }

    override fun onScrollChanged(left: Int, top: Int, oldLeft: Int, oldTop: Int) {
        super.onScrollChanged(left, top, oldLeft, oldTop)
        showNear()
    }

    private fun showNear() {
        val before = near
        near = rowsNear(scrollY - (header?.height ?: 0), sightPx, rowPx, rows.size)
        for (index in before) if (index !in near) empty(rows[index])
        for (index in near) if (index !in before) fill(rows[index], cellsOfRows[index])
    }

    private fun fill(row: LinearLayout, cells: List<() -> View>) {
        for (make in cells) row.addView(make(), cellParams())
        repeat(perRow - cells.size) { row.addView(View(context), cellParams()) }
    }

    private fun empty(row: LinearLayout) {
        for (index in 0 until row.childCount) onGone(row.getChildAt(index))
        row.removeAllViews()
    }

    companion object {
        /** Those in sight, and as many again before and after them: scrolling should find them there. */
        fun rowsNear(scrollPx: Int, sightPx: Int, rowPx: Int, count: Int): IntRange {
            val first = (scrollPx - sightPx).coerceAtLeast(0) / rowPx
            val last = (scrollPx + 2 * sightPx) / rowPx
            return first..last.coerceAtMost(count - 1)
        }
    }
}
