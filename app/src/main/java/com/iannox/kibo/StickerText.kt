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
import kotlin.math.sqrt

/** Words or emoji over a sticker. */
internal data class StickerText(val written: String, val look: Look, val isEmoji: Boolean = false) : StickerLayer.Content {
    enum class Style(val label: Int) {
        OUTLINE(R.string.text_style_outline),
        SHADOW(R.string.text_style_shadow),
        PLATE(R.string.text_style_plate),
        PLAIN(R.string.text_style_plain)
    }

    /** [edge] is the color of the outline, the shadow or the plate: 0 for the one that stands out the most. */
    data class Look(val font: Int, val typeface: Typeface, val color: Int, val style: Style, val edge: Int, val caps: Boolean)

    override val staysInside get() = true

    override fun lay(width: Float, height: Float, sizePct: Int): StickerLayer.Laid {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = look.typeface
            strokeJoin = Paint.Join.ROUND
        }
        val text = if (look.caps) written.uppercase(Locale.getDefault()) else written
        return Laid(paint, fit(text, paint, width, height, sizePct))
    }

    /** Smaller than asked, if it takes that not to hide the picture nor to break a word. */
    private fun fit(text: String, paint: TextPaint, width: Float, height: Float, sizePct: Int): Layout {
        val side = sqrt(width * height)
        val room = (width - 2 * StickerLayer.marginOf(width, height)).toInt().coerceAtLeast(1)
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

    private inner class Laid(private val paint: TextPaint, private val layout: Layout) : StickerLayer.Laid {
        override val width = (0 until layout.lineCount).maxOf(layout::getLineWidth)
        override val height = layout.height.toFloat()
        override val padding = paint.textSize * 0.18f

        override fun draw(canvas: Canvas, ms: Int, entrance: StickerLayer.Entrance, shown: Float) {
            val pieces = if (shown < 1) TextPieces.of(layout.text.toString(), entrance) else null
            fun drawText(color: Int) {
                paint.color = color
                if (pieces == null) layout.draw(canvas) else drawPieces(canvas, pieces, shown)
            }
            val edge = if (look.edge != 0) look.edge else readableOn(look.color)
            if (look.style == Style.PLATE) drawAround(canvas, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = edge })
            canvas.translate(-layout.width / 2f, -height / 2)
            if (look.style == Style.OUTLINE) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = paint.textSize * 0.16f
                drawText(edge)
            }
            if (look.style == Style.SHADOW) paint.setShadowLayer(paint.textSize * 0.12f, paint.textSize * 0.05f, paint.textSize * 0.07f, edge)
            paint.style = Paint.Style.FILL
            drawText(look.color)
            paint.clearShadowLayer()
        }

        /** Each where the whole has it, and shaped as among the others. */
        private fun drawPieces(canvas: Canvas, pieces: TextPieces, shown: Float) {
            val opaque = paint.alpha
            for ((i, piece) in pieces.withIndex()) {
                val part = pieces.shownAt(i, shown)
                if (part == 0f) continue
                val left = 1 - part
                paint.alpha = (opaque * part).toInt()
                val below = left * left * left * pieces.rise * paint.textSize
                var from = piece.first
                while (from <= piece.last) from = drawRun(canvas, from, piece.last + 1, below)
            }
            paint.alpha = opaque
        }

        /** Draws from [from] on, up to [end], what is on one line and goes one way, and tells where it stopped: a word may be on two lines. */
        private fun drawRun(canvas: Canvas, from: Int, end: Int, below: Float): Int {
            val line = layout.getLineForOffset(from)
            val lineStart = layout.getLineStart(line)
            val lineEnd = layout.getLineEnd(line)
            val isRtl = layout.isRtlCharAt(from)
            var to = from + 1
            while (to < minOf(end, lineEnd) && layout.isRtlCharAt(to) == isRtl) to++
            // Where text turns against its paragraph, the primary one is where what comes before it ends.
            val isAgainst = isRtl != (layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT)
            val start = if (isAgainst) layout.getSecondaryHorizontal(from) else layout.getPrimaryHorizontal(from)
            // Text that goes left starts from its right.
            val width = if (isRtl) paint.getRunAdvance(layout.text, from, to, lineStart, lineEnd, true, to) else 0f
            canvas.drawTextRun(layout.text, from, to, lineStart, lineEnd, start - width, layout.getLineBaseline(line) + below, isRtl, paint)
            return to
        }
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
        const val MAX_LENGTH = 120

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
        fun emoji(emoji: String) = StickerLayer(
            StickerText(emoji, Look(MEME_FONT, Typeface.DEFAULT, Color.BLACK, Style.PLAIN, edge = 0, caps = false), isEmoji = true), sizePct = 200
        )
    }
}
