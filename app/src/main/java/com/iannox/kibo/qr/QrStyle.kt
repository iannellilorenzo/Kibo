package com.iannox.kibo.qr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.ui.contrast
import com.iannox.kibo.ui.readableOn
import java.io.File
import java.io.IOException

/** How a [QrCode] is drawn. */
internal data class QrStyle(val ink: Int = Color.BLACK, val paper: Int = Color.WHITE, val isRound: Boolean = false, val center: Center? = null) {
    /** What covers the middle of the code. */
    sealed interface Center {
        class Emoji(val emoji: String) : Center
        class Photo(val picture: Bitmap) : Center
    }

    /** With an edge as light as the paper, whatever the keyboard's theme: readers need it. */
    fun toBitmap(code: QrCode, sidePx: Int): Bitmap = Bitmap.createBitmap(sidePx, sidePx, Bitmap.Config.ARGB_8888).also { bitmap ->
        // Whole pixels for each module, or some would be larger than others.
        val module = (sidePx / (code.size + 2 * QUIET)).coerceAtLeast(1).toFloat()
        val edge = (sidePx - code.size * module) / 2
        bitmap.eraseColor(paper)
        val canvas = Canvas(bitmap).apply { translate(edge, edge) }
        val inked = Paint(if (isRound) Paint.ANTI_ALIAS_FLAG else 0).apply { color = ink }
        val covered = if (center == null) 0 else code.coverable
        val middle = (code.size - covered) / 2 until (code.size + covered) / 2
        for (y in 0 until code.size) for (x in 0 until code.size) when {
            !code.isDark(x, y) || x in middle && y in middle -> Unit
            !isRound -> canvas.drawRect(x * module, y * module, (x + 1) * module, (y + 1) * module, inked)
            !isFinder(x, y, code.size) -> canvas.drawCircle((x + 0.5f) * module, (y + 0.5f) * module, module * DOT, inked)
        }
        if (isRound) for ((x, y) in listOf(0 to 0, code.size - FINDER to 0, 0 to code.size - FINDER)) {
            drawFinder(canvas, (x + FINDER / 2f) * module, (y + FINDER / 2f) * module, module, inked)
        }
        if (covered > 0) drawCenter(canvas, code.size * module / 2, (covered - 0.6f) * module / 2)
    }

    /** In dots, readers would not find the corners. */
    private fun drawFinder(canvas: Canvas, x: Float, y: Float, module: Float, inked: Paint) {
        val light = Paint(inked).apply { color = paper }
        for ((side, paint) in listOf(7 to inked, 5 to light, 3 to inked)) {
            val half = side * module / 2
            canvas.drawRoundRect(x - half, y - half, x + half, y + half, half * 0.55f, half * 0.55f, paint)
        }
    }

    private fun drawCenter(canvas: Canvas, middle: Float, half: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val place = RectF(middle - half, middle - half, middle + half, middle + half)
        when (center) {
            is Center.Photo -> {
                canvas.save()
                canvas.clipPath(Path().apply { addRoundRect(place, half * 0.35f, half * 0.35f, Path.Direction.CW) })
                canvas.drawBitmap(center.picture, null, place, paint)
                canvas.restore()
            }
            is Center.Emoji -> {
                // By what is seen of it: fonts leave different edges around an emoji.
                paint.textSize = half * 2
                val seen = Rect().also { paint.getTextBounds(center.emoji, 0, center.emoji.length, it) }
                paint.textSize *= half * 2 / maxOf(seen.width(), seen.height(), 1)
                paint.getTextBounds(center.emoji, 0, center.emoji.length, seen)
                canvas.drawText(center.emoji, middle - seen.exactCenterX(), middle - seen.exactCenterY(), paint)
            }
            null -> Unit
        }
    }

    companion object {
        private const val QUIET = 4
        private const val FINDER = 7
        private const val DOT = 0.47f
        private const val PHOTO_PX = 320
        private const val PHOTO_PREFIX = "qr_photo_"
        /** Between ink and paper, by WCAG: a camera in poor light needs more than the eye. */
        private const val MIN_CONTRAST = 4.5f

        private val INKS = listOf(
            Color.BLACK, 0xFF37474F.toInt(), 0xFF1A237E.toInt(), 0xFF0D47A1.toInt(), 0xFF004D40.toInt(), 0xFF1B5E20.toInt(),
            0xFF4A148C.toInt(), 0xFF880E4F.toInt(), 0xFFB71C1C.toInt(), 0xFF4E342E.toInt()
        )
        private val PAPERS = listOf(
            Color.WHITE, 0xFFFFF8E1.toInt(), 0xFFFFF3B0.toInt(), 0xFFFFE0E6.toInt(), 0xFFDDEEFF.toInt(), 0xFFDFF5E1.toInt(), 0xFFEDE3FF.toInt()
        )

        /** Always dark on light, as many readers see nothing in the opposite. The user's [recent] colors are there if they are dark enough. */
        fun inks(recent: List<Int>) = (INKS + recent.filter { ink -> PAPERS.all { isDarkOn(ink, it) } }).distinct()

        fun papers(recent: List<Int>) = (PAPERS + recent.filter { paper -> INKS.all { isDarkOn(it, paper) } }).distinct()

        private fun isDarkOn(ink: Int, paper: Int) = readableOn(paper) == Color.BLACK && contrast(ink, paper) >= MIN_CONTRAST

        private fun isFinder(x: Int, y: Int, size: Int) =
            x < FINDER && y < FINDER || x >= size - FINDER && y < FINDER || x < FINDER && y >= size - FINDER

        /** The one the user made. */
        fun current(context: Context) = QrStyle(
            KiboPrefs.QR_INK.get(context), KiboPrefs.QR_PAPER.get(context), KiboPrefs.QR_ROUND.get(context), center(context)
        )

        private fun folder(context: Context) = context.createDeviceProtectedStorageContext().filesDir

        private fun center(context: Context): Center? {
            val center = KiboPrefs.getQrCenter(context)
            return when {
                center.isEmpty() -> null
                // Settings that come from another phone name a photo that is not here.
                center.startsWith(PHOTO_PREFIX) -> BitmapFactory.decodeFile(File(folder(context), center).path)?.let(Center::Photo)
                else -> Center.Emoji(center)
            }
        }

        /** An [emoji], or nothing. */
        fun setCenter(context: Context, emoji: String) {
            KiboPrefs.setQrCenter(context, emoji)
            deletePhotos(context, except = null)
        }

        /** The middle of [photo], as large as it fits in a square. Not for the main thread. */
        @Throws(IOException::class)
        fun setCenter(context: Context, photo: Uri) {
            val whole = Stickers.preview(context, photo, PHOTO_PX * 2).bitmap
            val side = minOf(whole.width, whole.height)
            val square = Bitmap.createBitmap(whole, (whole.width - side) / 2, (whole.height - side) / 2, side, side)
            val file = File(folder(context), "$PHOTO_PREFIX${KiboPrefs.nextId()}.webp")
            file.writeBytes(Stickers.webp(Bitmap.createScaledBitmap(square, PHOTO_PX, PHOTO_PX, true)))
            KiboPrefs.setQrCenter(context, file.name)
            deletePhotos(context, except = file.name)
        }

        private fun deletePhotos(context: Context, except: String?) {
            folder(context).listFiles { file -> file.name.startsWith(PHOTO_PREFIX) && file.name != except }?.forEach { it.delete() }
        }
    }
}
