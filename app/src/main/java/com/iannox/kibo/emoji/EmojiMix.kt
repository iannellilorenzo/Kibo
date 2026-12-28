package com.iannox.kibo.emoji

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.iannox.kibo.stickers.design.StickerCut
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Two emoji to make a sticker of: [over] is [x] and [y] off the middle of [base], in sizes of that. */
internal data class EmojiMix(
    val base: String? = null,
    val over: String? = null,
    val x: Float = 0.3f,
    val y: Float = 0.3f,
    val sizePct: Int = 60,
    /** In degrees, clockwise. */
    val angle: Float = 0f,
    /** Whether [base] covers it. */
    val behind: Boolean = false
) {
    val isWhole get() = base != null && over != null

    /** How far from its middle [over] goes, turned as it is. */
    private val reach get() = (angle * PI.toFloat() / 180).let { sizePct / 200f * (abs(cos(it)) + abs(sin(it))) }

    fun moved(dx: Float, dy: Float) = copy(x = x + dx, y = y + dy).within()
    fun resized(pct: Float) = copy(sizePct = pct.roundToInt().coerceIn(SIZES_PCT)).within()
    fun turned(degrees: Float) = copy(angle = (angle + degrees + 540).mod(360f) - 180).within()

    /** All of it where it can be seen as it is being made. */
    private fun within(): EmojiMix {
        val furthest = maxOf(0f, SEEN / 2 - reach)
        return copy(x = x.coerceIn(-furthest, furthest), y = y.coerceIn(-furthest, furthest))
    }

    /** The square that both fit in, in the same sizes. */
    fun area(): StickerCut.Area {
        if (over == null) return StickerCut.Area(0f, 0f, 1f, 1f)
        val left = minOf(-0.5f, x - reach)
        val right = maxOf(0.5f, x + reach)
        val top = minOf(-0.5f, y - reach)
        val bottom = maxOf(0.5f, y + reach)
        val side = maxOf(right - left, bottom - top)
        return StickerCut.Area((left + right) / 2, (top + bottom) / 2, side, side)
    }

    /** With the middle of [base] at the origin, [unit] pixels large. */
    fun draw(canvas: Canvas, unit: Float) {
        fun drawOver() {
            canvas.save()
            canvas.translate(x * unit, y * unit)
            canvas.rotate(angle)
            canvas.drawEmoji(over, unit * sizePct / 100)
            canvas.restore()
        }
        if (behind) drawOver()
        canvas.drawEmoji(base, unit)
        if (!behind) drawOver()
    }

    fun toBitmap(side: Int): Bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { bitmap ->
        val area = area()
        val unit = side / area.width
        draw(Canvas(bitmap).apply { translate(side / 2f - area.centerX * unit, side / 2f - area.centerY * unit) }, unit)
    }

    companion object {
        val SIZES_PCT = 20..150
        /** How much is on show as it is being made, in sizes of [base]. */
        const val SEEN = 1.9f

        /** [size] pixels on its longer side, whatever room the font leaves around it. */
        private fun Canvas.drawEmoji(emoji: String?, size: Float) {
            if (emoji == null) return
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { textSize = size }
            val bounds = Rect().also { paint.getTextBounds(emoji, 0, emoji.length, it) }
            paint.textSize = size * size / maxOf(bounds.width(), bounds.height(), 1)
            paint.getTextBounds(emoji, 0, emoji.length, bounds)
            drawText(emoji, -bounds.exactCenterX(), -bounds.exactCenterY(), paint)
        }
    }
}
