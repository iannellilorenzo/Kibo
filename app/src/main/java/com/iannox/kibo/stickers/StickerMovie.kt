package com.iannox.kibo.stickers

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.iannox.kibo.stickers.design.MovingPicture
import kotlin.math.roundToInt

/** A sticker as a video shows it: on white, and of a size encoders take. */
internal class StickerMovie(private val picture: MovingPicture) {
    // They refuse the smallest ones.
    private val scale = minOf(maxOf(1f, 128f / minOf(picture.width, picture.height)), Stickers.SIDE_PX / maxOf(picture.width, picture.height).toFloat())
    val width = codecSide(picture.width * scale)
    val height = codecSide(picture.height * scale)
    private val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap).apply { scale(width / picture.width.toFloat(), height / picture.height.toFloat()) }
    private val pixels = IntArray(width * height)

    /** Good until the next call. */
    fun at(ms: Int): IntArray {
        bitmap.eraseColor(Color.WHITE)
        picture.draw(canvas, ms)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return pixels
    }
}

/** Encoders work by squares of 16 pixels. */
private fun codecSide(px: Float) = (px / 16).roundToInt().coerceAtLeast(1) * 16
