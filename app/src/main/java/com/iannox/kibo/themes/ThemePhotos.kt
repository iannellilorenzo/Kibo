package com.iannox.kibo.themes

import android.app.WallpaperColors
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import com.iannox.kibo.media.MovingGif
import com.iannox.kibo.media.writeWhole
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.ui.orNull
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.sqrt

/** The photos of [OwnThemes], copied where the keyboard can read them before the phone is unlocked. */
internal object ThemePhotos {
    // As large as a keyboard gets on the phones it runs on.
    private const val WIDTH_PX = 1080
    private const val HEIGHT_PX = 900
    private const val MAX_PIXELS = 8_000_000f
    private val MOTION_SIDES_PX = listOf(800, 640, 480, 360, 240)

    private var loaded: Pair<Long, Bitmap>? = null
    /** Saved for a theme that does not have them yet: no one else may take them for left over. */
    private val onTheirWay = HashSet<Long>()

    private fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "theme_photos")

    private fun file(context: Context, photo: Long) = File(folder(context), "$photo.jpg")

    /** What moves in a photo that does, a GIF or a WebP. */
    private fun motionFile(context: Context, photo: Long) = File(folder(context), "$photo.motion")

    /** Copies what is at [uri], of a video only the [clip]. Returns its number. Not for the main thread. */
    fun save(context: Context, uri: Uri, clip: StickerClip = StickerClip(lengthMs = StickerClip.ALL_MS)): Long {
        if (Stickers.isVideo(context, uri)) {
            val (frames, gif) = toGif(context, uri, clip)
            return save(context, Bitmap.createBitmap(frames.pixels[0], frames.width, frames.height, Bitmap.Config.ARGB_8888), gif)
        }
        var moves = false
        val picture = read(ImageDecoder.createSource(context.contentResolver, uri)) { moves = Stickers.movesAs(it) != null }
        val motion = try {
            if (moves) Stickers.readAnimated(context, uri).let { if (canPlay(it)) it else toGif(context, uri, clip).second } else null
        } catch (_: IOException) {
            // Too large to move: it stands still.
            null
        }
        return save(context, picture, motion)
    }

    private fun toGif(context: Context, uri: Uri, clip: StickerClip) = try {
        MovingGif.of(context, uri, StickerDesign.PLAIN, clip, MOTION_SIDES_PX)
    } catch (e: OutOfMemoryError) {
        throw IOException(e)
    }

    /** One that came with a theme, and its [motion] if it has any. */
    fun save(context: Context, picture: ByteArray, motion: ByteArray?) =
        save(context, read(ImageDecoder.createSource(ByteBuffer.wrap(picture))), motion?.takeIf(::canPlay))

    /** Whether it moves, and is not too heavy to do it for as long as the keyboard is open. */
    private fun canPlay(motion: ByteArray): Boolean {
        if (motion.size > MovingGif.MAX_BYTES) return false
        var fits = false
        try {
            read(ImageDecoder.createSource(ByteBuffer.wrap(motion))) { info ->
                fits = Stickers.movesAs(info) != null && maxOf(info.size.width, info.size.height) <= WIDTH_PX
            }
        } catch (_: IOException) {
            return false
        }
        return fits
    }

    /** One that came with a backup, whose themes know it by its number. */
    fun restore(context: Context, photo: Long, picture: ByteArray, motion: ByteArray?) {
        if (motion != null && canPlay(motion)) motionFile(context, photo).writeWhole { it.write(motion) }
        file(context, photo).writeWhole { it.write(picture) }
    }

    private fun save(context: Context, picture: Bitmap, motion: ByteArray?): Long {
        // Several may be saved in a row.
        val photo = synchronized(this) {
            generateSequence(System.currentTimeMillis()) { it + 1 }.first { it !in onTheirWay && !exists(context, it) }.also(onTheirWay::add)
        }
        // First, for the photo never to be seen without it.
        if (motion != null) motionFile(context, photo).writeWhole { it.write(motion) }
        file(context, photo).writeWhole {
            if (!picture.compress(Bitmap.CompressFormat.JPEG, 90, it)) throw IOException("Photo not written")
        }
        return photo
    }

    /** No larger than it needs to be. */
    private fun read(source: ImageDecoder.Source, onInfo: (ImageDecoder.ImageInfo) -> Unit = {}): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            onInfo(info)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            val filling = maxOf(WIDTH_PX / size.width.toFloat(), HEIGHT_PX / size.height.toFloat())
            // A long strip of a picture is huge even when it just fills the keyboard.
            val scale = minOf(filling, sqrt(MAX_PIXELS / size.width / size.height))
            if (scale < 1) {
                decoder.setTargetSize((size.width * scale).toInt().coerceAtLeast(1), (size.height * scale).toInt().coerceAtLeast(1))
            }
        }

    fun read(context: Context, photo: Long): ByteArray? = if (exists(context, photo)) file(context, photo).readBytes() else null

    fun readMotion(context: Context, photo: Long): ByteArray? = if (moves(context, photo)) motionFile(context, photo).readBytes() else null

    /** 0 if it does not move. */
    fun motionBytes(context: Context, photo: Long): Long = motionFile(context, photo).length()

    fun moves(context: Context, photo: Long) = photo != 0L && motionFile(context, photo).exists()

    /** Null if it does not move. Not for the main thread. */
    fun loadMotion(context: Context, photo: Long): AnimatedImageDrawable? = orNull {
        // Even without memory for it: the keyboard has to open, and would try again each time.
        if (moves(context, photo)) ImageDecoder.decodeDrawable(ImageDecoder.createSource(motionFile(context, photo))) as? AnimatedImageDrawable else null
    }

    /** The same, for who draws each moment by itself. */
    fun loadFrames(context: Context, photo: Long): MovingPicture? = orNull {
        readMotion(context, photo)?.let(MovingPicture::open)
    }

    fun exists(context: Context, photo: Long) = photo != 0L && file(context, photo).exists()

    @Synchronized
    fun load(context: Context, photo: Long): Bitmap? {
        loaded?.let { (number, bitmap) -> if (number == photo) return bitmap }
        return orNull {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file(context, photo))).also { loaded = photo to it }
        }
    }

    /** A small one, to pick it from others. Not for the main thread. */
    fun thumbnail(context: Context, photo: Long): Bitmap? = orNull {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file(context, photo))) { decoder, _, _ -> decoder.setTargetSampleSize(4) }
    }

    /** Up to three colors that stand for the whole picture, the most common first. Not for the main thread. */
    fun mainColors(context: Context, photo: Long): List<Int> {
        val small = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file(context, photo))) { decoder, _, _ ->
            // Its pixels are read, which one kept by the graphics card does not allow.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(4)
        }
        val colors = WallpaperColors.fromBitmap(small)
        return listOfNotNull(colors.primaryColor, colors.secondaryColor, colors.tertiaryColor).map { it.toArgb() }
    }

    /** These have got to their themes. */
    @Synchronized
    fun arrived(photos: List<Long>) {
        onTheirWay -= photos.toSet()
    }

    @Synchronized
    fun keepOnly(context: Context, photos: List<Long>) {
        if (loaded?.first !in photos) loaded = null
        val kept = (photos + onTheirWay).flatMap { listOf(file(context, it), motionFile(context, it)) }
        folder(context).listFiles()?.forEach { if (it !in kept) it.delete() }
    }
}
