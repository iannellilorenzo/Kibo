package com.iannox.kibo.stickers.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.view.MotionEvent
import com.iannox.kibo.stickers.design.Brush
import com.iannox.kibo.stickers.design.Hues
import com.iannox.kibo.stickers.design.StickerDrawing
import com.iannox.kibo.stickers.design.StickerMask
import com.iannox.kibo.stickers.design.Stroke
import com.iannox.kibo.ui.dp

/** A finger draws on the layer picked, or takes away parts of the picture. */
internal class InkGesture(
    private val context: Context,
    private val draft: StickerDraft,
    private val place: StickerPlace,
    private val onSettled: () -> Unit
) {
    /** What the finger is drawing; null once it is lifted. */
    private var stroke: Stroke? = null
    private var finger = -1

    /** The layer it draws on. */
    private var layer = -1

    /** What it draws on, until all the fingers are lifted. */
    private var sheet: StickerDrawing.Sheet? = null

    /** From the view to the units of a [StickerMask], while a finger rubs. */
    private var rubSheet: Matrix? = null

    /** Where the finger that rubs is on the sticker; null while none does. */
    var rubbed: Pair<Float, Float>? = null
        private set

    val isUnderWay get() = sheet != null || rubSheet != null

    fun onTouch(event: MotionEvent, picture: Bitmap) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (draft.rubbing) startRub(event, picture) else startStroke(event)
            MotionEvent.ACTION_MOVE -> {
                if (!draft.inking && !draft.rubbing) end()
                val i = event.findPointerIndex(finger)
                if (i == -1) return
                for (h in 0 until event.historySize) add(event.getHistoricalX(i, h), event.getHistoricalY(i, h))
                add(event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == finger) end()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                end()
                sheet = null
            }
        }
    }

    private fun startStroke(event: MotionEvent) {
        val picked = draft.design.layers.getOrNull(draft.picked) ?: return
        val drawing = picked.content as? StickerDrawing ?: return
        layer = draft.picked
        val sheet = StickerDrawing.Sheet(picked, place.width, place.height)
        this.sheet = sheet
        val width = context.dp(MakerSettings.INK_WIDTH_DP.get(context)) / sheet.scale
        val tip = Stroke.Tip(MakerSettings.INK_GAP_PCT.get(context), Hues.entries[MakerSettings.INK_HUES.get(context)], MakerSettings.getInkEmoji(context))
        val started = Stroke(MakerSettings.INK_COLOR.get(context), width, Brush.entries[MakerSettings.INK_BRUSH.get(context)], tip)
        start(started, event)
        draft.changeLayer(layer) { copy(content = drawing.copy(strokes = drawing.strokes + started)) }
    }

    private fun startRub(event: MotionEvent, picture: Bitmap) {
        val units = 1000f / maxOf(picture.width, picture.height)
        val sheet = Matrix()
        if (!draft.shown.placement(place.width, place.height, picture).invert(sheet)) return
        sheet.preTranslate(-place.left, -place.top)
        sheet.postScale(units, units)
        rubSheet = sheet
        val started = Stroke(0, sheet.mapRadius(context.dp(MakerSettings.RUB_WIDTH_DP.get(context)).toFloat()))
        start(started, event)
        val rub = StickerMask.Rub(started, draft.restoring, MakerSettings.RUB_SOFT_PCT.get(context))
        draft.design = draft.design.run { copy(mask = mask + rub) }
    }

    private fun start(started: Stroke, event: MotionEvent) {
        // The palm, or another finger, leaves no line.
        finger = event.getPointerId(0)
        stroke = started
        add(event.x, event.y)
    }

    private fun add(viewX: Float, viewY: Float) {
        val stroke = stroke ?: return
        val x = place.x(viewX)
        val y = place.y(viewY)
        val rubSheet = rubSheet
        if (rubSheet == null) {
            sheet?.add(stroke, x, y)
            return
        }
        rubbed = x to y
        val point = floatArrayOf(viewX, viewY).also(rubSheet::mapPoints)
        stroke.add(point[0], point[1])
    }

    private fun end() {
        val ended = stroke ?: return
        stroke = null
        if (rubSheet != null) {
            rubSheet = null
            rubbed = null
        } else {
            draft.changeLayer(layer) {
                // Another finger may have undone it, or changed the layers, before this one was lifted.
                val strokes = (content as? StickerDrawing)?.strokes.orEmpty()
                if (ended in strokes) StickerDrawing.Sheet(this, place.width, place.height).holding(strokes) else this
            }
        }
        onSettled()
    }
}
