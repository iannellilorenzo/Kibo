package com.iannox.kibo.stickers.design

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.iannox.kibo.R
import com.iannox.kibo.ui.withAlpha
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Many small things that move over a sticker, and are back where they were as it starts over. */
internal data class StickerEffect(
    val kind: Kind,
    /** One of them for each, at random. */
    val colors: List<Int> = kind.colors,
    val amount: Int = 40,
    val speedPct: Int = 100,
    val sizePct: Int = 100,
    /** Only for [Kind.EMOJI]. */
    val emoji: String = Stroke.USUAL_EMOJI,
    /** Whether it is over the layers too, and not only over the picture. */
    val overLayers: Boolean = true,
    /** Whether it is only seen where the picture is. */
    val inside: Boolean = false
) {
    /** [crossMs] is how long the usual one is there for. */
    enum class Kind(val label: Int, val crossMs: Int, val colors: List<Int>) {
        SNOW(R.string.effect_snow, 4_000, listOf(0xFFFFFFFF.toInt())),
        CONFETTI(R.string.effect_confetti, 2_400, Hues.RAINBOW.colors),
        HEARTS(R.string.effect_hearts, 3_200, listOf(0xFFFF4D6D.toInt())),
        SPARKLES(R.string.effect_sparkles, 1_000, Hues.GOLD.colors),
        EMOJI(R.string.effect_emoji, 3_200, listOf(0xFF000000.toInt()))
    }

    /** One of them: [size] is of its longer side, and [flat] how much of its height is seen, as it tumbles. */
    data class Speck(val x: Float, val y: Float, val size: Float, val degrees: Float, val flat: Float, val opacity: Float, val color: Int)

    /** On a sticker of that size that goes on for [lastsMs], once [passed] of that is gone: from 0 to 1, which are the same. */
    fun specks(width: Float, height: Float, passed: Float, lastsMs: Int): List<Speck> = List(amount) { i ->
        val random = Random(i)
        val color = colors[random.nextInt(colors.size)]
        val size = maxOf(width, height) * USUAL_SIZE * sizePct / 100 * (0.6f + 0.8f * random.nextFloat())
        // A whole number of times, or it would jump as the sticker starts over.
        val times = (lastsMs * speedPct / 100f / (kind.crossMs * (0.75f + 0.5f * random.nextFloat()))).roundToInt().coerceAtLeast(1)
        val turns = random.nextFloat() + times * passed
        val gone = turns - floor(turns)
        val lean = random.nextFloat()
        if (kind == Kind.SPARKLES) {
            // Each time somewhere else.
            val place = Random(1_000 * (i + 1) + floor(turns).toInt() % times)
            return@List Speck(place.nextFloat() * width, place.nextFloat() * height, size * 1.6f * sin(gone * PI.toFloat()), 45 * (gone - 0.5f), 1f, 1f, color)
        }
        val sway = sin(2 * PI.toFloat() * (gone * 2 + lean))
        val along = if (kind == Kind.HEARTS) 1 - gone else gone
        Speck(
            x = random.nextFloat() * width + sway * size * 0.6f,
            y = along * (height + 2 * size) - size,
            size = size,
            degrees = if (kind == Kind.CONFETTI) 360 * (gone * 2 + lean) else 18 * sway,
            flat = if (kind == Kind.CONFETTI) 0.15f + 0.85f * abs(sin(2 * PI.toFloat() * (gone * 3 + lean))) else 1f,
            opacity = if (kind == Kind.HEARTS) minOf(1f, 3 * (1 - gone)) else 1f,
            color = color
        )
    }

    fun draw(canvas: Canvas, width: Float, height: Float, moment: StickerLayer.Moment?) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val passed = if (moment == null) 0f else moment.step / moment.steps.toFloat()
        for (speck in specks(width, height, passed, moment?.run { steps * stepMs } ?: 0)) {
            canvas.save()
            canvas.translate(speck.x, speck.y)
            canvas.rotate(speck.degrees)
            // What is drawn is as large as the unit.
            canvas.scale(speck.size, speck.size * speck.flat)
            paint.color = withAlpha(speck.color, (speck.opacity * 255).roundToInt())
            when (kind) {
                Kind.SNOW -> canvas.drawCircle(0f, 0f, 0.35f, paint)
                Kind.CONFETTI -> canvas.drawRect(-0.5f, -0.3f, 0.5f, 0.3f, paint)
                Kind.HEARTS -> canvas.drawPath(HEART, paint)
                Kind.SPARKLES -> canvas.drawPath(SPARKLE, paint)
                Kind.EMOJI -> {
                    // Letters less than a pixel tall would not be drawn at all, however large the canvas has them.
                    canvas.scale(1 / EMOJI_PX, 1 / EMOJI_PX)
                    paint.textSize = EMOJI_PX
                    paint.textAlign = Paint.Align.CENTER
                    canvas.drawText(emoji, 0f, -(paint.ascent() + paint.descent()) / 2, paint)
                }
            }
            canvas.restore()
        }
    }

    companion object {
        val AMOUNTS = 5..120
        val SPEEDS_PCT = 25..300
        val SIZES_PCT = 30..300
        val COLORS = 1..8
        /** Of the longer side of the sticker. */
        private const val USUAL_SIZE = 0.06f
        private const val EMOJI_PX = 64f
        private val HEART by lazy { StickerCut.Frame(StickerCut.FrameShape.HEART).path(1, 1).apply { offset(-0.5f, -0.5f) } }
        private val SPARKLE by lazy {
            Path().apply {
                moveTo(0f, -0.5f)
                quadTo(0.06f, -0.06f, 0.5f, 0f)
                quadTo(0.06f, 0.06f, 0f, 0.5f)
                quadTo(-0.06f, 0.06f, -0.5f, 0f)
                quadTo(-0.06f, -0.06f, 0f, -0.5f)
                close()
            }
        }
    }
}
