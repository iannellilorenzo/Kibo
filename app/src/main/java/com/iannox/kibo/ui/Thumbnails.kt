package com.iannox.kibo.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.util.concurrent.Executors

/**
 * Small copies of the images in [folder], up to [kept] of them, read off the main thread and kept while the keyboard lives.
 * Of tall ones only the middle, if the views they are for are [wide][forWideViews] and crop them anyway.
 */
internal class Thumbnails(private val folder: File, kept: Int, private val forWideViews: Boolean = false) {
    private val mainThread = Handler(Looper.getMainLooper())
    private val cache = LruCache<String, Bitmap>(kept)

    /** A screenshot takes tens of milliseconds to decode: the first time, [view] fills in a moment later. */
    fun show(fileName: String, view: ImageView) {
        view.tag = fileName
        val cached = cache.get(fileName)
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }
        decoder.execute {
            if (view.tag != fileName) return@execute
            // A rebuilt list asks again for what it was still waiting for.
            val bitmap = cache.get(fileName)
                ?: decode(fileName)?.also { cache.put(fileName, it) }
                ?: return@execute
            mainThread.post { if (view.tag == fileName) view.setImageBitmap(bitmap) }
        }
    }

    /** What [view] still waits for would keep waiting those that came after it. */
    fun forget(view: ImageView) {
        view.tag = null
    }

    private fun decode(fileName: String): Bitmap? {
        val file = File(folder, fileName)
        if (!file.exists()) return null
        return orNull {
            // A huge picture may be too much for the memory.
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, size)
            var sample = 1
            // By its height, joined screenshots would have next to no width left.
            val isTall = forWideViews && size.outHeight > size.outWidth
            while (size.outWidth / sample > MAX_SIDE_PX || !isTall && size.outHeight / sample > MAX_SIDE_PX) sample *= 2
            val whole = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            if (whole == null || !isTall || whole.height <= whole.width) return whole
            Bitmap.createBitmap(whole, 0, (whole.height - whole.width) / 2, whole.width, whole.width).also { whole.recycle() }
        }
    }

    private companion object {
        const val MAX_SIDE_PX = 480
        val decoder = Executors.newSingleThreadExecutor { r ->
            Thread(r, "kibo-thumbnails").apply { isDaemon = true }
        }
    }
}
