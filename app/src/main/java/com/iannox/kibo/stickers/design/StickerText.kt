package com.iannox.kibo.stickers.design

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.iannox.kibo.R
import com.iannox.kibo.stickers.editor.MakerSettings
import com.iannox.kibo.themes.KeyFonts
import com.iannox.kibo.ui.readableOn
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Words or emoji over a sticker. */
internal data class StickerText(
    val written: String,
    val look: Look,
    val isEmoji: Boolean = false,
    val curve: TextBend.Curve = TextBend.Curve.NONE,
    val bendPct: Int = 50
) : StickerLayer.Content {
    enum class Style(val label: Int) {
        OUTLINE(R.string.text_style_outline),
        SHADOW(R.string.text_style_shadow),
        PLATE(R.string.text_style_plate),
        PLAIN(R.string.text_style_plain)
    }

    /** Another outline, around those before it: [pct] is how thick it is, in hundredths of the size of the letters. */
    data class Ring(val color: Int, val pct: Int = USUAL_RING_PCT)

    data class Look(
        val font: Int,
        val typeface: Typeface,
        val color: Int,
        val style: Style,
        /** The color of the outline, the shadow or the plate: 0 for the one that stands out the most. */
        val edge: Int,
        val caps: Boolean,
        val fill: TextFill = TextFill.Plain,
        /** As that of a [Ring], if it is an outline. */
        val edgePct: Int = USUAL_RING_PCT,
        /** From the inside, only around an outline. */
        val rings: List<Ring> = emptyList()
    ) {
        val shownEdge get() = if (edge != 0) edge else readableOn(fill.likeness(color))

        /** How far all the outlines go. */
        val outlinePct get() = edgePct + rings.sumOf { it.pct }

        /** How much more room they take than what is always left around a text. */
        fun swell(textSize: Float) = if (style == Style.OUTLINE) textSize * (outlinePct - USUAL_RING_PCT).coerceAtLeast(0) / 100 else 0f
    }

    override val staysInside get() = true
    override val picture get() = (look.fill as? TextFill.Photo)?.picture
    override fun withoutPicture() = if (picture == null) this else copy(look = look.copy(fill = TextFill.Plain))

    override fun forAnotherThread(): StickerText {
        val photo = look.fill as? TextFill.Photo ?: return this
        return copy(look = look.copy(fill = photo.copy(picture = photo.picture.copy())))
    }

    /** Which way a ring goes is not for its size to change. */
    fun bent(pct: Float) = copy(
        bendPct = if (curve != TextBend.Curve.RING) pct.roundToInt().coerceIn(-100, 100)
        else pct.roundToInt().coerceIn(TextBend.MIN_RING_PCT, 100) * (if (bendPct < 0) -1 else 1)
    )

    override fun lay(width: Float, height: Float, sizePct: Int): StickerLayer.Laid {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = look.typeface
            strokeJoin = Paint.Join.ROUND
        }
        val text = if (look.caps) written.uppercase(Locale.getDefault()) else written
        return if (curve == TextBend.Curve.NONE) Laid(paint, fit(text, paint, width, height, sizePct)) else bend(text, paint, width, height, sizePct)
    }

    /** Smaller than asked, if it takes that not to hide the picture nor to break a word. */
    private fun fit(text: String, paint: TextPaint, width: Float, height: Float, sizePct: Int): Layout {
        val side = sqrt(width * height)
        val tallest = height * (0.4f * maxOf(sizePct, 100) / 100).coerceAtMost(0.94f)
        paint.textSize = side * 0.15f * sizePct / 100
        while (true) {
            val swell = look.swell(paint.textSize)
            val room = (width - 2 * StickerLayer.marginOf(width, height) - 2 * swell).toInt().coerceAtLeast(1)
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, room)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .build()
            val fits = layout.height + 2 * swell <= tallest && unbreakable(text).all { paint.measureText(it) <= room }
            if (fits || paint.textSize < side * 0.03f) return layout
            paint.textSize *= 0.92f
        }
    }

    /** Each line as long as it is written, and smaller than asked if it takes that to stay on the sticker. */
    private fun bend(text: String, paint: TextPaint, width: Float, height: Float, sizePct: Int): Laid {
        val side = sqrt(width * height)
        paint.textSize = side * 0.15f * sizePct / 100
        // Letters joined into one could not go apart.
        paint.fontFeatureSettings = "'liga' 0"
        while (true) {
            val margin = StickerLayer.marginOf(width, height) + look.swell(paint.textSize)
            val long = Layout.getDesiredWidth(text, paint)
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, ceil(long).toInt() + 1)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .build()
            val bend = TextBend(curve, bendPct, maxOf(long, 1f), layout.height.toFloat(), paint.textSize, minOf(width, height) / 2 - margin)
            val fits = bend.hasRoom && bend.box.width <= width - 2 * margin && bend.box.height <= height - 2 * margin
            // On a sticker of no size it is all 0, and nothing fits.
            if (fits || paint.textSize <= side * 0.03f) return Laid(paint, layout, bend)
            paint.textSize *= 0.92f
        }
    }

    private inner class Laid(private val paint: TextPaint, private val layout: Layout, private val bend: TextBend? = null) : StickerLayer.Laid {
        /** What the text takes up, where it is drawn. */
        private val area = bend?.box ?: (0 until layout.lineCount).maxOf(layout::getLineWidth).let {
            TextBend.Box((layout.width - it) / 2, 0f, (layout.width + it) / 2, layout.height.toFloat())
        }
        private val swell = look.swell(paint.textSize)
        override val width = area.width + 2 * swell
        override val height = area.height + 2 * swell
        override val padding = paint.textSize * 0.18f
        private val filling = look.fill.paint(look.color, bend?.lettersBox ?: area, paint.textSize)
        private val edge = look.shownEdge
        private val letters = if (bend != null) TextPieces.letters(layout.text.toString()) else emptyList()

        override fun has(x: Float, y: Float, slack: Float) = super.has(x, y, slack) && bend?.has(x, y, slack + padding + swell) != false

        override fun draw(canvas: Canvas, ms: Int, entrance: StickerLayer.Entrance, shown: Float) {
            val pieces = if (shown < 1) TextPieces.of(layout.text.toString(), entrance) else null
            fun drawText(color: Int) {
                paint.color = color
                when {
                    pieces != null -> drawPieces(canvas, pieces, shown)
                    bend != null -> for (letter in letters) drawBent(canvas, bend, letter, below = 0f)
                    else -> layout.draw(canvas)
                }
            }
            if (bend != null) canvas.translate(-area.centerX, -area.centerY)
            if (look.style == Style.PLATE) drawPlate(canvas, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = edge })
            if (bend == null) canvas.translate(-area.centerX, -area.centerY)
            if (look.style == Style.OUTLINE) {
                paint.style = Paint.Style.STROKE
                // The furthest first: each covers the inside of the one around it.
                var reach = look.outlinePct
                for (ring in look.rings.asReversed()) {
                    paint.strokeWidth = paint.textSize * 2 * reach / 100
                    drawText(ring.color)
                    reach -= ring.pct
                }
                paint.strokeWidth = paint.textSize * 2 * reach / 100
                drawText(edge)
            }
            if (look.style == Style.SHADOW) paint.setShadowLayer(paint.textSize * 0.12f, paint.textSize * 0.05f, paint.textSize * 0.07f, edge)
            paint.style = Paint.Style.FILL
            paint.shader = filling?.shader
            // Of what fills the letters, their color would only take away.
            drawText(if (filling == null) look.color else Color.BLACK)
            paint.shader = null
            paint.clearShadowLayer()
        }

        private fun drawPlate(canvas: Canvas, paint: Paint) {
            if (bend == null) return drawAround(canvas, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = layout.height + padding
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            canvas.drawPath(Path().apply {
                for ((i, place) in bend.line().withIndex()) if (i == 0) moveTo(place.x, place.y) else lineTo(place.x, place.y)
            }, paint)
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
                if (bend != null) {
                    for (letter in letters) if (letter.first in piece) drawBent(canvas, bend, letter, below)
                } else {
                    var from = piece.first
                    while (from <= piece.last) from = drawRun(canvas, from, piece.last + 1, below)
                }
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
            canvas.drawTextRun(layout.text, from, to, lineStart, lineEnd, leftOf(from, to, line, isRtl), layout.getLineBaseline(line) + below, isRtl, paint)
            return to
        }

        private fun leftOf(from: Int, to: Int, line: Int, isRtl: Boolean): Float {
            // Where text turns against its paragraph, the primary one is where what comes before it ends.
            val isAgainst = isRtl != (layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT)
            val start = if (isAgainst) layout.getSecondaryHorizontal(from) else layout.getPrimaryHorizontal(from)
            // Text that goes left starts from its right.
            return if (isRtl) start - advance(from, to, line, true) else start
        }

        private fun advance(from: Int, to: Int, line: Int, isRtl: Boolean) =
            paint.getRunAdvance(layout.text, from, to, layout.getLineStart(line), layout.getLineEnd(line), isRtl, to)

        /** A [letter] by itself, turned as the curve is where the middle of it goes. */
        private fun drawBent(canvas: Canvas, bend: TextBend, letter: IntRange, below: Float) {
            val end = letter.last + 1
            val line = layout.getLineForOffset(letter.first)
            val isRtl = layout.isRtlCharAt(letter.first)
            val half = advance(letter.first, end, line, isRtl) / 2
            val place = bend.at(leftOf(letter.first, end, line, isRtl) + half - layout.width / 2f, layout.getLineBaseline(line) - layout.height / 2f)
            canvas.save()
            canvas.translate(place.x, place.y)
            val degrees = place.angle * 180 / PI.toFloat()
            canvas.rotate(degrees)
            if (paint.shader != null) filling?.follow(place.x, place.y, degrees)
            canvas.drawTextRun(layout.text, letter.first, end, layout.getLineStart(line), layout.getLineEnd(line), -half, below, isRtl, paint)
            canvas.restore()
        }
    }

    /** What a line can not end within: not always a word, as with emoji or in Japanese. */
    private fun unbreakable(text: String): List<String> {
        val ends = BreakIterator.getLineInstance().apply { setText(text) }
        return generateSequence(0) { ends.next().takeIf { end -> end != BreakIterator.DONE } }
            .zipWithNext { start, end -> text.substring(start, end).trimEnd() }.toList()
    }

    companion object {
        /** For [MakerSettings.CAPTION_FONT]: narrow and heavy, as memes are written. The others are [KeyFonts]. */
        const val MEME_FONT = 0
        const val MAX_LENGTH = 120
        const val MAX_RINGS = 3
        const val USUAL_RING_PCT = 8
        val RINGS_PCT = 2..30

        /** The look last picked, which a new one starts with. */
        fun lastLook(context: Context) = Look(
            MakerSettings.CAPTION_FONT.get(context),
            typeface(context, MakerSettings.CAPTION_FONT.get(context)),
            MakerSettings.CAPTION_COLOR.get(context),
            Style.entries[MakerSettings.CAPTION_STYLE.get(context)],
            MakerSettings.CAPTION_EDGE_COLOR.get(context),
            MakerSettings.CAPTION_CAPS.get(context)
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
