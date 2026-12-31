package com.iannox.kibo.stickers.whatsapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.media.openMedia
import com.iannox.kibo.stickers.AnimatedWebp
import com.iannox.kibo.stickers.SoundFit
import com.iannox.kibo.stickers.StickerSound
import com.iannox.kibo.stickers.StickerSounds
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.Stickers.toBytes
import com.iannox.kibo.stickers.WebpFrame
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import java.io.File
import java.io.IOException

/** Turns stickers into files as WhatsApp asks: one that is not as it should be has the whole pack refused. */
internal object WhatsAppFiles {
    private const val SIDE_PX = Stickers.SIDE_PX
    private const val TRAY_PX = 96
    private const val MAX_STILL_BYTES = 100_000
    private const val MAX_MOVING_BYTES = 500_000
    private const val MAX_SOUND_BYTES = 256_000
    private const val MIN_FRAME_MS = 8
    private const val MAX_MS = 10_000

    /** A little less than it takes: what encodes a sound goes on for some instants after it. */
    private const val MAX_SOUND_MS = 9_900

    /** How long each frame lasts and how good it is, tried in turn until all of them are small enough. */
    private val TRIES = listOf(80 to 80, 80 to 60, 80 to 40, 80 to 25, 120 to 30, 160 to 30, 240 to 20, 480 to 10, 1000 to 5)

    /** After this many frames it can be told whether all of them will be too much. */
    private const val TELLING_FRAMES = 8

    /** [sticker] for a pack of those that move or for one of those that do not: WhatsApp has no mixed ones. Not for the main thread. */
    fun picture(context: Context, sticker: File, amongMoving: Boolean, withSound: Boolean): ByteArray {
        val bytes = sticker.readBytes()
        val picture = MovingPicture.open(bytes)
        if (picture.durationMs == 0) {
            val still = still(bytes, picture)
            return if (amongMoving) heldStill(still) else still
        }
        if (!amongMoving) return Stickers.still(drawn(picture, SIDE_PX), StickerDesign.PLAIN)
        val video = StickerSounds.of(sticker)
        // Beside its sound it goes on for as long as that.
        val soundMs = if (withSound && video.exists()) durationMs(context, Uri.fromFile(video), "video/") else 0
        if (soundMs <= picture.durationMs + 2 * StickerClip.STEP_MS && isTaken(bytes)) return bytes
        return moving(picture, maxOf(soundMs, picture.durationMs).coerceAtMost(MAX_MS))
    }

    fun tray(sticker: File): ByteArray =
        drawn(MovingPicture.open(sticker.readBytes()), TRAY_PX).toBytes(Bitmap.CompressFormat.PNG, 100)

    /** Only the sound of the [video] beside a sticker. False if WhatsApp would not take it. Not for the main thread. */
    fun writeSound(context: Context, video: File, file: File): Boolean {
        val heard = context.openMedia(Uri.fromFile(video)).use { StickerSound.read(it, 0, MAX_MS) } ?: return false
        val lastsMs = minOf(heard.lengthMs, MAX_SOUND_MS)
        // With one channel it is as light as WhatsApp would like.
        StickerSound.write(file, StickerSound.Heard(SoundFit(cutsLonger = true).fill(oneChannel(heard), lastsMs), 1))
        file.writeBytes(withoutEdits(file.readBytes()))
        return file.length() <= MAX_SOUND_BYTES
    }

    private fun oneChannel(heard: StickerSound.Heard): StickerSound.Heard {
        val channels = heard.channels
        if (channels == 1) return heard
        return StickerSound.Heard(ShortArray(heard.samples.size / channels) { i ->
            ((0 until channels).sumOf { heard.samples[i * channels + it].toInt() } / channels).toShort()
        }, 1)
    }

    /**
     * [mp4] with the lists of edits of its tracks, which WhatsApp refuses, marked as empty room: taken away, everything
     * after them would be in another place than the file says.
     */
    fun withoutEdits(mp4: ByteArray): ByteArray {
        val result = mp4.copyOf()
        fun number(at: Int) = (0..3).fold(0) { sum, i -> sum shl 8 or (result[at + i].toInt() and 0xFF) }
        fun look(from: Int, to: Int) {
            var at = from
            while (at + 8 <= to) {
                val size = number(at)
                // The last one may go on to the end of the file; one with its size elsewhere has only samples.
                val end = if (size == 0) to else at + size
                if (size == 1 || end < at + 8 || end > to) return
                when (String(result, at + 4, 4, Charsets.US_ASCII)) {
                    "moov", "trak" -> look(at + 8, end)
                    "edts" -> "free".toByteArray().copyInto(result, at + 4)
                }
                at = end
            }
        }
        look(0, result.size)
        return result
    }

