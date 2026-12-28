package com.iannox.kibo.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import java.io.IOException

/** Makes a GIF of a video, or of a picture that moves. */
internal object MovingGif {
    const val MAX_BYTES = 5 * 1024 * 1024
    // Of a video brought closer, more would only slow it down.
    private const val MAX_FRAME_PX = 1280

    /**
     * Its frames, and the GIF of them: as large, among [sidesPx], as the memory and [MAX_BYTES] allow. The last of
     * them may take up to [lastMaxBytes]. Not for the main thread.
     */
    fun of(
        context: Context,
        source: Uri,
        design: StickerDesign,
        clip: StickerClip,
        sidesPx: List<Int>,
        lastMaxBytes: Int = MAX_BYTES,
        onProgress: (Float) -> Unit = {}
    ): Pair<Frames, ByteArray> {
        if (!Stickers.isVideo(context, source)) return of(Stickers.moving(context, source), design, clip, sidesPx, lastMaxBytes, onProgress)
        val format = context.openMedia(source).use { file ->
            MediaExtractor().use {
                it.setDataSource(file)
                it.select("video/")
            }
        } ?: throw IOException("No video")
        val count = clip.count(format.getLong(MediaFormat.KEY_DURATION, 0) / 1000)
        val wide = format.getInteger(MediaFormat.KEY_WIDTH)
        val tall = format.getInteger(MediaFormat.KEY_HEIGHT)
        return context.openMedia(source).use { video ->
            smallest(sidesPx, lastMaxBytes, { bytesOf(design, clip, wide, tall, it, count) }) { side ->
                val maker = FrameMaker(design, clip, side, count)
                VideoReader.read(video, clip, { w, h -> design.sourceSide(w, h, side).coerceAtMost(MAX_FRAME_PX) }, onProgress, maker::add)
                maker.frames()
            }
        }
    }

    fun of(
        moving: MovingPicture,
        design: StickerDesign,
        clip: StickerClip,
        sidesPx: List<Int>,
        lastMaxBytes: Int = MAX_BYTES,
        onProgress: (Float) -> Unit = {}
    ): Pair<Frames, ByteArray> {
        val count = clip.count(moving.availableMs.toLong())
        return smallest(sidesPx, lastMaxBytes, { bytesOf(design, clip, moving.width, moving.height, it, count) }) { side ->
            framesOf(moving, design, clip, side, count, onProgress)
        }
    }

    private fun bytesOf(design: StickerDesign, clip: StickerClip, width: Int, height: Int, sidePx: Int, count: Int): Long {
        val (wide, tall) = design.size(width, height, sidePx)
        return 4L * wide * tall * count * (if (FrameMaker.goesTwice(design, clip)) 2 else 1)
    }

    private fun smallest(sidesPx: List<Int>, lastMaxBytes: Int, bytesFor: (sidePx: Int) -> Long, make: (sidePx: Int) -> Frames): Pair<Frames, ByteArray> {
        // The keyboard lives in the same memory.
        val room = Runtime.getRuntime().maxMemory() / 3
        for (side in sidesPx) {
            val isLast = side == sidesPx.last()
            if (!isLast && bytesFor(side) > room) continue
            try {
                val frames = make(side)
                val gif = GifWriter.write(frames)
                if (gif.size <= (if (isLast) lastMaxBytes else MAX_BYTES)) return frames to gif
            } catch (e: OutOfMemoryError) {
                if (isLast) throw e
            }
        }
        throw IOException("Too large")
    }

    private fun framesOf(moving: MovingPicture, design: StickerDesign, clip: StickerClip, sidePx: Int, count: Int, onProgress: (Float) -> Unit): Frames {
        val bitmap = Bitmap.createBitmap(moving.width, moving.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val maker = FrameMaker(design, clip, sidePx, count)
        for (i in 0 until count) {
            val isNew = i == 0 || moving.still == null
            if (isNew) {
                bitmap.eraseColor(0)
                moving.draw(canvas, clip.sourceMs(i))
            }
            maker.add(bitmap, isNew)
            onProgress((i + 1f) / count)
        }
        return maker.frames()
    }
}
