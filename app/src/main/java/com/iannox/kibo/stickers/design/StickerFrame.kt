package com.iannox.kibo.stickers.design

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.iannox.kibo.R
import kotlin.math.roundToInt

/** Something to put a picture in, [sizePct] hundredths of the sticker's longer side thick. */
internal data class StickerFrame(val kind: Kind, val color: Int = kind.color, val sizePct: Int = kind.sizePct) {
    /** With the looks each has at first. */
    enum class Kind(val label: Int, val color: Int, val sizePct: Int) {
        POLAROID(R.string.frame_polaroid, 0xFFFFFFFF.toInt(), 5),
        FILM(R.string.frame_film, 0xFF1A1A1A.toInt(), 5),
        TAPE(R.string.frame_tape, 0xFFFFE9A8.toInt(), 9),
        BUBBLE(R.string.frame_bubble, 0xFFFFFFFF.toInt(), 4),
        STAMP(R.string.frame_stamp, 0xFFFFFFFF.toInt(), 5)
    }

    /** How far from the picture it goes, on each side. */
    data class Insets(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val across get() = left + right
        val down get() = top + bottom

        fun plus(all: Float) = Insets(left + all, top + all, right + all, bottom + all)
        fun plus(other: Insets) = Insets(left + other.left, top + other.top, right + other.right, bottom + other.bottom)
    }

    private fun unit(side: Float) = side * sizePct / 100

    /** On a sticker whose longer side is [side]. */
    fun insets(side: Float): Insets {
        val unit = unit(side)
        return when (kind) {
            Kind.POLAROID -> Insets(unit, unit, unit, 3.5f * unit)
            Kind.FILM -> Insets(0.5f * unit, 1.8f * unit, 0.5f * unit, 1.8f * unit)
            Kind.TAPE -> NO_INSETS.plus(0.85f * unit)
            Kind.BUBBLE -> Insets(unit, unit, unit, 3 * unit)
            Kind.STAMP -> NO_INSETS.plus(1.5f * unit)
        }
    }

    /** Under the picture, whose place is [inside]. */
    fun drawBehind(canvas: Canvas, inside: RectF, side: Float) {
        val unit = unit(side)
        val around = insets(side)
        val card = RectF(inside.left - around.left, inside.top - around.top, inside.right + around.right, inside.bottom + around.bottom)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = this@StickerFrame.color }
        when (kind) {
            Kind.POLAROID -> {
                canvas.drawRoundRect(card, unit * 0.2f, unit * 0.2f, paint)
                // Or a white one would have no edge on a white chat.
                val line = side * 0.004f
                card.inset(line / 2, line / 2)
                canvas.drawRoundRect(card, unit * 0.2f, unit * 0.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0x30000000
                    style = Paint.Style.STROKE
                    strokeWidth = line
                })
            }
            Kind.FILM -> canvas.drawPath(film(card, unit), paint)
            Kind.TAPE -> Unit
            Kind.BUBBLE -> canvas.drawPath(bubble(inside, unit), paint)
            Kind.STAMP -> canvas.drawPath(stamp(card, unit), paint)
        }
    }

    /** What of it hides a part of the picture. */
    fun drawOver(canvas: Canvas, inside: RectF, side: Float) {
        val unit = unit(side)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = this@StickerFrame.color }
        when (kind) {
            Kind.BUBBLE -> {
                val round = minOf(inside.width(), inside.height()) * 0.12f
                val hole = Path().apply { addRoundRect(inside, round, round, Path.Direction.CW) }
                canvas.drawPath(bubble(inside, unit).apply { op(hole, Path.Op.DIFFERENCE) }, paint)
            }
            Kind.TAPE -> {
                paint.alpha = 0xD0
                val inward = unit * 0.42f
                for ((x, y) in listOf(inside.left + inward to inside.top + inward, inside.right - inward to inside.bottom - inward)) {
                    canvas.save()
                    canvas.translate(x, y)
                    canvas.rotate(-45f)
                    canvas.drawRect(-1.3f * unit, -unit / 2, 1.3f * unit, unit / 2, paint)
                    canvas.restore()
                }
            }
            else -> Unit
        }
    }

    private fun film(card: RectF, unit: Float) = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        addRoundRect(card, unit * 0.3f, unit * 0.3f, Path.Direction.CW)
        val count = (card.width() / (1.5f * unit)).roundToInt().coerceAtLeast(2)
        val step = card.width() / count
        for (i in 0 until count) for (middle in listOf(card.top + 0.9f * unit, card.bottom - 0.9f * unit)) {
            val x = card.left + (i + 0.5f) * step
            addRoundRect(x - step * 0.27f, middle - unit * 0.42f, x + step * 0.27f, middle + unit * 0.42f, unit * 0.15f, unit * 0.15f, Path.Direction.CW)
        }
    }

    /** Around [inside], with what points to who is speaking. */
    private fun bubble(inside: RectF, unit: Float) = Path().apply {
        val body = RectF(inside).apply { inset(-unit, -unit) }
        val round = minOf(inside.width(), inside.height()) * 0.12f + unit
        addRoundRect(body, round, round, Path.Direction.CW)
        op(Path().apply {
            // From inside the body, for no line to be left between them.
            moveTo(body.left + body.width() * 0.2f, body.bottom - unit * 0.5f)
            lineTo(body.left + body.width() * 0.4f, body.bottom - unit * 0.5f)
            lineTo(body.left + body.width() * 0.16f, body.bottom + 2 * unit)
            close()
        }, Path.Op.UNION)
    }

    private fun stamp(card: RectF, unit: Float) = Path().apply {
        addRect(card, Path.Direction.CW)
        val holes = Path()
        fun along(length: Float, hole: (at: Float) -> Unit) {
            val count = (length / (1.5f * unit)).roundToInt().coerceAtLeast(2)
            for (i in 0..count) hole(length * i / count)
        }
        val radius = unit * 0.45f
        along(card.width()) {
            holes.addCircle(card.left + it, card.top, radius, Path.Direction.CW)
            holes.addCircle(card.left + it, card.bottom, radius, Path.Direction.CW)
        }
        along(card.height()) {
            holes.addCircle(card.left, card.top + it, radius, Path.Direction.CW)
            holes.addCircle(card.right, card.top + it, radius, Path.Direction.CW)
        }
        op(holes, Path.Op.DIFFERENCE)
    }

    companion object {
        val SIZES_PCT = 2..12
        val NO_INSETS = Insets(0f, 0f, 0f, 0f)
    }
}
