package com.iannox.kibo

import android.app.WallpaperColors
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.sqrt

/** The photos of [OwnThemes], copied where the keyboard can read them before the phone is unlocked. */
internal object ThemePhotos {
    // As large as a keyboard gets on the phones it runs on.
    private const val WIDTH_PX = 1080
    private const val HEIGHT_PX = 900
    private const val MAX_PIXELS = 8_000_000f

    private var loaded: Pair<Long, Bitmap>? = null

    private fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "theme_photos")

    private fun file(context: Context, photo: Long) = File(folder(context), "$photo.jpg")

    fun save(context: Context, uri: Uri) = save(context, ImageDecoder.createSource(context.contentResolver, uri))

    fun save(context: Context, picture: ByteArray) = save(context, ImageDecoder.createSource(ByteBuffer.wrap(picture)))

    /** Copies the picture in [source], no larger than it needs to be. Returns its number. Not for the main thread. */
    private fun save(context: Context, source: ImageDecoder.Source): Long {
        val picture = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            val filling = maxOf(WIDTH_PX / size.width.toFloat(), HEIGHT_PX / size.height.toFloat())
            // A long strip of a picture is huge even when it just fills the keyboard.
            val scale = minOf(filling, sqrt(MAX_PIXELS / size.width / size.height))
            if (scale < 1) {
                decoder.setTargetSize((size.width * scale).toInt().coerceAtLeast(1), (size.height * scale).toInt().coerceAtLeast(1))
            }
        }
        val photo = System.currentTimeMillis()
        val file = file(context, photo)
        file.parentFile?.mkdirs()
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return photo
    }

    fun read(context: Context, photo: Long): ByteArray? = if (exists(context, photo)) file(context, photo).readBytes() else null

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
        val kept = photos.map { file(context, it) }
        folder(context).listFiles()?.forEach { if (it !in kept) it.delete() }
    }
}

/** [photo] filling the keyboard under a [veil] that keeps what is over it readable. */
internal class PhotoBackdrop(private val photo: Bitmap, private val veil: Int, private val position: Float) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val target = RectF()

    override fun draw(canvas: Canvas) {
        val scale = maxOf(bounds.width() / photo.width.toFloat(), bounds.height() / photo.height.toFloat())
        val width = photo.width * scale
        val height = photo.height * scale
        // One of the two is as large as the keyboard, and does not move.
        val left = bounds.left + (bounds.width() - width) * position
        val top = bounds.top + (bounds.height() - height) * position
        target.set(left, top, left + width, top + height)
        val saved = canvas.save()
        canvas.clipRect(bounds)
        canvas.drawBitmap(photo, null, target, paint)
        canvas.drawColor(veil)
        canvas.restoreToCount(saved)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
