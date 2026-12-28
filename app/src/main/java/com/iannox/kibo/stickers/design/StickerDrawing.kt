package com.iannox.kibo.stickers.design

import android.graphics.Canvas
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What a finger drew over a sticker, in thousandths of the side of a square one. The point at [middleX] and [middleY]
 * is where its [StickerLayer] is.
 */
internal data class StickerDrawing(
    val strokes: List<Stroke> = emptyList(),
    val middleX: Float = 0f,
    val middleY: Float = 0f
) : StickerLayer.Content {
    val isBlank get() = strokes.none { it.brush != Brush.ERASER }
    override val staysInside get() = false

    override fun forAnotherThread() = copy(strokes = strokes.map(Stroke::copy))

    override fun lay(width: Float, height: Float, sizePct: Int): StickerLayer.Laid {
        val scale = scaleOf(width, height, sizePct)
        val area = strokes.area()
        return object : StickerLayer.Laid {
            override val width = (area?.width ?: 0f) * scale
            override val height = (area?.height ?: 0f) * scale
            override val padding = 10 * scale

            override fun draw(canvas: Canvas, ms: Int, entrance: StickerLayer.Entrance, shown: Float) {
                canvas.scale(scale, scale)
                canvas.translate(-middleX, -middleY)
                // Or an eraser would go through the sticker too.
                val saved = if (strokes.any { it.brush == Brush.ERASER }) canvas.saveLayer(null, null) else canvas.save()
                val parts = if (entrance == StickerLayer.Entrance.TRACE && shown < 1) strokes.partsAt(shown) else null
                for ((i, stroke) in strokes.withIndex()) {
                    val part = parts?.get(i) ?: 1f
                    if (part > 0) stroke.draw(canvas, part)
                }
                canvas.restoreToCount(saved)
            }
        }
    }

    /** From what a finger touches of a sticker of that size to the units of the drawing [layer] holds. */
    class Sheet(private val layer: StickerLayer, private val width: Float, private val height: Float) {
        private val drawing = layer.content as StickerDrawing
        /** Of a unit, in pixels. */
        val scale = scaleOf(width, height, layer.sizePct)
        private val across = cos(layer.angle * PI.toFloat() / 180)
        private val up = sin(layer.angle * PI.toFloat() / 180)

        fun add(stroke: Stroke, touchX: Float, touchY: Float) {
            val dx = (touchX - layer.x * width) / scale
            val dy = (touchY - layer.y * height) / scale
            stroke.add(drawing.middleX + dx * across + dy * up, drawing.middleY - dx * up + dy * across)
        }

        /** The layer with its place in the middle of [strokes], none of which moves. */
        fun holding(strokes: List<Stroke>): StickerLayer {
            val area = strokes.area() ?: return layer.copy(content = drawing.copy(strokes = strokes))
            val dx = (area.centerX - drawing.middleX) * scale
            val dy = (area.centerY - drawing.middleY) * scale
            val right = (dx * across - dy * up) / width
            val below = (dx * up + dy * across) / height
            return layer.copy(
                content = StickerDrawing(strokes, area.centerX, area.centerY), x = layer.x + right, y = layer.y + below,
                // Where it arrives, none of them moves either.
                travel = layer.travel?.run { copy(x = x + right, y = y + below) }
            )
        }
    }

    private companion object {
        fun scaleOf(width: Float, height: Float, sizePct: Int) = sqrt(width * height) / 1000 * sizePct / 100
    }
}
