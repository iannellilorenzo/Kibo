package com.iannox.kibo.stickers.editor

import android.graphics.Bitmap
import android.graphics.Path
import android.view.MotionEvent
import com.iannox.kibo.keyboard.SampleBuffer
import com.iannox.kibo.stickers.design.StickerCut

/** A finger draws around what to keep. */
internal class OutlineGesture(private val draft: StickerDraft, private val place: StickerPlace) {
    /** What was drawn so far. */
    val line = Path()
    private val xs = SampleBuffer(256)
    private val ys = SampleBuffer(256)

    /** True once it went around something. */
    fun onTouch(event: MotionEvent, picture: Bitmap): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                clear()
                add(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> {
                for (h in 0 until event.historySize) add(event.getHistoricalX(h), event.getHistoricalY(h))
                add(event.x, event.y)
            }
            // With another finger still down, the line would jump to it.
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (event.actionIndex == 0) {
                val outline = outline(picture)
                clear()
                if (outline == null) return false
                draft.design = draft.design.copy(cut = outline)
                draft.drawing = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> clear()
        }
        return false
    }

    private fun clear() {
        xs.clear()
        ys.clear()
        line.rewind()
    }

    private fun add(viewX: Float, viewY: Float) {
        val x = place.x(viewX)
        val y = place.y(viewY)
        if (xs.size == 0) line.moveTo(x, y) else line.lineTo(x, y)
        xs.add(x)
        ys.add(y)
    }

    private fun outline(picture: Bitmap): StickerCut.Outline? {
        val shown = draft.shown
        val scale = shown.scale(place.width, place.height, picture)
        val wide = shown.turn.width(picture.width, picture.height) * scale
        val tall = shown.turn.height(picture.width, picture.height) * scale
        return StickerCut.Outline.of(
            FloatArray(xs.size) { (xs[it] - place.width / 2) / wide + 0.5f },
            FloatArray(ys.size) { (ys[it] - place.height / 2) / tall + 0.5f }
        )
    }
}
