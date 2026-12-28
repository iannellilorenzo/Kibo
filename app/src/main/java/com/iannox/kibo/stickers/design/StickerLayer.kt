package com.iannox.kibo.stickers.design

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.iannox.kibo.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Something over a sticker, centred in [x] and [y], fractions of its sides. */
internal data class StickerLayer(
    val content: Content,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val sizePct: Int = 100,
    /** In degrees, clockwise. */
    val angle: Float = 0f,
    val opacityPct: Int = 100,
    val timing: Timing = Timing(),
    /** Null if it stays where it is. */
    val travel: Travel? = null,
    val shade: StickerShade? = null
) {
    sealed interface Content {
        /** Whether no part of it goes past the edges of the sticker: 0 and 1 are then against them. */
        val staysInside: Boolean

        /** Whether it is not the same all the time. */
        val moves: Boolean get() = false

        /** The one it is made with, if any. */
        val picture: LayerPicture? get() = null

        /** What is left of it without its [picture]; null for nothing. */
        fun withoutPicture(): Content? = this

        /** The same one, for something else to draw it at the same time. */
        fun forAnotherThread(): Content = this

        fun lay(width: Float, height: Float, sizePct: Int): Laid
    }

    /** A [Content] made for a sticker of a size: the same for all the frames of one that moves. */
    interface Laid {
        val width: Float
        val height: Float
        /** How far from it [drawAround] goes. */
        val padding: Float

        /**
         * As it is [ms] after it came on, with its middle at the origin. [entrance] is only for those that go through what
         * is in it, piece after piece, of which [shown] is there: 1 for all.
         */
        fun draw(canvas: Canvas, ms: Int, entrance: Entrance, shown: Float)

        /** Whether a point, from its middle, is on it or [slack] off. */
        fun has(x: Float, y: Float, slack: Float) = abs(x) <= width / 2 + slack && abs(y) <= height / 2 + slack

        /** The box that holds it, with the same middle. */
        fun drawAround(canvas: Canvas, paint: Paint) {
            val right = width / 2 + padding
            val bottom = height / 2 + padding / 2
            canvas.drawRoundRect(-right, -bottom, right, bottom, padding, padding, paint)
        }
    }

    /** One of the [steps] of a sticker that moves, each [stepMs] long. */
    class Moment(val step: Int, val steps: Int, val stepMs: Int)

    /** [usualMs] is how long it takes unless the user says so. */
    enum class Entrance(val label: Int, val usualMs: Int = 400) {
        NONE(R.string.entrance_none),
        FADE(R.string.entrance_fade),
        GROW(R.string.entrance_grow),
        SLIDE(R.string.entrance_slide),
        SPIN(R.string.entrance_spin),
        /** As if a finger was drawing it: only for a [StickerDrawing]. */
        TRACE(R.string.entrance_trace, usualMs = 2_000),
        /** A letter at a time, or a word: only for a [StickerText]. */
        TYPE(R.string.entrance_type, usualMs = 1_600),
        WORDS(R.string.entrance_words, usualMs = 1_600),
        WAVE(R.string.entrance_wave, usualMs = 1_200);

        fun suits(content: Content) = when (this) {
            TRACE -> content is StickerDrawing
            TYPE, WORDS, WAVE -> content is StickerText && !content.isEmoji
            else -> true
        }
    }

    /** When it is seen, in hundredths of what the sticker lasts, so that it holds as that changes. */
    data class Timing(
        val fromPct: Int = 0,
        val lengthPct: Int = 100,
        val entrance: Entrance = Entrance.NONE,
        val leavesToo: Boolean = false,
        val entranceMs: Int = entrance.usualMs
    ) {
        val isAlways get() = fromPct == 0 && lengthPct == 100 && entrance == Entrance.NONE

        /** With another one, as long as the user wants them. */
        fun entering(entrance: Entrance) =
            copy(entrance = entrance, entranceMs = if (entranceMs == this.entrance.usualMs) entrance.usualMs else entranceMs)

        private fun stepAt(pct: Int, moment: Moment) = (moment.steps * pct / 100f).roundToInt()

        private fun firstStep(moment: Moment) = stepAt(fromPct, moment).coerceAtMost(moment.steps - 1)

        // Of a short sticker so small a part may be less than a step: it is seen for one.
        private fun endStep(moment: Moment) = stepAt(minOf(fromPct + lengthPct, 100), moment).coerceAtLeast(firstStep(moment) + 1)

        /** How much of the time it is seen for is gone: 0 at its first step, 1 at the last. */
        fun passedAt(moment: Moment): Float {
            val from = firstStep(moment)
            return ((moment.step - from) / (endStep(moment) - 1 - from).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        }

        /** For how long it has been there. */
        fun agedAt(moment: Moment) = (moment.step - firstStep(moment)) * moment.stepMs

        /** From 0, not there, to 1, all there. */
        fun shownAt(moment: Moment): Float {
            val from = firstStep(moment)
            val to = endStep(moment)
            if (moment.step !in from until to) return 0f
            if (entrance == Entrance.NONE) return 1f
            // For the rest of the time it is all there.
            val longest = if (leavesToo) (to - from - 1) / 2 else (to - from) * 3 / 4
            val length = minOf(entranceMs / moment.stepMs, longest) + 1f
            val entered = (moment.step - from + 1) / length
            return minOf(entered, if (leavesToo) (to - moment.step) / length else 1f, 1f)
        }
    }

    /** [change] made to where it arrives, for what moves it by where it is. */
    fun atArrival(change: StickerLayer.() -> StickerLayer): StickerLayer {
        val travel = travel ?: return change()
        val changed = copy(x = travel.x, y = travel.y).change()
        return changed.copy(x = x, y = y, travel = travel.copy(x = changed.x, y = changed.y))
    }

    fun resized(pct: Float) = copy(sizePct = pct.roundToInt().coerceIn(SIZES_PCT))

    fun turned(degrees: Float) = copy(angle = (angle + degrees + 540).mod(360f) - 180)

    /** From where it is seen, which may be further in than it was put. */
    fun moved(dx: Float, dy: Float, width: Float, height: Float): StickerLayer {
        val (centerX, centerY) = center(width, height)
        return copy(x = ((centerX + dx) / width).coerceIn(0f, 1f), y = ((centerY + dy) / height).coerceIn(0f, 1f))
    }

    /** Straight and in the middle, if it was left almost so. */
    fun settled(width: Float, height: Float): StickerLayer {
        val (centerX, centerY) = center(width, height)
        val right = (angle / 90).roundToInt() * 90f
        return copy(
            x = if (abs(centerX / width - 0.5f) < 0.02f) 0.5f else x,
            y = if (abs(centerY / height - 0.5f) < 0.02f) 0.5f else y,
            angle = if (abs(angle - right) < 4) right else angle
        )
    }

    private var laid: Laid? = null
    private var laidWidth = 0f
    private var laidHeight = 0f

    private fun lay(width: Float, height: Float): Laid {
        laid?.let { if (laidWidth == width && laidHeight == height) return it }
        laidWidth = width
        laidHeight = height
        return content.lay(width, height, sizePct).also { laid = it }
    }

    /** Where the middle of it is, on a sticker of that size: where it starts from, if it travels. */
    fun center(width: Float, height: Float) = center(width, height, x, y)

    fun arrival(width: Float, height: Float) = center(width, height, travel?.x ?: x, travel?.y ?: y)

    /** Once [passed] of the time it is seen for is gone, from 0 to 1. */
    fun centerAt(width: Float, height: Float, passed: Float): Pair<Float, Float> {
        val start = center(width, height)
        return travel?.at(passed, start, arrival(width, height)) ?: start
    }

    private fun center(width: Float, height: Float, x: Float, y: Float): Pair<Float, Float> {
        if (!content.staysInside) return x * width to y * height
        val laid = lay(width, height)
        val margin = marginOf(width, height)
        fun within(center: Float, length: Float, size: Float): Float {
            val half = minOf(size / 2 + margin, length / 2)
            return center.coerceIn(half, length - half)
        }
        val turned = angle * PI.toFloat() / 180
        val across = abs(cos(turned))
        val up = abs(sin(turned))
        return within(x * width, width, laid.width * across + laid.height * up) to
            within(y * height, height, laid.height * across + laid.width * up)
    }

    /** Whether a finger there, on a sticker of that size, is on it when it is at [center]: [slack] pixels off is still so. */
    fun isUnder(
        touchX: Float,
        touchY: Float,
        width: Float,
        height: Float,
        slack: Float,
        center: Pair<Float, Float> = center(width, height)
    ): Boolean {
        val laid = lay(width, height)
        val (centerX, centerY) = center
        val turned = -angle * PI.toFloat() / 180
        val dx = touchX - centerX
        val dy = touchY - centerY
        return laid.has(dx * cos(turned) - dy * sin(turned), dx * sin(turned) + dy * cos(turned), slack)
    }

    /** Where a finger bends it, when it is at [center]: over it, or under it where there is no room. */
    fun handle(width: Float, height: Float, center: Pair<Float, Float>): Pair<Float, Float> {
        val laid = lay(width, height)
        val margin = marginOf(width, height)
        val reach = laid.height / 2 + laid.padding / 2
        val turned = angle * PI.toFloat() / 180
        val (centerX, centerY) = center
        val side = if (centerY - cos(turned) * reach < margin) -1 else 1
        // A sticker may be too thin for its margins.
        fun within(at: Float, length: Float) = at.coerceIn(minOf(margin, length / 2), maxOf(length - margin, length / 2))
        return within(centerX + side * sin(turned) * reach, width) to within(centerY - side * cos(turned) * reach, height)
    }

    /** As it is at a [moment] of a sticker that moves; whole without one. */
    fun draw(canvas: Canvas, width: Float, height: Float, moment: Moment? = null) {
        val shown = if (moment == null) 1f else timing.shownAt(moment)
        if (shown == 0f) return
        val laid = lay(width, height)
        val (centerX, centerY) = if (moment == null) center(width, height) else centerAt(width, height, timing.passedAt(moment))
        val left = 1 - shown
        // Fast at first, and slower as it gets there.
        val far = left * left * left
        val saved = canvas.save()
        canvas.translate(centerX, centerY)
        when (timing.entrance) {
            Entrance.NONE, Entrance.FADE, Entrance.TRACE, Entrance.TYPE, Entrance.WORDS, Entrance.WAVE -> Unit
            // A little larger than it is, before it settles.
            Entrance.GROW -> (1 - 2.7f * far + 1.7f * left * left).let { canvas.scale(it, it) }
            // From below the sticker.
            Entrance.SLIDE -> canvas.translate(0f, far * (height - centerY + maxOf(laid.width, laid.height) / 2))
            Entrance.SPIN -> {
                canvas.rotate(-360 * far)
                canvas.scale(1 - far, 1 - far)
            }
        }
        canvas.rotate(angle)
        val opacity = opacityPct / 100f * (if (timing.entrance == Entrance.FADE) shown else 1f)
        if (opacity < 1) canvas.saveLayerAlpha(null, (opacity * 255).roundToInt())
        fun drawContent(canvas: Canvas) = laid.draw(canvas, if (moment == null) 0 else timing.agedAt(moment), timing.entrance, shown)
        if (shade == null) drawContent(canvas) else {
            // Letters on their way in go past the box that holds them.
            val right = laid.width / 2 + laid.padding * 2
            val bottom = laid.height / 2 + laid.padding * 2
            shade.draw(canvas, RectF(-right, -bottom, right, bottom), sqrt(width * height) * 0.3f, angle, ::drawContent)
        }
        canvas.restoreToCount(saved)
    }

    /** A line around it, to show that it is the one picked. */
    fun drawFrame(canvas: Canvas, width: Float, height: Float, line: Paint) {
        val (centerX, centerY) = center(width, height)
        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(angle)
        lay(width, height).drawAround(canvas, line)
        canvas.restore()
    }

    companion object {
        val SIZES_PCT = 30..400

        /** What is left free along the edges of a sticker. */
        fun marginOf(width: Float, height: Float) = sqrt(width * height) * 0.03f
    }
}

/** A picture over a sticker, a video or another sticker: [design] has its shape, its border and how it is turned. */
internal data class StickerPhoto(
    override val picture: LayerPicture,
    val kind: Kind,
    val design: StickerDesign = StickerDesign.PLAIN,
    /** 0 to keep one that moves still. */
    val speedPct: Int = 100
) : StickerLayer.Content {
    enum class Kind(val label: Int) {
        PHOTO(R.string.layer_photo),
        VIDEO(R.string.layer_video),
        STICKER(R.string.layer_sticker)
    }

    override val staysInside get() = false
    override fun withoutPicture() = null
    override val moves get() = speedPct > 0 && picture.durationMs > 0

    override fun forAnotherThread() = copy(picture = picture.copy())

    override fun lay(width: Float, height: Float, sizePct: Int): StickerLayer.Laid {
        val side = sqrt(width * height) * 0.45f * sizePct / 100
        val (wide, tall) = design.size(picture.width, picture.height, side.roundToInt().coerceAtLeast(1))
        return object : StickerLayer.Laid {
            override val width = wide.toFloat()
            override val height = tall.toFloat()
            override val padding = side * 0.04f

            override fun draw(canvas: Canvas, ms: Int, entrance: StickerLayer.Entrance, shown: Float) {
                canvas.translate(-this.width / 2, -this.height / 2)
                design.draw(canvas, this.width, this.height, picture.at(ms * speedPct / 100))
            }
        }
    }
}
