package com.iannox.kibo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import java.io.IOException
import kotlin.math.roundToInt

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

/** A frame of an [AnimatedWebp], whose [picture] is a WebP by itself. */
internal class WebpFrame(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val durationMs: Int,
    /** Over what is there, instead of in its place. */
    val blends: Boolean,
    /** Its place is empty again once its time is over. */
    val vanishes: Boolean,
    val picture: ByteArray
)

/** The frames of a WebP that moves, which Android only plays. */
internal class AnimatedWebp private constructor(val width: Int, val height: Int, val frames: List<WebpFrame>) {
    private val ends = IntArray(frames.size).also { ends ->
        var end = 0
        for ((i, frame) in frames.withIndex()) {
            // Read as browsers do: a time too short to be meant.
            end += if (frame.durationMs <= 10) 100 else frame.durationMs
            ends[i] = end
        }
    }
    val durationMs = ends.last()

    fun frameAt(ms: Int) = ends.indexOfFirst { ms < it }.let { if (it == -1) ends.lastIndex else it }

    companion object {
        /** Null if it is anything else. */
        fun read(bytes: ByteArray): AnimatedWebp? {
            if (bytes.size < 12 || bytes.name(0) != "RIFF" || bytes.name(8) != "WEBP") return null
            var width = 0
            var height = 0
            val frames = ArrayList<WebpFrame>()
            bytes.forEachChunk(12, bytes.size) { name, start, end ->
                if (name == "VP8X" && end - start >= 10) {
                    width = bytes.number(start + 4) + 1
                    height = bytes.number(start + 7) + 1
                } else if (name == "ANMF" && end - start > 16) {
                    val flags = bytes[start + 15].toInt()
                    val frameWidth = bytes.number(start + 6) + 1
                    val frameHeight = bytes.number(start + 9) + 1
                    frames += WebpFrame(
                        bytes.number(start) * 2, bytes.number(start + 3) * 2, frameWidth, frameHeight, bytes.number(start + 12),
                        blends = flags and 2 == 0, vanishes = flags and 1 != 0,
                        picture = pictureOf(bytes, start + 16, end, frameWidth, frameHeight)
                    )
                }
            }
            return if (width == 0 || frames.isEmpty()) null else AnimatedWebp(width, height, frames)
        }

        /** What a frame holds, between [start] and [end], as a file of its own. */
        private fun pictureOf(bytes: ByteArray, start: Int, end: Int, width: Int, height: Int): ByteArray {
            var hasAlpha = false
            bytes.forEachChunk(start, end) { name, _, _ -> if (name == "ALPH") hasAlpha = true }
            // Kept apart from the colors, the alpha is only read if the header tells of it.
            val header = if (!hasAlpha) ByteArray(0) else
                "VP8X".toByteArray() + littleEndian(10, 4) + byteArrayOf(0x10, 0, 0, 0) + littleEndian(width - 1, 3) + littleEndian(height - 1, 3)
            return "RIFF".toByteArray() + littleEndian(4 + header.size + end - start, 4) + "WEBP".toByteArray() + header + bytes.copyOfRange(start, end)
        }

        private inline fun ByteArray.forEachChunk(from: Int, to: Int, action: (name: String, start: Int, end: Int) -> Unit) {
            var at = from
            while (at + 8 <= to) {
                val size = number(at + 4) or (this[at + 7].toInt() shl 24)
                if (size < 0 || size > to - at - 8) return
                action(name(at), at + 8, at + 8 + size)
                at += 8 + size + (size and 1)
            }
        }

        private fun ByteArray.name(at: Int) = String(this, at, 4, Charsets.US_ASCII)

        /** Of three bytes, the smallest first. */
        private fun ByteArray.number(at: Int) = (0..2).sumOf { (this[at + it].toInt() and 0xFF) shl (8 * it) }

        private fun littleEndian(value: Int, bytes: Int) = ByteArray(bytes) { (value shr (8 * it)).toByte() }
    }
}
