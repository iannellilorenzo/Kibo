package com.iannox.kibo

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What is made of a picture to have a sticker. */
internal class StickerDesign(
    val cut: StickerCut = StickerCut.Whole,
    /** How wide the white around it is, of the sticker's side. */
    private val borderPct: Int = 0,
    private val caption: StickerCaption? = null
) {
    /** How wide what [cut] keeps is in a sticker [side] pixels wide: the border goes around it. */
    fun cutSide(side: Float) = side - 2 * borderWidth(side)

    private fun borderWidth(side: Float) = side * borderPct / 100

    /** A sticker [side] pixels wide and tall. */
    fun draw(canvas: Canvas, side: Float, picture: Bitmap) {
        val border = borderWidth(side)
        val area = cut.area(picture.width, picture.height)
        val scale = cutSide(side) / area.side
        val place = Matrix().apply {
            setScale(scale, scale)
            postTranslate(side / 2 - area.centerX * scale, side / 2 - area.centerY * scale)
        }
        val shape = cut.path(picture.width, picture.height).apply { transform(place) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(place) }
        if (border > 0) {
            // Its own shape in white, moved all around: it also follows a picture with see-through parts.
            paint.colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            for (i in 0 until BORDER_STEPS) {
                val angle = 2 * PI.toFloat() * i / BORDER_STEPS
                canvas.save()
                canvas.translate(border * cos(angle), border * sin(angle))
                canvas.drawPath(shape, paint)
                canvas.restore()
            }
            paint.colorFilter = null
        }
        canvas.drawPath(shape, paint)
        caption?.draw(canvas, side)
    }

    private companion object {
        const val BORDER_STEPS = 32
    }
}
