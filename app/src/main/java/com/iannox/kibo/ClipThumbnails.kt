package com.iannox.kibo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.util.concurrent.Executors

/** Small copies of the copied images, read off the main thread and kept while the keyboard lives. */
internal class ClipThumbnails(private val context: Context) {
    private val mainThread = Handler(Looper.getMainLooper())
    private val cache = LruCache<String, Bitmap>(KiboPrefs.CLIPBOARD_MAX_ITEMS.max)

    /** A screenshot takes tens of milliseconds to decode: the first time, [view] fills in a moment later. */
    fun show(fileName: String, view: ImageView) {
        val cached = cache.get(fileName)
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }
        decoder.execute {
            // A rebuilt list asks again for what it was still waiting for.
            val bitmap = cache.get(fileName)
                ?: decode(fileName)?.also { cache.put(fileName, it) }
                ?: return@execute
            mainThread.post { view.setImageBitmap(bitmap) }
        }
    }

    private fun decode(fileName: String): Bitmap? {
        val file = File(KiboClipboardProvider.getImagesDir(context), fileName)
        if (!file.exists()) return null
        return try {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, size)
            var sample = 1
            while (size.outWidth / sample > MAX_SIDE_PX || size.outHeight / sample > MAX_SIDE_PX) sample *= 2
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: Throwable) {
            // Running out of memory on a huge image included.
            null
        }
    }

    private companion object {
        const val MAX_SIDE_PX = 480
        val decoder = Executors.newSingleThreadExecutor { r ->
            Thread(r, "kibo-thumbnails").apply { isDaemon = true }
        }
    }
}
