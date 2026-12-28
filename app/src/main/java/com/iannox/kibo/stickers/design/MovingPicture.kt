package com.iannox.kibo.stickers.design

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.iannox.kibo.media.Frames
import com.iannox.kibo.stickers.AnimatedWebp
import com.iannox.kibo.stickers.WebpFrame
import java.io.IOException

/** A picture at any moment of it: the only one, if it lasts nothing. */
internal class MovingPicture private constructor(
    val width: Int,
    val height: Int,
    val durationMs: Int,
    /** False if an earlier moment is slow to get to. */
    val goesBack: Boolean = true,
    /** The whole of it, if it does not move. */
    val still: Bitmap? = null,
    private val drawAt: (Canvas, Int) -> Unit
) {
    /** How much of it a sticker can take: one that does not move goes on for as long as asked. */
    val availableMs get() = if (durationMs > 0) durationMs else StickerClip.MAX_MS

    /** Starts over once it ends. */
    fun draw(canvas: Canvas, ms: Int) = drawAt(canvas, if (durationMs > 0) ms % durationMs else 0)

    companion object {
        private val SMOOTH = Paint(Paint.FILTER_BITMAP_FLAG)

        fun open(bytes: ByteArray): MovingPicture {
            val webp = AnimatedWebp.read(bytes)
            return when {
                webp != null -> of(webp)
                bytes.size > 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "GIF8" -> ofGif(bytes)
                else -> of(BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("Not a picture"))
            }
        }

        fun of(width: Int, height: Int, durationMs: Int, drawAt: (Canvas, Int) -> Unit) = MovingPicture(width, height, durationMs, drawAt = drawAt)

        fun of(still: Bitmap) = MovingPicture(still.width, still.height, 0, still = still) { canvas, _ -> canvas.drawBitmap(still, 0f, 0f, SMOOTH) }

        fun of(frames: Frames): MovingPicture {
            val frame = Bitmap.createBitmap(frames.width, frames.height, Bitmap.Config.ARGB_8888)
            return MovingPicture(frames.width, frames.height, frames.pixels.size * frames.stepMs) { canvas, ms ->
                frame.setPixels(frames.pixels[ms / frames.stepMs], 0, frames.width, 0, 0, frames.width, frames.height)
                canvas.drawBitmap(frame, 0f, 0f, SMOOTH)
            }
        }

        // Nothing newer tells what a GIF shows at a given moment.
        @Suppress("DEPRECATION")
        private fun ofGif(bytes: ByteArray): MovingPicture {
            val movie = Movie.decodeByteArray(bytes, 0, bytes.size)
            if (movie == null || movie.width() == 0) throw IOException("Not a GIF")
            return MovingPicture(movie.width(), movie.height(), movie.duration()) { canvas, ms ->
                movie.setTime(ms)
                movie.draw(canvas, 0f, 0f, SMOOTH)
            }
        }

        private fun of(webp: AnimatedWebp): MovingPicture {
            val screen = Bitmap.createBitmap(webp.width, webp.height, Bitmap.Config.ARGB_8888)
            val onScreen = Canvas(screen)
            val clear = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
            fun WebpFrame.place() = RectF(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())
            var shown = -1
            return MovingPicture(webp.width, webp.height, webp.durationMs, goesBack = false) { canvas, ms ->
                val wanted = webp.frameAt(ms)
                // Each frame goes over what the ones before it left.
                if (wanted < shown) shown = -1
                while (shown < wanted) {
                    if (shown == -1) screen.eraseColor(Color.TRANSPARENT)
                    else webp.frames[shown].let { if (it.vanishes) onScreen.drawRect(it.place(), clear) }
                    val next = webp.frames[++shown]
                    if (!next.blends) onScreen.drawRect(next.place(), clear)
                    BitmapFactory.decodeByteArray(next.picture, 0, next.picture.size)?.let { onScreen.drawBitmap(it, next.x.toFloat(), next.y.toFloat(), null) }
                }
                canvas.drawBitmap(screen, 0f, 0f, SMOOTH)
            }
        }
    }
}
