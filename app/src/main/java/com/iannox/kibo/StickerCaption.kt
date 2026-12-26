package com.iannox.kibo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.text.BreakIterator
import java.util.Locale

/** Words over a sticker as in a meme: outlined, against its top and its bottom. */
internal class StickerCaption(
    private val top: String,
    private val bottom: String,
    font: Typeface,
    private val color: Int,
    private val sizePct: Int
) {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = font
        strokeJoin = Paint.Join.ROUND
    }

    /** Over a sticker [side] pixels wide and tall. */
    fun draw(canvas: Canvas, side: Float) {
        draw(top, canvas, side, atTop = true)
        draw(bottom, canvas, side, atTop = false)
    }

    private fun draw(text: String, canvas: Canvas, side: Float, atTop: Boolean) {
        if (text.isEmpty()) return
        val margin = side * 0.03f
        val layout = fit(text, width = (side - 2 * margin).toInt(), side)
        canvas.save()
        canvas.translate(margin, if (atTop) margin else side - margin - layout.height)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = paint.textSize * 0.16f
        paint.color = readableOn(color)
        layout.draw(canvas)
        paint.style = Paint.Style.FILL
        paint.color = color
        layout.draw(canvas)
        canvas.restore()
    }

    /** Smaller than asked, if it takes that not to hide the picture nor to break a word. */
    private fun fit(text: String, width: Int, side: Float): Layout {
        paint.textSize = side * 0.15f * sizePct / 100
        while (true) {
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .build()
            val fits = layout.height <= side * 0.4f && unbreakable(text).all { paint.measureText(it) <= width }
            if (fits || paint.textSize < side * 0.05f) return layout
            paint.textSize *= 0.9f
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

        /** In the look last picked; null with nothing to write. */
        fun of(context: Context, top: String, bottom: String): StickerCaption? {
            fun clean(text: String) = text.trim().let { if (KiboPrefs.CAPTION_CAPS.get(context)) it.uppercase(Locale.getDefault()) else it }
            if (top.isBlank() && bottom.isBlank()) return null
            val font = KiboPrefs.CAPTION_FONT.get(context).takeIf { it != MEME_FONT }?.let { KeyFonts.find(context, it)?.labels }
                ?: Typeface.create(Typeface.create("sans-serif-condensed", Typeface.NORMAL), 900, false)
            return StickerCaption(clean(top), clean(bottom), font, KiboPrefs.CAPTION_COLOR.get(context), KiboPrefs.CAPTION_SIZE_PCT.get(context))
        }
    }
}
