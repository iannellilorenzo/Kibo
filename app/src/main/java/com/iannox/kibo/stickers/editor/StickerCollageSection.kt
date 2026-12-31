package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.ui.HeldValue
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.slider
import com.iannox.kibo.ui.titledChoice
import com.iannox.kibo.ui.toggleRow
import com.iannox.kibo.ui.uiColor
import kotlin.math.roundToInt

/** How the pictures of a [Collage] are put together. */
internal class StickerCollageSection(
    activity: Activity,
    draft: StickerDraft,
    /** Asks for another part of the video that is the picture of that number. */
    private val askPart: (cell: Int) -> Unit
) : StickerSection(activity, draft) {
    /** How long all the scenes last. */
    private val total = activity.rowSubtitle("")
    private val cellRows = activity.column()
    private val grids = activity.column()

    init {
        val collage = draft.collage!!
        fun percent(pct: Int) = activity.getString(R.string.percent, pct)
        with(activity) {
            view.addView(cellRows)
            if (!collage.inTurn) {
                view.addView(rowTitle(getString(R.string.collage_grid)).below())
                view.addView(grids.below(8))
            }
            view.addView(titledChoice(R.string.collage_format, R.string.collage_format_desc, choiceButtons(
                Collage.Format.entries.map { it to getString(it.label) }, collage.format, radiusDp = 20
            ) {
                change { copy(format = it) }
            }).below(if (collage.inTurn) 16 else 6))
            if (!collage.inTurn) view.addView(slider(R.string.collage_gap, R.string.collage_gap_desc, HeldValue(0, 10, collage.gapPct) {
                change { copy(gapPct = it) }
            }, step = 1, display = ::percent).below())
            view.addView(slider(R.string.collage_edge, R.string.collage_edge_desc, HeldValue(0, 10, collage.edgePct) {
                change { copy(edgePct = it) }
            }, step = 1, display = ::percent).below())
            val round = slider(R.string.collage_round, R.string.collage_round_desc, HeldValue(0, 50, collage.roundPct) {
                change { copy(roundPct = it) }
            }, step = 5, display = ::percent).below()
            round.isVisible = collage.hasCorners
            // The slider makes the corners round, as much as it takes.
            val shapes = StickerShape.entries.filter { it != StickerShape.BY_HAND && it != StickerShape.ROUNDED }
            view.addView(titledChoice(R.string.collage_shape, R.string.collage_shape_desc, choiceButtons(
                shapes.map { it.frame to getString(it.label) }, collage.shape, radiusDp = 20
            ) {
                change { copy(shape = it) }
                round.isVisible = draft.collage?.hasCorners == true
            }).below())
            view.addView(round)
            view.addView(border(R.string.collage_border, R.string.collage_border_desc, collage.borderPct, collage.borderColor) { pct, color ->
                change { copy(borderPct = pct, borderColor = color) }
            }.below())
            view.addView(colorOr(R.string.sticker_background_none, R.string.collage_color, collage.color, 0xFFFFFFFF.toInt()) {
                change { copy(color = it) }
            }.below())
        }
        if (!collage.inTurn) showGrids()
        refresh()
    }

    private fun changeCell(change: Collage.Cell.() -> Collage.Cell) = change { with(draft.cell, change) }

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
        val collage = draft.collage ?: return
        val cell = collage.cells.getOrNull(draft.cell)
        cellRows.removeAllViews()
        if (collage.inTurn) addScenes(collage)
        val hint = when {
            draft.swapping -> R.string.collage_swap_hint
            cell != null -> R.string.collage_cell_hint
            collage.inTurn -> R.string.scenes_hint
            collage.cells.any { it.source != null } -> R.string.collage_hint_video
            else -> R.string.collage_hint
        }
        cellRows.addView(rowSubtitle(getString(hint), bottomDp = 8))
        if (cell == null) return
        val zoomPct = HeldValue(100, (Collage.MAX_ZOOM * 100).roundToInt(), (cell.zoom * 100).roundToInt()) {
            changeCell { copy(zoom = it / 100f) }
        }
        cellRows.addView(slider(R.string.collage_zoom, R.string.collage_zoom_desc, zoomPct, step = 10, display = { getString(R.string.percent, it) }))
        if (collage.inTurn) addTiming(cell, collage.longestMs(draft.cell))
        if (cell.sound != null && draft.added == null) {
            val heard = materialSwitch(cell.isHeard) { on ->
                // All of it may have been silent.
                if (on) draft.clip = draft.clip.copy(withSound = true)
                if (collage.inTurn) changeCell { copy(isHeard = on) } else change { hearing(if (on) draft.cell else -1) }
            }
            cellRows.addView(toggleRow(R.string.collage_heard, if (collage.inTurn) R.string.scene_heard_desc else R.string.collage_heard_desc, heard).below())
        }
        val order = if (collage.inTurn) listOf(moveButton(R.string.scene_earlier, -1), moveButton(R.string.scene_later, 1)) else listOf(
            choiceButton(getString(R.string.collage_swap), draft.swapping) {
                draft.swapping = !draft.swapping
                refresh()
            }
        )
        val part: View? = if (cell.source == null) null else choiceButton(getString(R.string.collage_part), picked = false) { askPart(draft.cell) }
        val buttons = listOfNotNull(part) + order
        cellRows.addView(evenRows(buttons, perRow = buttons.size).single().below())
    }

    /** A button for each, to change it: a finger only finds the one on show. */
    private fun addScenes(collage: Collage) = with(activity) {
        evenRows(collage.cells.indices.map { i ->
            choiceButton("${i + 1}", i == draft.cell) {
                draft.cell = if (i == draft.cell) -1 else i
                refresh()
            }.apply { contentDescription = getString(R.string.scene_number, i + 1) }
        }, perRow = 5).forEach(cellRows::addView)
        showTotal(collage)
        cellRows.addView(total)
    }

    private fun showTotal(collage: Collage) {
        total.text = activity.getString(R.string.scenes_last, collage.durationMs / 1000f)
    }

    private fun addTiming(cell: Collage.Cell, longestMs: Int) = with(activity) {
        fun seconds(ms: Int) = getString(R.string.seconds, ms / 1000f)
        cellRows.addView(slider(R.string.scene_length, R.string.scene_length_desc, HeldValue(Collage.MIN_SCENE_MS, longestMs, cell.lastsMs) {
            changeCell { copy(lastsMs = it) }
            showTotal(draft.collage!!)
        }, step = 100, display = ::seconds).below())
        cellRows.addView(titledChoice(
            R.string.passage, if (draft.cell == draft.collage?.cells?.lastIndex) R.string.passage_last_desc else R.string.passage_desc,
            choiceButtons(Collage.Passage.entries.map { it to getString(it.label) }, cell.passage, radiusDp = 20) {
                changeCell { copy(passage = it) }
                refresh()
            }
        ).below())
        if (cell.passage != Collage.Passage.CUT) {
            val lengths = Collage.PASSAGES_MS
            cellRows.addView(slider(R.string.passage_length, R.string.passage_length_desc, HeldValue(lengths.first, lengths.last, cell.passageMs) {
                changeCell { copy(passageMs = it) }
            }, step = 100, display = ::seconds).below())
        }
        cellRows.addView(evenRows(listOf(choiceButton(getString(R.string.passage_all), picked = false) {
            // The way back to the first one is another matter.
            change {
                val picked = cells[draft.cell]
                copy(cells = cells.mapIndexed { i, one ->
                    if (i == cells.lastIndex) one else one.copy(passage = picked.passage, passageMs = picked.passageMs)
                })
            }
            refresh()
        }), perRow = 1).single().below())
    }

    /** With the one [by] places after it. */
    private fun moveButton(name: Int, by: Int): View = activity.choiceButton(activity.getString(name), picked = false) {
        val from = draft.cell
        val to = from + by
        if (to in draft.collage!!.cells.indices) {
            change { swapped(from, to) }
            draft.cell = to
            refresh()
        }
    }
}
