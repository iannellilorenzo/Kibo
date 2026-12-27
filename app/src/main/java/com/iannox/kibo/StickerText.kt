package com.iannox.kibo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Words or emoji over a sticker, centred in [x] and [y], fractions of its sides. Never past its edges: 0 and 1 are against them. */
internal data class StickerText(
    val written: String,
    val look: Look,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val sizePct: Int = 100,
    /** In degrees, clockwise. */
    val angle: Float = 0f,
    val isEmoji: Boolean = false
) {
    enum class Style(val label: Int) {
        OUTLINE(R.string.text_style_outline),
        SHADOW(R.string.text_style_shadow),
        PLATE(R.string.text_style_plate),
        PLAIN(R.string.text_style_plain)
    }

    /** [edge] is the color of the outline, the shadow or the plate: 0 for the one that stands out the most. */
    data class Look(val font: Int, val typeface: Typeface, val color: Int, val style: Style, val edge: Int, val caps: Boolean)

    fun resized(pct: Float) = copy(sizePct = pct.roundToInt().coerceIn(SIZES_PCT))

    fun turned(degrees: Float) = copy(angle = (angle + degrees + 540).mod(360f) - 180)

    /** From where it is seen, which may be further in than it was put. */
    fun moved(dx: Float, dy: Float, width: Float, height: Float): StickerText {
        val (centerX, centerY) = center(width, height)
        return copy(x = ((centerX + dx) / width).coerceIn(0f, 1f), y = ((centerY + dy) / height).coerceIn(0f, 1f))
    }

    /** Straight and in the middle, if it was left almost so. */
    fun settled(width: Float, height: Float): StickerText {
        val (centerX, centerY) = center(width, height)
        val right = (angle / 90).roundToInt() * 90f
        return copy(
            x = if (abs(centerX / width - 0.5f) < 0.02f) 0.5f else x,
            y = if (abs(centerY / height - 0.5f) < 0.02f) 0.5f else y,
            angle = if (abs(angle - right) < 4) right else angle
        )
    }

    /** Written out for a sticker of a size: the same for all the frames of one that moves. */
    private class Laid(val width: Float, val height: Float, val paint: TextPaint, val layout: Layout) {
        val textWidth = (0 until layout.lineCount).maxOf(layout::getLineWidth)
    }

    private var laid: Laid? = null

    private fun lay(width: Float, height: Float): Laid {
        laid?.let { if (it.width == width && it.height == height) return it }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = look.typeface
            strokeJoin = Paint.Join.ROUND
        }
        val text = if (look.caps) written.uppercase(Locale.getDefault()) else written
        return Laid(width, height, paint, fit(text, paint, width, height)).also { laid = it }
    }

    /** Smaller than asked, if it takes that not to hide the picture nor to break a word. */
    private fun fit(text: String, paint: TextPaint, width: Float, height: Float): Layout {
        val side = sqrt(width * height)
        val room = (width - 2 * margin(side)).toInt().coerceAtLeast(1)
        val tallest = height * (0.4f * maxOf(sizePct, 100) / 100).coerceAtMost(0.94f)
        paint.textSize = side * 0.15f * sizePct / 100
        while (true) {
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, room)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .build()
            val fits = layout.height <= tallest && unbreakable(text).all { paint.measureText(it) <= room }
            if (fits || paint.textSize < side * 0.03f) return layout
            paint.textSize *= 0.92f
        }
    }

    private fun margin(side: Float) = side * 0.03f

    /** Where the middle of it is, on a sticker of that size. */
    fun center(width: Float, height: Float): Pair<Float, Float> {
        val laid = lay(width, height)
        val margin = margin(sqrt(width * height))
        fun within(center: Float, length: Float, size: Float): Float {
            val half = minOf(size / 2 + margin, length / 2)
            return center.coerceIn(half, length - half)
        }
        val turned = angle * PI.toFloat() / 180
        val across = abs(cos(turned))
        val up = abs(sin(turned))
        return within(x * width, width, laid.textWidth * across + laid.layout.height * up) to
            within(y * height, height, laid.layout.height * across + laid.textWidth * up)
    }

    /** Whether a finger there, on a sticker of that size, is on it: [slack] pixels off is still so. */
    fun isUnder(touchX: Float, touchY: Float, width: Float, height: Float, slack: Float): Boolean {
        val laid = lay(width, height)
        val (centerX, centerY) = center(width, height)
        val turned = -angle * PI.toFloat() / 180
        val dx = touchX - centerX
        val dy = touchY - centerY
        return abs(dx * cos(turned) - dy * sin(turned)) <= laid.textWidth / 2 + slack &&
            abs(dx * sin(turned) + dy * cos(turned)) <= laid.layout.height / 2f + slack
    }

    fun draw(canvas: Canvas, width: Float, height: Float) = onPlace(canvas, width, height) { laid ->
        val paint = laid.paint
        val edge = if (look.edge != 0) look.edge else readableOn(look.color)
        when (look.style) {
            Style.OUTLINE -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = paint.textSize * 0.16f
                paint.color = edge
                laid.layout.draw(canvas)
            }
            Style.SHADOW -> paint.setShadowLayer(paint.textSize * 0.12f, paint.textSize * 0.05f, paint.textSize * 0.07f, edge)
            Style.PLATE -> drawAround(canvas, laid, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = edge })
            Style.PLAIN -> Unit
        }
        paint.style = Paint.Style.FILL
        paint.color = look.color
        laid.layout.draw(canvas)
        paint.clearShadowLayer()
    }

    /** A line around it, to show that it is the one picked. */
    fun drawFrame(canvas: Canvas, width: Float, height: Float, line: Paint) =
        onPlace(canvas, width, height) { drawAround(canvas, it, line) }

    private inline fun onPlace(canvas: Canvas, width: Float, height: Float, draw: (Laid) -> Unit) {
        val laid = lay(width, height)
        val (centerX, centerY) = center(width, height)
        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(angle)
        canvas.translate(-laid.layout.width / 2f, -laid.layout.height / 2f)
        draw(laid)
        canvas.restore()
    }

    private fun drawAround(canvas: Canvas, laid: Laid, paint: Paint) {
        val by = laid.paint.textSize * 0.18f
        val left = (laid.layout.width - laid.textWidth) / 2
        canvas.drawRoundRect(left - by, -by / 2, left + laid.textWidth + by, laid.layout.height + by / 2, by, by, paint)
    }

    /** What a line can not end within: not always a word, as with emoji or in Japanese. */
    private fun unbreakable(text: String): List<String> {
        val ends = BreakIterator.getLineInstance().apply { setText(text) }
        return generateSequence(0) { ends.next().takeIf { end -> end != BreakIterator.DONE } }
            .zipWithNext { start, end -> text.substring(start, end).trimEnd() }.toList()
    }

    companion object {
        /** For [KiboPrefs.CAPTION_FONT]: narrow and heavy, as memes are written. The others are [KeyFonts]. */
        const val MEME_FONT = 0
        val SIZES_PCT = 30..400

        /** The look last picked, which a new one starts with. */
        fun lastLook(context: Context) = Look(
            KiboPrefs.CAPTION_FONT.get(context),
            typeface(context, KiboPrefs.CAPTION_FONT.get(context)),
            KiboPrefs.CAPTION_COLOR.get(context),
            Style.entries[KiboPrefs.CAPTION_STYLE.get(context)],
            KiboPrefs.CAPTION_EDGE_COLOR.get(context),
            KiboPrefs.CAPTION_CAPS.get(context)
        )

        fun typeface(context: Context, font: Int): Typeface =
            font.takeIf { it != MEME_FONT }?.let { KeyFonts.find(context, it)?.labels }
                ?: Typeface.create(Typeface.create("sans-serif-condensed", Typeface.NORMAL), 900, false)

        /** Emoji keep their own colors, and need nothing around. */
        fun emoji(emoji: String) = StickerText(
            emoji, Look(MEME_FONT, Typeface.DEFAULT, Color.BLACK, Style.PLAIN, edge = 0, caps = false), sizePct = 200, isEmoji = true
        )
    }
}
