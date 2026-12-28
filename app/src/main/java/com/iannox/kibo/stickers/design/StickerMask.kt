package com.iannox.kibo.stickers.design

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** What a finger took away from a picture, and what it put back, one [Rub] after the other. */
internal class StickerMask private constructor(
    val rubs: List<Rub>,
    /** Whether the sticker is only as large as what is left. */
    val trims: Boolean,
    private val raster: Raster
) {
    constructor(rubs: List<Rub> = emptyList(), trims: Boolean = true) : this(rubs, trims, Raster(rubs, null))

    /** [stroke] is in thousandths of the longer side of the picture, before it is turned. */
    class Rub(val stroke: Stroke, val restores: Boolean, val softPct: Int) {
        fun draw(canvas: Canvas) = stroke.drawWith(canvas, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            val soft = stroke.width * softPct / 100
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            // The blur goes both ways: thinner, the line still ends where the finger does.
            strokeWidth = stroke.width - soft / 2
            if (soft > 0) maskFilter = BlurMaskFilter(soft / 4, BlurMaskFilter.Blur.NORMAL)
            xfermode = PorterDuffXfermode(if (restores) PorterDuff.Mode.SRC_OVER else PorterDuff.Mode.DST_OUT)
        })
    }

    /** A part of a picture, in fractions of its sides. */
    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        /** The same part, once the picture is turned. */
        fun turned(turn: StickerTurn): Box {
            var box = this
            repeat(turn.quarters) { box = Box(1 - box.bottom, box.left, 1 - box.top, box.right) }
            return if (turn.mirrored) box.copy(left = 1 - box.right, right = 1 - box.left) else box
        }

        fun area(width: Int, height: Int) = StickerCut.Area(
            (left + right) / 2 * width, (top + bottom) / 2 * height, ((right - left) * width).coerceAtLeast(1f), ((bottom - top) * height).coerceAtLeast(1f)
        )
    }

    val isEmpty get() = rubs.isEmpty()

    operator fun plus(rub: Rub) = (rubs + rub).let { StickerMask(it, trims, Raster(it, raster)) }
    fun undone() = StickerMask(rubs.dropLast(1), trims)
    fun trimming(trims: Boolean) = StickerMask(rubs, trims, raster)

    /** The same one, for another thread to draw while a finger goes on. */
    fun copy() = if (isEmpty) this else StickerMask(rubs.map { Rub(it.stroke.copy(), it.restores, it.softPct) }, trims)

    /** Opaque where a picture of that size is kept, which [place] puts where it is drawn. */
    fun shader(width: Int, height: Int, place: Matrix): Shader {
        val kept = raster.at(width, height)
        return BitmapShader(kept, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(width / kept.width.toFloat(), height / kept.height.toFloat())
                postConcat(place)
            })
        }
    }

    /** What holds all that is left of a picture of that size; null if nothing is, or if it is not to be [trims]med. */
    fun box(width: Int, height: Int) = if (trims && !isEmpty) raster.box(width, height) else null

    // As a part of a design, which may be the same as another.
    override fun equals(other: Any?) = other is StickerMask && other.rubs == rubs && (other.trims == trims || isEmpty)
    override fun hashCode() = rubs.hashCode()

    /** The [rubs] made into pixels, a line at a time: [before] has all of them but the last. */
    private class Raster(private val rubs: List<Rub>, private var before: Raster?) {
        private var settled: Bitmap? = null
        private var kept: Bitmap? = null
        /** Of the last line, those already in [kept]: a finger may be going on with it. */
        private var points = 0
        private var box: Box? = null

        @Synchronized
        fun at(width: Int, height: Int): Bitmap {
            val scale = SIDE_PX / maxOf(width, height)
            val wide = (width * scale).roundToInt().coerceAtLeast(1)
            val tall = (height * scale).roundToInt().coerceAtLeast(1)
            fun Bitmap.fits() = this.width == wide && this.height == tall
            fun Bitmap.rub(rub: Rub) = rub.draw(Canvas(this).apply { scale(SIDE_PX / 1000, SIDE_PX / 1000) })
            val last = rubs.last()
            val size = last.stroke.xs.size
            kept?.let { if (it.fits() && points == size) return it }
            val under = settled?.takeIf(Bitmap::fits) ?: (before?.takeIf { it.rubs.isNotEmpty() }?.at(width, height) ?: blank(wide, tall).also { all ->
                all.eraseColor(0xFF000000.toInt())
                for (rub in rubs.dropLast(1)) all.rub(rub)
            }).also {
                settled = it
                before = null
            }
            val now = kept?.takeIf(Bitmap::fits) ?: blank(wide, tall).also { kept = it }
            // Alone, not even SRC would replace what is there: pixels that are only alpha are drawn as the edges of a shape.
            now.eraseColor(0)
            Canvas(now).drawBitmap(under, 0f, 0f, null)
            now.rub(last)
            points = size
            box = null
            return now
        }

        @Synchronized
        fun box(width: Int, height: Int): Box? {
            val kept = at(width, height)
            return box ?: boxOf(kept).also { box = it }
        }

        private fun blank(width: Int, height: Int) = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)

        private fun boxOf(kept: Bitmap): Box? {
            val row = kept.rowBytes
            val alphas = ByteArray(row * kept.height).also { kept.copyPixelsToBuffer(ByteBuffer.wrap(it)) }
            return boxOf(alphas, row, kept.width, kept.height)
        }
    }

    companion object {
        private const val SIDE_PX = 1024f
        val SOFT_PCT = 0..100
        /** Fainter than this, no one would see what is left. */
        private const val SEEN = 24

        /** Takes away all there is: only what is put back then stays. */
        fun everything() = Rub(Stroke(0, 4_000f).apply { add(500f, 500f) }, restores = false, softPct = 0)

        /** What holds all that can be seen, of rows of [row] bytes; null if nothing can. */
        fun boxOf(alphas: ByteArray, row: Int, width: Int, height: Int): Box? {
            var left = width
            var right = -1
            var top = height
            var bottom = -1
            for (y in 0 until height) for (x in 0 until width) if (alphas[y * row + x].toInt() and 0xFF > SEEN) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                bottom = y
            }
            return if (right < 0) null
            else Box(left / width.toFloat(), top / height.toFloat(), (right + 1) / width.toFloat(), (bottom + 1) / height.toFloat())
        }
    }
}
