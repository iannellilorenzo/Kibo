package com.iannox.kibo

import android.graphics.Bitmap
import android.graphics.Canvas

/** Pictures of one size that follow each other every [stepMs]. What is not even half opaque is see-through. */
internal class Frames(val width: Int, val height: Int, val stepMs: Int, val pixels: List<IntArray>)

/** Makes the frames of a sticker [sidePx] on its longer side, each of a picture of the same size. */
internal class FrameMaker(private val design: StickerDesign, private val clip: StickerClip, private val sidePx: Int) {
    private var sticker: Bitmap? = null

    fun make(picture: Bitmap): IntArray {
        val sticker = sticker ?: design.size(picture.width, picture.height, sidePx)
            .let { (width, height) -> Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }.also { sticker = it }
        sticker.eraseColor(0)
        design.draw(Canvas(sticker), sticker.width.toFloat(), sticker.height.toFloat(), picture)
        return IntArray(sticker.width * sticker.height).also { sticker.getPixels(it, 0, sticker.width, 0, 0, sticker.width, sticker.height) }
    }

    /** All of those made, as [clip] wants them. */
    fun frames(made: List<IntArray>): Frames = sticker!!.let { Frames(it.width, it.height, clip.stepMs, clip.inOrder(made)) }
}
