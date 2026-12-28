package com.iannox.kibo.stickers.design

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.iannox.kibo.R
import com.iannox.kibo.ui.withAlpha
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What gives depth to a picture, or to something over it. */
internal data class StickerShade(
    val kind: Kind,
    val color: Int = kind.color,
    /** Where the shadow falls, clockwise: 0 to the right, 90 below. The light comes from the other side. */
    val degrees: Int = 45,
    /** How far it falls, or how deep the relief is. As [softPct], in hundredths of what [draw] is told. */
    val distancePct: Int = kind.distancePct,
    val softPct: Int = kind.softPct,
    val strengthPct: Int = kind.strengthPct
) {
    /** With the looks each has at first. */
    enum class Kind(val label: Int, val color: Int, val distancePct: Int, val softPct: Int, val strengthPct: Int) {
        SHADOW(R.string.shade_shadow, Color.BLACK, 6, 8, 60),
        GLOW(R.string.shade_glow, 0xFFFFEB3B.toInt(), 0, 14, 90),
        /** Lighter on one side and darker on the other, inside its edges. */
        RELIEF(R.string.shade_relief, Color.WHITE, 5, 4, 70)
    }

    private fun across(unit: Float) = unit * distancePct / 100 * cos(degrees * PI.toFloat() / 180)
    private fun down(unit: Float) = unit * distancePct / 100 * sin(degrees * PI.toFloat() / 180)

    /** The room it takes on each side of what it is given to. */
    fun insets(unit: Float): StickerFrame.Insets {
        if (kind == Kind.RELIEF) return StickerFrame.NO_INSETS
        val soft = unit * softPct / 100
        val across = across(unit)
        val down = down(unit)
        return StickerFrame.Insets(
            (soft - across).coerceAtLeast(0f), (soft - down).coerceAtLeast(0f), (soft + across).coerceAtLeast(0f), (soft + down).coerceAtLeast(0f)
        )
    }

    /** Draws what [draw] does, inside [box], with its shade. The canvas is [turned] by so many degrees, and the light is not. */
    fun draw(canvas: Canvas, box: RectF, unit: Float, turned: Float = 0f, draw: (Canvas) -> Unit) {
        fun drawIt() {
            val saved = canvas.save()
            draw(canvas)
            canvas.restoreToCount(saved)
        }
        if (box.isEmpty) return drawIt()
        val soft = unit * softPct / 100
        val straight = copy(degrees = degrees - turned.roundToInt())
        val across = straight.across(unit)
        val down = straight.down(unit)
        val area = RectF(box).apply { inset(-2 * soft - 2, -2 * soft - 2) }
        // Too soft for its pixels to be told apart.
        val scale = minOf(1f, MASK_SIDE / maxOf(area.width(), area.height()))
        val place = Matrix()
        val mask = maskOf(area, scale, soft * scale, place, draw)

        fun drawMask(byX: Float, byY: Float, paint: Paint) =
            canvas.drawBitmap(mask, Matrix(place).apply { postTranslate(byX, byY) }, paint)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = this@StickerShade.color
            alpha = strengthPct * 255 / 100
        }
        when (kind) {
            Kind.SHADOW -> drawMask(across, down, paint)
            // Once would be too faint around thin letters.
            Kind.GLOW -> repeat(2) { drawMask(0f, 0f, paint) }
            Kind.RELIEF -> {
                canvas.saveLayer(null, null)
                drawIt()
                val within = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
                val out = Paint(paint).apply {
                    alpha = 255
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                }
                // What is left of it once moved away from an edge is that edge.
                fun drawEdge(color: Int, byX: Float, byY: Float) {
                    canvas.saveLayer(null, within)
                    canvas.drawColor(withAlpha(color, paint.alpha))
                    drawMask(byX, byY, out)
                    canvas.restore()
                }
                drawEdge(Color.BLACK, -across, -down)
                drawEdge(color, across, down)
                canvas.restore()
            }
        }
        if (kind != Kind.RELIEF) drawIt()
    }

    /** The outline of what [draw] draws in [area], as soft as [blur], with the [place] it goes to. */
    private fun maskOf(area: RectF, scale: Float, blur: Float, place: Matrix, draw: (Canvas) -> Unit): Bitmap {
        fun pixels(length: Float) = (length * scale).roundToInt().coerceAtLeast(1)
        val shape = Bitmap.createBitmap(pixels(area.width()), pixels(area.height()), Bitmap.Config.ARGB_8888)
        draw(Canvas(shape).apply {
            scale(scale, scale)
            translate(-area.left, -area.top)
        })
        val offset = IntArray(2)
        val soft = if (blur < 0.5f) null else Paint().apply { maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) }
        return shape.extractAlpha(soft, offset).also {
            shape.recycle()
            place.setTranslate(offset[0].toFloat(), offset[1].toFloat())
            place.postScale(1 / scale, 1 / scale)
            place.postTranslate(area.left, area.top)
        }
    }

    companion object {
        private const val MASK_SIDE = 512f
        val DISTANCES_PCT = 0..30
        val SOFT_PCT = 0..30
        val STRENGTHS_PCT = 10..100
    }
}
