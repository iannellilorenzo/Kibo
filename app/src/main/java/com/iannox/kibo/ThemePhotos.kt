package com.iannox.kibo

import android.app.WallpaperColors
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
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

    private fun save(context: Context, picture: Bitmap, motion: ByteArray?): Long {
        val photo = System.currentTimeMillis()
        folder(context).mkdirs()
        // First, for the photo never to be seen without it.
        if (motion != null) motionFile(context, photo).writeBytes(motion)
        file(context, photo).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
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

    fun moves(context: Context, photo: Long) = photo != 0L && motionFile(context, photo).exists()

    /** Null if it does not move. Not for the main thread. */
    fun loadMotion(context: Context, photo: Long): AnimatedImageDrawable? = try {
        if (moves(context, photo)) ImageDecoder.decodeDrawable(ImageDecoder.createSource(motionFile(context, photo))) as? AnimatedImageDrawable else null
    } catch (_: Throwable) {
        // Even without memory for it: the keyboard has to open, and would try again each time.
        null
    }

    fun exists(context: Context, photo: Long) = photo != 0L && file(context, photo).exists()

    @Synchronized
    fun load(context: Context, photo: Long): Bitmap? {
        loaded?.let { (number, bitmap) -> if (number == photo) return bitmap }
        return try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file(context, photo))).also { loaded = photo to it }
        } catch (_: Exception) {
            null
        }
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

    @Synchronized
    fun keepOnly(context: Context, photos: List<Long>) {
        if (loaded?.first !in photos) loaded = null
        val kept = photos.flatMap { listOf(file(context, it), motionFile(context, it)) }
        folder(context).listFiles()?.forEach { if (it !in kept) it.delete() }
    }
}

/** [still] filling the keyboard, or what moves in its place, under a veil that keeps what is over it readable. */
internal class PhotoBackdrop(private val context: Context, private val still: Bitmap, look: KeyboardPalette.Photo) : Drawable(), Drawable.Callback {
    var look = look
        private set
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var motion: AnimatedImageDrawable? = null
    private var isLoading = false

    init {
        // The view it goes under tells when it is seen: until then there is nothing to load.
        setVisible(false, false)
    }

    /** The same photo, seen another way. */
    fun change(look: KeyboardPalette.Photo) {
        this.look = look
        updateMotion()
        invalidateSelf()
    }

    /** Starts it or stops it, as the settings and the battery now want. */
    private fun updateMotion() {
        val motion = motion
        when {
            !isVisible || !ThemeMotion.isOn(context) -> motion?.stop()
            motion != null -> motion.start()
            !isLoading && ThemePhotos.moves(context, look.number) -> load()
        }
    }

    /** The photo stands still until then. */
    private fun load() {
        isLoading = true
        Thread {
            val loaded = ThemePhotos.loadMotion(context, look.number) ?: return@Thread
            Handler(Looper.getMainLooper()).post {
                loaded.callback = this
                loaded.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                loaded.setBounds(0, 0, loaded.intrinsicWidth, loaded.intrinsicHeight)
                motion = loaded
                updateMotion()
                invalidateSelf()
            }
        }.start()
    }

    // Told as the keyboard opens and closes.
    override fun setVisible(visible: Boolean, restart: Boolean) = super.setVisible(visible, restart).also { if (it) updateMotion() }

    override fun draw(canvas: Canvas) {
        val motion = motion
        val wide = motion?.intrinsicWidth ?: still.width
        val tall = motion?.intrinsicHeight ?: still.height
        val scale = maxOf(bounds.width() / wide.toFloat(), bounds.height() / tall.toFloat())
        val saved = canvas.save()
        canvas.clipRect(bounds)
        // One of its sides is as long as the keyboard's, and does not move.
        canvas.translate(bounds.left + (bounds.width() - wide * scale) * look.position, bounds.top + (bounds.height() - tall * scale) * look.position)
        canvas.scale(scale, scale)
        if (motion != null) {
            // Where a GIF has nothing to show there is the color of the theme.
            canvas.drawColor(opaque(look.veil))
            motion.draw(canvas)
        } else {
            canvas.drawBitmap(still, 0f, 0f, paint)
        }
        canvas.restoreToCount(saved)
        paint.color = look.veil
        canvas.drawRect(bounds, paint)
        paint.color = Color.BLACK
    }

    override fun invalidateDrawable(who: Drawable) = invalidateSelf()
    override fun scheduleDrawable(who: Drawable, what: Runnable, at: Long) = scheduleSelf(what, at)
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
