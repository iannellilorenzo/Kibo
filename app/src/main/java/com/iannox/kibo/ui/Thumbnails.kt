package com.iannox.kibo.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.util.concurrent.Executors

/** Small copies of images, each as [decode] makes it of its name, up to [kept] of them, read off the main thread and kept while this lives. */
internal class Thumbnails private constructor(private val decode: (String) -> Bitmap?, kept: Int) {
    /** Of the files in [folder]. Of tall ones only the middle, if the views they are for are [wide][forWideViews] and crop them anyway. */
    constructor(folder: File, kept: Int, forWideViews: Boolean = false) : this({ small(File(folder, it), forWideViews) }, kept)

    /** Of what [read] gives, small enough to be in the memory whole. */
    constructor(kept: Int, read: (String) -> ByteArray?) : this({ name -> orNull { read(name)?.let(::small) } }, kept)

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

    private companion object {
        const val MAX_SIDE_PX = 480

        fun small(file: File, forWideViews: Boolean): Bitmap? {
            if (!file.exists()) return null
            return orNull {
                // A huge picture may be too much for the memory.
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, size)
                // By its height, joined screenshots would have next to no width left.
                val isTall = forWideViews && size.outHeight > size.outWidth
                val whole = BitmapFactory.decodeFile(file.absolutePath, size.reduced(isTall))
                if (whole == null || !isTall || whole.height <= whole.width) return whole
                Bitmap.createBitmap(whole, 0, (whole.height - whole.width) / 2, whole.width, whole.width).also { whole.recycle() }
            }
        }

        fun small(picture: ByteArray): Bitmap? {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(picture, 0, picture.size, size)
            return BitmapFactory.decodeByteArray(picture, 0, picture.size, size.reduced(isTall = false))
        }

        /** To read a picture of this size no larger than it takes. */
        private fun BitmapFactory.Options.reduced(isTall: Boolean): BitmapFactory.Options {
            var sample = 1
            while (outWidth / sample > MAX_SIDE_PX || !isTall && outHeight / sample > MAX_SIDE_PX) sample *= 2
            return BitmapFactory.Options().apply { inSampleSize = sample }
        }

        val decoder = Executors.newSingleThreadExecutor { r ->
            Thread(r, "kibo-thumbnails").apply { isDaemon = true }
        }
    }
}
