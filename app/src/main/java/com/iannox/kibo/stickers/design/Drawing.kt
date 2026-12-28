package com.iannox.kibo.stickers.design

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color

/** What a finger draws, a [Stroke] at a time, in the pixels of its sheet. */
internal class Drawing {
    private val strokes = ArrayList<Stroke>()
    val isEmpty get() = strokes.isEmpty()

    fun start(x: Float, y: Float, color: Int, width: Float) {
        strokes += Stroke(color, width)
        lineTo(x, y)
    }

    fun lineTo(x: Float, y: Float) {
        strokes.lastOrNull()?.add(x, y)
    }

    fun undo() {
        strokes.removeLastOrNull()
    }

    fun clear() = strokes.clear()

    /** The square all of it fits in, with a [border] around the ink. */
    fun area(border: Float): StickerCut.Area {
        val area = strokes.area(border) ?: return StickerCut.Area(0f, 0f, 1f, 1f)
        val side = maxOf(area.width, area.height)
        return area.copy(width = side, height = side)
    }

    /** With white all around the ink, [border] wide. */
    fun draw(canvas: Canvas, border: Float) {
        if (border > 0) for (stroke in strokes) stroke.drawBorder(canvas, Color.WHITE, border)
        for (stroke in strokes) stroke.draw(canvas)
    }

    /** All of it, as large as fits in [side] pixels. */
    fun toBitmap(side: Int, border: Float): Bitmap {
        val area = area(border)
        val scale = side / area.width
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { bitmap ->
            draw(Canvas(bitmap).apply {
                translate(side / 2f, side / 2f)
                scale(scale, scale)
                translate(-area.centerX, -area.centerY)
            }, border)
        }
    }
}
