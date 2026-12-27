package com.iannox.kibo

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.View
import kotlin.math.roundToInt

/** How the pictures of a [Collage] are put together. */
internal class StickerCollageSection(activity: Activity, draft: StickerDraft) : StickerSection(activity, draft) {
    private val cellRows = activity.column()
    private val grids = activity.column()

    init {
        val collage = draft.collage!!
        with(activity) {
            view.addView(cellRows)
            view.addView(rowTitle(getString(R.string.collage_grid)).below())
            view.addView(grids.below(8))
            view.addView(titledChoice(R.string.collage_format, R.string.collage_format_desc, choiceButtons(
                Collage.Format.entries.map { it to getString(it.label) }, collage.format, radiusDp = 20
            ) {
                change { copy(format = it) }
            }).below(6))
            fun percent(pct: Int) = getString(R.string.percent, pct)
            view.addView(slider(R.string.collage_gap, R.string.collage_gap_desc, HeldValue(0, 10, collage.gapPct) {
                change { copy(gapPct = it) }
            }, step = 1, display = ::percent).below())
            view.addView(slider(R.string.collage_edge, R.string.collage_edge_desc, HeldValue(0, 10, collage.edgePct) {
                change { copy(edgePct = it) }
            }, step = 1, display = ::percent).below())
            view.addView(slider(R.string.collage_round, R.string.collage_round_desc, HeldValue(0, 50, collage.roundPct) {
                change { copy(roundPct = it) }
            }, step = 5, display = ::percent).below())
            view.addView(colorOr(R.string.sticker_background_none, R.string.collage_color, collage.color, 0xFFFFFFFF.toInt()) {
                change { copy(color = it) }
            }.below())
        }
        showGrids()
        refresh()
    }

    private fun change(change: Collage.() -> Collage) {
        draft.collage = draft.collage?.change()
    }

    private fun showGrids() {
        val collage = draft.collage ?: return
        grids.removeAllViews()
        activity.evenRows(Collage.Grid.of(collage.cells.size).mapIndexed { i, grid ->
            val isPicked = grid == collage.grid
            activity.choiceButton("", isPicked) {
                change { copy(grid = grid) }
                showGrids()
            }.apply {
                contentDescription = activity.getString(R.string.collage_grid_number, i + 1)
                foreground = icon(grid, isPicked)
            }
        }, perRow = 4, heightDp = 52).forEach(grids::addView)
    }

    private fun icon(grid: Collage.Grid, isPicked: Boolean): BitmapDrawable = with(activity) {
        val side = dp(30)
        val icon = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(icon)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = uiColor(if (isPicked) R.color.key_enter_text else R.color.key_text) }
        val round = dp(2).toFloat()
        for (place in grid.places(side.toFloat(), side.toFloat(), edge = 0f, gap = round)) {
            canvas.drawRoundRect(place.left, place.top, place.left + place.width, place.top + place.height, round, round, paint)
        }
        BitmapDrawable(resources, icon).apply { gravity = Gravity.CENTER }
    }

    override fun refresh(): Unit = with(activity) {
        val cell = draft.collage?.cells?.getOrNull(draft.cell)
        cellRows.removeAllViews()
        val hint = when {
            draft.swapping -> R.string.collage_swap_hint
            cell != null -> R.string.collage_cell_hint
            else -> R.string.collage_hint
        }
        cellRows.addView(rowSubtitle(getString(hint), bottomDp = 8))
        if (cell == null) return
        val zoomPct = HeldValue(100, (Collage.MAX_ZOOM * 100).roundToInt(), (cell.zoom * 100).roundToInt()) {
            change { with(draft.cell) { copy(zoom = it / 100f) } }
        }
        cellRows.addView(slider(R.string.collage_zoom, R.string.collage_zoom_desc, zoomPct, step = 10, display = { getString(R.string.percent, it) }))
        val swap: View = choiceButton(getString(R.string.collage_swap), draft.swapping) {
            draft.swapping = !draft.swapping
            refresh()
        }
        cellRows.addView(evenRows(listOf(swap), perRow = 1).single().below(8))
    }
}
