package com.iannox.kibo.media

import android.graphics.Bitmap
import android.graphics.Canvas
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerLayer

/** Pictures of one size that follow each other every [stepMs]. What is not even half opaque is see-through. */
internal class Frames(val width: Int, val height: Int, val stepMs: Int, val pixels: List<IntArray>)

/** Makes the frames of a sticker [sidePx] on its longer side, each of a picture of the same size: [count] of them. */
internal class FrameMaker(private val design: StickerDesign, private val clip: StickerClip, private val sidePx: Int, private val count: Int) {
    private var sticker: Bitmap? = null
    private val made = ArrayList<IntArray>(count)
    /** Those of the way back, where what is over the picture is at another moment. */
    private val returning = if (goesTwice(design, clip)) ArrayList<IntArray>(count) else made

    /** The next one. [isNew] unless the picture is the one before. */
    fun add(picture: Bitmap, isNew: Boolean) {
        val n = made.size
        val step = if (clip.order == StickerClip.Order.BACKWARD) count - 1 - n else n
        made += if (isNew || design.overMoves) draw(picture, step) else made.last()
        if (returning !== made) returning += draw(picture, clip.steps(count) - n)
    }

    private fun draw(picture: Bitmap, step: Int): IntArray {
        val sticker = sticker ?: design.size(picture.width, picture.height, sidePx)
            .let { (width, height) -> Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }.also { sticker = it }
        sticker.eraseColor(0)
        val moment = StickerLayer.Moment(step, clip.steps(count), clip.stepMs)
        design.draw(Canvas(sticker), sticker.width.toFloat(), sticker.height.toFloat(), picture, moment)
        return IntArray(sticker.width * sticker.height).also { sticker.getPixels(it, 0, sticker.width, 0, 0, sticker.width, sticker.height) }
    }

    /** All of them, as the clip wants them. */
    fun frames(): Frames = sticker!!.let { Frames(it.width, it.height, clip.stepMs, clip.inOrder(made, returning)) }

    companion object {
        /** Whether each picture takes two frames. */
        fun goesTwice(design: StickerDesign, clip: StickerClip) = design.overMoves && clip.order == StickerClip.Order.BOTH_WAYS
    }
}
