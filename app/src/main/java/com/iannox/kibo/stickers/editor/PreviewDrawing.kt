package com.iannox.kibo.stickers.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerMask
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.uiColor

/** Draws the sticker being made, and over it what tells which part of it the fingers change. */
internal class PreviewDrawing(
    private val context: Context,
    private val draft: StickerDraft,
    private val place: StickerPlace,
    private val bender: TextBender
) {
    private val card = context.roundedBox(context.uiColor(R.color.key_action_bg), 12)
    private val way = Path()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = context.dp(3).toFloat()
        color = context.uiColor(R.color.key_enter_bg)
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.uiColor(R.color.key_enter_text) }
    private val dots = DashPathEffect(floatArrayOf(1f, context.dp(8).toFloat()), 0f)

    /** [canvas] is that of the whole view, [outline] what a finger drew so far and [rubbed] where one rubs. */
    fun draw(canvas: Canvas, picture: Bitmap, moment: StickerLayer.Moment?, outline: Path, rubbed: Pair<Float, Float>?) {
        canvas.translate(place.left, place.top)
        card.setBounds(0, 0, place.width.toInt(), place.height.toInt())
        card.draw(canvas)
        canvas.clipRect(0f, 0f, place.width, place.height)
        if (draft.rubbing) {
            drawRubbed(canvas, picture)
            rubbed?.let { (x, y) -> drawRubber(canvas, picture, x, y) }
            return
        }
        draft.shown.draw(canvas, place.width, place.height, picture, moment)
        if (draft.drawing) return canvas.drawPath(outline, linePaint)
        if (draft.arranging) return drawCell(canvas, picture)
        val picked = draft.design.layers.getOrNull(draft.picked)
        if (picked != null && !draft.inking) drawPicked(canvas, picked, moment)
    }

    /** With what was taken away still there to be found. */
    private fun drawRubbed(canvas: Canvas, picture: Bitmap) {
        val design = draft.shown
        canvas.saveLayerAlpha(null, 60)
        design.copy(mask = StickerMask()).draw(canvas, place.width, place.height, picture)
        canvas.restore()
        design.draw(canvas, place.width, place.height, picture)
    }

    /** What the finger at [x] and [y] takes away, and a glass over what is under it. */
    private fun drawRubber(canvas: Canvas, picture: Bitmap, x: Float, y: Float) {
        val reach = context.dp(MakerSettings.RUB_WIDTH_DP.get(context)) / 2f
        val lineWidth = linePaint.strokeWidth
        linePaint.strokeWidth = context.dp(1).toFloat()
        canvas.drawCircle(x, y, reach, linePaint)
        if (MakerSettings.RUB_GLASS.get(context)) {
            val radius = minOf(context.dp(56).toFloat(), place.width / 4, place.height / 4)
            val edge = radius + context.dp(6)
            // In the corner the finger is not in.
            val glassX = if (x < place.width / 2 && y < place.height / 2) place.width - edge else edge
            canvas.save()
            canvas.clipPath(Path().apply { addCircle(glassX, edge, radius, Path.Direction.CW) })
            canvas.drawColor(context.uiColor(R.color.key_action_bg))
            canvas.translate(glassX, edge)
            canvas.scale(GLASS, GLASS)
            canvas.translate(-x, -y)
            drawRubbed(canvas, picture)
            linePaint.strokeWidth /= GLASS
            canvas.drawCircle(x, y, reach, linePaint)
            canvas.restore()
            linePaint.strokeWidth = lineWidth
            canvas.drawCircle(glassX, edge, radius, linePaint)
        }
        linePaint.strokeWidth = lineWidth
    }

    /** A line around the picture of a collage being changed. */
    private fun drawCell(canvas: Canvas, picture: Bitmap) {
        val cell = draft.collage?.places?.getOrNull(draft.cell) ?: return
        val scale = draft.shown.scale(place.width, place.height, picture)
        val left = place.width / 2 + (cell.left - picture.width / 2) * scale
        val top = place.height / 2 + (cell.top - picture.height / 2) * scale
        canvas.drawRect(left, top, left + cell.width * scale, top + cell.height * scale, linePaint)
    }

    private fun drawPicked(canvas: Canvas, layer: StickerLayer, moment: StickerLayer.Moment?) {
        if (moment != null && layer.travel != null) {
            drawTravel(canvas, layer)
        } else {
            if (moment != null && layer.timing.shownAt(moment) == 0f) drawFaint(canvas, layer)
            layer.drawFrame(canvas, place.width, place.height, linePaint)
        }
        val (x, y) = bender.handleOf(layer) ?: return
        val radius = context.dp(9).toFloat()
        canvas.drawCircle(x, y, radius, handlePaint)
        canvas.drawCircle(x, y, radius, linePaint)
    }

    /** Where it is not at the moment, for a finger to find it. */
    private fun drawFaint(canvas: Canvas, layer: StickerLayer) {
        canvas.saveLayerAlpha(null, 70)
        layer.draw(canvas, place.width, place.height)
        canvas.restore()
    }

    /** The way [layer] goes, and both its ends: a finger moves the one with the frame. */
    private fun drawTravel(canvas: Canvas, layer: StickerLayer) {
        way.rewind()
        for (i in 0..WAY_POINTS) {
            val (x, y) = layer.centerAt(place.width, place.height, i / WAY_POINTS.toFloat())
            if (i == 0) way.moveTo(x, y) else way.lineTo(x, y)
        }
        linePaint.pathEffect = dots
        canvas.drawPath(way, linePaint)
        linePaint.pathEffect = null
        val (startX, startY) = layer.center(place.width, place.height)
        val (endX, endY) = layer.arrival(place.width, place.height)
        for (arrival in listOf(false, true)) {
            canvas.save()
            if (arrival) canvas.translate(endX - startX, endY - startY)
            drawFaint(canvas, layer)
            if (arrival == draft.arriving) layer.drawFrame(canvas, place.width, place.height, linePaint)
            canvas.restore()
        }
    }

    private companion object {
        const val WAY_POINTS = 120

        /** How many times larger what is under the finger is seen. */
        const val GLASS = 2.5f
    }
}
