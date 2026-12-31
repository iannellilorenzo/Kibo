package com.iannox.kibo.media

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.SystemClock
import com.iannox.kibo.ui.orNull
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** A video or a sound as it goes in a file. */
internal class EncodedTrack(val format: MediaFormat, val samples: List<Sample>) {
    class Sample(val bytes: ByteArray, val timeUs: Long, val flags: Int)
}

internal fun writeMp4(file: File, vararg tracks: EncodedTrack) {
    val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    try {
        val numbers = tracks.map { muxer.addTrack(it.format) }
        muxer.start()
        val info = MediaCodec.BufferInfo()
        for ((track, number) in tracks.zip(numbers)) for (sample in track.samples) {
            info.set(0, sample.bytes.size, sample.timeUs, sample.flags)
            muxer.writeSampleData(number, ByteBuffer.wrap(sample.bytes), info)
        }
        muxer.stop()
    } finally {
        muxer.release()
    }
}

/**
 * Opened once for all the times it is read: the right to do so may go with the screen that has it, but what is
 * open stays so.
 */
internal fun Context.openMedia(source: Uri): AssetFileDescriptor =
    contentResolver.openAssetFileDescriptor(source, "r") ?: throw IOException("No longer there")

/** Selects the first track of a [kind], "video/" or "audio/", and tells its format; null if there is none. */
internal fun MediaExtractor.select(kind: String): MediaFormat? {
    val track = (0 until trackCount).find { getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true } ?: return null
    selectTrack(track)
    return getTrackFormat(track)
}

/** How long the track of a [kind] in [source] lasts, 0 without one or if it can not be read. */
internal fun durationMs(context: Context, source: Uri, kind: String): Int = orNull {
    context.openMedia(source).use { file ->
        MediaExtractor().use {
            it.setDataSource(file)
            val track = it.select(kind) ?: return 0
            var lastsUs = track.getLong(MediaFormat.KEY_DURATION, 0)
            // Some recorders do not write it: it is known only at the end.
            if (lastsUs <= 0) do lastsUs = maxOf(lastsUs, it.sampleTime) while (it.advance())
            (lastsUs / 1000).toInt()
        }
    }
} ?: 0

/**
 * Runs a configured codec until its last output, or until [take] has enough and returns false. [feed] queues the
 * input buffer of a number, and returns false once it was the last. [take] is told when the next output starts too.
 */
internal fun MediaCodec.runThrough(feed: (Int) -> Boolean, take: (output: Int, info: MediaCodec.BufferInfo, nextUs: Long) -> Boolean) {
    start()
    val info = MediaCodec.BufferInfo()
    var held = -1
    val heldInfo = MediaCodec.BufferInfo()
    var feeding = true
    var lastMove = SystemClock.uptimeMillis()
    while (true) {
        if (feeding) {
            val input = dequeueInputBuffer(0)
            if (input >= 0) {
                feeding = feed(input)
                lastMove = SystemClock.uptimeMillis()
            }
        }
        val output = dequeueOutputBuffer(info, 5_000)
        if (output >= 0) {
            lastMove = SystemClock.uptimeMillis()
            val isLast = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            if (info.size == 0) {
                releaseOutputBuffer(output, false)
            } else {
                if (held >= 0) {
                    if (!take(held, heldInfo, info.presentationTimeUs)) return
                    releaseOutputBuffer(held, false)
                }
                held = output
                heldInfo.set(info.offset, info.size, info.presentationTimeUs, info.flags)
            }
            if (isLast) {
                if (held >= 0) take(held, heldInfo, Long.MAX_VALUE)
                return
            }
        }
        // Some codecs give up on a broken file without a word.
        if (SystemClock.uptimeMillis() - lastMove > STALL_MS) throw IOException("Codec stuck")
    }
}

private const val STALL_MS = 5_000L

/** Runs an encoder on what [feed] gives it. */
internal fun MediaCodec.encode(feed: (Int) -> Boolean): EncodedTrack {
    val samples = ArrayList<EncodedTrack.Sample>()
    runThrough(feed) { output, info, _ ->
        // The setup of the codec is in its format too.
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
            val bytes = ByteArray(info.size)
            getOutputBuffer(output)!!.apply { position(info.offset) }.get(bytes)
            samples += EncodedTrack.Sample(bytes, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
        }
        true
    }
    return EncodedTrack(outputFormat, samples)
}

/** Queues the next piece of what an extractor reads. */
internal fun MediaCodec.feedFrom(source: MediaExtractor, input: Int): Boolean {
    val size = source.readSampleData(getInputBuffer(input)!!, 0)
    if (size < 0) {
        queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        return false
    }
    queueInputBuffer(input, 0, size, source.sampleTime, 0)
    source.advance()
    return true
}

internal inline fun <T> MediaCodec.use(block: (MediaCodec) -> T): T = try {
    block(this)
} finally {
    release()
}

internal inline fun <T> MediaExtractor.use(block: (MediaExtractor) -> T): T = try {
    block(this)
} finally {
    release()
}
