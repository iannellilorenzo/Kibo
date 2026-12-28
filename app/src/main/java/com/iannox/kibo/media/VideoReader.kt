package com.iannox.kibo.media

import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaExtractor
import android.media.MediaFormat
import com.iannox.kibo.stickers.design.StickerClip
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Takes the frames out of a video. */
internal object VideoReader {
    /**
     * Gives [use] each frame [clip] takes, in the order they have in the video, and whether it is a new one: the bitmap
     * is the same every time. [sideFor] tells how long the longer side of it has to be, for a video of that size. Not for the main thread.
     */
    fun read(
        video: AssetFileDescriptor,
        clip: StickerClip,
        sideFor: (width: Int, height: Int) -> Int,
        onProgress: (Float) -> Unit,
        use: (frame: Bitmap, isNew: Boolean) -> Unit
    ) = MediaExtractor().use { source ->
        source.setDataSource(video)
        val format = source.select("video/") ?: throw IOException("No video")
        source.seekTo(clip.fromMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatYUV420Flexible)
        // The colors of HDR would look washed out.
        if (format.getInteger(MediaFormat.KEY_COLOR_TRANSFER, 0) in HDR) {
            format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        val rotation = format.getInteger(MediaFormat.KEY_ROTATION, 0)
        MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).use { codec ->
            codec.configure(format, null, null, 0)
            val wanted = clip.count(format.getLong(MediaFormat.KEY_DURATION, Long.MAX_VALUE) / 1000)
            var given = 0
            fun isWantedBefore(timeUs: Long) = given < wanted && clip.sourceMs(given) * 1000L < timeUs
            lateinit var converter: FrameConverter
            codec.runThrough({ codec.feedFrom(source, it) }) { output, _, nextUs ->
                // Where nothing moves a video may have no new frame for seconds: each is on show until the next.
                if (isWantedBefore(nextUs)) {
                    val image = codec.getOutputImage(output) ?: throw IOException("Frame not readable")
                    if (given == 0) converter = FrameConverter(image, codec.getOutputFormat(output), rotation, sideFor)
                    val frame = converter.convert(image)
                    var isNew = true
                    while (isWantedBefore(nextUs)) {
                        use(frame, isNew)
                        isNew = false
                        given++
                    }
                    onProgress(given / wanted.toFloat())
                }
                given < wanted
            }
            if (given == 0) throw IOException("No frames")
        }
    }

    private val HDR = listOf(MediaFormat.COLOR_TRANSFER_ST2084, MediaFormat.COLOR_TRANSFER_HLG)
}

/** Turns the frames a decoder gives, all like the [first], upright, smaller and to plain colors. */
private class FrameConverter(first: Image, format: MediaFormat, rotation: Int, sideFor: (Int, Int) -> Int) {
    private val width: Int
    private val height: Int
    /** So many dots each way are averaged into one: with one only, small things would flicker. */
    private val dots: Int
    /** Where each dot across and down is read, in the frame as the decoder has it. */
    private val across: IntArray
    private val down: IntArray

    private val turned = rotation == 90 || rotation == 270
    private val isBt709 = format.getInteger(MediaFormat.KEY_COLOR_STANDARD, 0).let {
        if (it == 0) first.cropRect.height() >= 720 || first.cropRect.width() >= 1280 else it == MediaFormat.COLOR_STANDARD_BT709
    }
    private val isFullRange = format.getInteger(MediaFormat.KEY_COLOR_RANGE, 0) == MediaFormat.COLOR_RANGE_FULL
    private val planes = Array(3) { ByteArray(0) }
    private val pixels: IntArray
    private val bitmap: Bitmap

    init {
        val crop = first.cropRect
        val wide = if (turned) crop.height() else crop.width()
        val tall = if (turned) crop.width() else crop.height()
        val scale = minOf(1f, sideFor(wide, tall) / maxOf(wide, tall).toFloat())
        width = (wide * scale).roundToInt().coerceAtLeast(1)
        height = (tall * scale).roundToInt().coerceAtLeast(1)
        dots = ceil(1 / scale).toInt().coerceIn(1, 3)
        across = IntArray(width * dots) { ((it + 0.5f) * wide / (width * dots)).toInt().coerceIn(0, wide - 1) }
        down = IntArray(height * dots) { ((it + 0.5f) * tall / (height * dots)).toInt().coerceIn(0, tall - 1) }
        when (rotation) {
            90 -> across.mirror(wide)
            180 -> {
                across.mirror(wide)
                down.mirror(tall)
            }
            270 -> down.mirror(tall)
        }
        pixels = IntArray(width * height)
        bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false) }
        for (i in across.indices) across[i] += if (turned) crop.top else crop.left
        for (i in down.indices) down[i] += if (turned) crop.left else crop.top
    }

    private fun IntArray.mirror(side: Int) {
        for (i in indices) this[i] = side - 1 - this[i]
    }

    /** Good until the next call. */
    fun convert(image: Image): Bitmap {
        // Of 10 bits in two bytes, the last holds the 8 that count.
        val skip = if (image.format == ImageFormat.YCBCR_P010) 1 else 0
        fun offsets(plane: Image.Plane, half: Int, places: IntArray, alongRow: Boolean) =
            IntArray(places.size) { (places[it] shr half) * (if (alongRow) plane.pixelStride else plane.rowStride) }
        val (y, u, v) = image.planes
        for ((i, plane) in image.planes.withIndex()) {
            val size = plane.buffer.remaining()
            if (planes[i].size < size) planes[i] = ByteArray(size)
            plane.buffer.get(planes[i], 0, size)
        }
        val yAcross = offsets(y, 0, across, !turned)
        val yDown = offsets(y, 0, down, turned)
        val uAcross = offsets(u, 1, across, !turned)
        val uDown = offsets(u, 1, down, turned)
        val vAcross = offsets(v, 1, across, !turned)
        val vDown = offsets(v, 1, down, turned)
        val (ys, us, vs) = planes
        val middle = dots / 2
        for (row in 0 until height) for (column in 0 until width) {
            var light = 0
            for (j in 0 until dots) {
                val line = yDown[row * dots + j] + skip
                for (i in 0 until dots) light += ys[line + yAcross[column * dots + i]].toInt() and 0xFF
            }
            val blue = us[uDown[row * dots + middle] + uAcross[column * dots + middle] + skip].toInt() and 0xFF
            val red = vs[vDown[row * dots + middle] + vAcross[column * dots + middle] + skip].toInt() and 0xFF
            pixels[row * width + column] = colorOf(light / (dots * dots), blue - 128, red - 128)
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }

    private fun colorOf(light: Int, blue: Int, red: Int): Int {
        // In 1024ths. What is not of the full range goes from 16 to 235.
        val y = if (isFullRange) light * 1024 else (light - 16) * 1192
        val scale = if (isFullRange) 900 else 1024
        val r = y + red * (if (isBt709) 1836 else 1634) * scale / 1024
        val g = y - (blue * (if (isBt709) 218 else 401) + red * (if (isBt709) 546 else 832)) * scale / 1024
        val b = y + blue * (if (isBt709) 2163 else 2066) * scale / 1024
        fun channel(value: Int) = (value shr 10).coerceIn(0, 255)
        return 0xFF shl 24 or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }
}