    private fun still(bytes: ByteArray, picture: MovingPicture): ByteArray {
        val bitmap = picture.still ?: drawn(picture, SIDE_PX)
        val isTaken = bytes.size in 12..MAX_STILL_BYTES && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" &&
            bitmap.width == SIDE_PX && bitmap.height == SIDE_PX
        return if (isTaken) bytes else Stickers.still(bitmap, StickerDesign.PLAIN)
    }

    /** One that moves only by name: its other frame has nothing in it. */
    private fun heldStill(still: ByteArray): ByteArray {
        val nothing = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).toBytes(Bitmap.CompressFormat.WEBP_LOSSLESS, 0)
        return AnimatedWebp.write(SIDE_PX, SIDE_PX, listOf(
            WebpFrame(0, 0, SIDE_PX, SIDE_PX, 1000, blends = false, vanishes = false, still),
            WebpFrame(0, 0, 2, 2, 1000, blends = true, vanishes = false, nothing)
        ))
    }

    /** Whether WhatsApp takes a WebP that moves as it is. */
    internal fun isTaken(bytes: ByteArray): Boolean {
        val webp = if (bytes.size <= MAX_MOVING_BYTES) AnimatedWebp.read(bytes) else null
        return webp != null && webp.width == SIDE_PX && webp.height == SIDE_PX && webp.frames.size > 1 &&
            webp.frames.all { it.durationMs >= MIN_FRAME_MS } && webp.frames.sumOf { it.durationMs } <= MAX_MS
    }

    private fun moving(picture: MovingPicture, lastsMs: Int): ByteArray =
        TRIES.firstNotNullOfOrNull { (stepMs, quality) -> moving(picture, lastsMs, stepMs, quality) } ?: throw IOException("Too large")

    /** Null if it gets too large. */
    private fun moving(picture: MovingPicture, lastsMs: Int, stepMs: Int, quality: Int): ByteArray? {
        val count = (lastsMs / stepMs).coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(SIDE_PX, SIDE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val frames = ArrayList<WebpFrame>()
        var before: IntArray? = null
        var now = IntArray(SIDE_PX * SIDE_PX)
        var bytes = 0L
        for (i in 0 until count) {
            bitmap.eraseColor(0)
            canvas.drawInMiddle(picture, i * stepMs)
            bitmap.getPixels(now, 0, SIDE_PX, 0, 0, SIDE_PX, SIDE_PX)
            val place = changed(before, now, SIDE_PX)
            if (place == null) {
                frames[frames.lastIndex] = frames.last().run { lasting(durationMs + stepMs) }
                continue
            }
            val part = Bitmap.createBitmap(now, place.top * SIDE_PX + place.left, SIDE_PX, place.width(), place.height(), Bitmap.Config.ARGB_8888)
                .toBytes(Bitmap.CompressFormat.WEBP_LOSSY, quality)
            frames += WebpFrame(place.left, place.top, place.width(), place.height(), stepMs, blends = false, vanishes = false, part)
            bytes += part.size
            // The first one is always whole, and tells little of the others.
            val expected = if (i < TELLING_FRAMES) bytes else frames[0].picture.size + (bytes - frames[0].picture.size) * (count - 1) / i
            if (bytes > MAX_MOVING_BYTES || expected > MAX_MOVING_BYTES * 5 / 4) return null
            val free = before ?: IntArray(now.size)
            before = now
            now = free
        }
        if (frames.size == 1) return heldStill(frames[0].picture).takeIf { it.size <= MAX_MOVING_BYTES }
        return AnimatedWebp.write(SIDE_PX, SIDE_PX, frames).takeIf { it.size <= MAX_MOVING_BYTES }
    }

    /** Where two pictures [wide] pixels wide differ, null for nowhere. A frame can only start at an even place. */
    internal fun changed(before: IntArray?, now: IntArray, wide: Int): Rect? {
        val tall = now.size / wide
        if (before == null) return Rect(0, 0, wide, tall)
        var left = wide
        var right = -1
        var top = -1
        var bottom = -1
        for (y in 0 until tall) {
            val row = y * wide
            val first = (0 until wide).firstOrNull { before[row + it] != now[row + it] } ?: continue
            val last = (wide - 1 downTo first).first { before[row + it] != now[row + it] }
            left = minOf(left, first)
            right = maxOf(right, last)
            if (top == -1) top = y
            bottom = y
        }
        return if (top == -1) null else Rect(left and 1.inv(), top and 1.inv(), right + 1, bottom + 1)
    }

    private fun drawn(picture: MovingPicture, sidePx: Int): Bitmap =
        Bitmap.createBitmap(sidePx, sidePx, Bitmap.Config.ARGB_8888).also { Canvas(it).drawInMiddle(picture, 0) }

    /** All of it, as large as it can be. */
    private fun Canvas.drawInMiddle(picture: MovingPicture, ms: Int) {
        val scale = width / maxOf(picture.width, picture.height).toFloat()
        save()
        translate((width - picture.width * scale) / 2, (height - picture.height * scale) / 2)
        scale(scale, scale)
        picture.draw(this, ms)
        restore()
    }
}
