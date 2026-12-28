package com.iannox.kibo.stickers.design

import android.graphics.Bitmap
import android.graphics.Canvas

/** What a [StickerPhoto] shows, read from the bytes of a [file] once it is needed. */
internal class LayerPicture(val file: ByteArray) {
    private val source by lazy { MovingPicture.open(file) }
    private val scale by lazy { minOf(1f, MAX_PX / maxOf(source.width, source.height)) }
    private val frame by lazy { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
    private var frameMs = -1

    val width get() = scaled(source.width)
    val height get() = scaled(source.height)

    /** 0 if it does not move. */
    val durationMs get() = source.durationMs

    private fun scaled(px: Int) = (px * scale).toInt().coerceAtLeast(1)

    /** Whether there is something to show, which it is slow to find out. Not for the main thread. */
    fun canBeRead() = try {
        at(0)
        true
    } catch (_: Throwable) {
        // Broken, or too large even for the memory.
        false
    }

    /** Good until the next call. */
    fun at(ms: Int): Bitmap {
        source.still?.let { return it }
        val wanted = ms % source.durationMs.coerceAtLeast(1)
        if (wanted != frameMs) {
            frameMs = wanted
            frame.eraseColor(0)
            source.draw(Canvas(frame).apply { scale(scale, scale) }, wanted)
        }
        return frame
    }

    /** The same one, for another thread to draw. */
    fun copy() = LayerPicture(file)

    companion object {
        /** It rarely fills the sticker it is over. */
        const val MAX_PX = 768f
    }
}
