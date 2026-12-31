package com.iannox.kibo.stickers

import android.content.res.AssetFileDescriptor
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaExtractor
import android.media.MediaFormat
import com.iannox.kibo.media.EncodedTrack
import com.iannox.kibo.media.encode
import com.iannox.kibo.media.feedFrom
import com.iannox.kibo.media.runThrough
import com.iannox.kibo.media.select
import com.iannox.kibo.media.use
import com.iannox.kibo.media.writeMp4
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Makes the video that carries a sticker with its sound: neither GIFs nor WebPs can hold one. None of this is
 * for the main thread.
 */
internal object StickerSound {
    /** Longer ones would make a file few apps take. */
    const val MAX_MS = 15_000
    const val RATE = 44_100
    private const val MIDDLE = 0.7f
    const val FADE_SAMPLES = RATE * 0.02f

    fun samplesIn(ms: Int) = (ms.toLong() * RATE / 1000).toInt()

    /** A sound as it is heard, of [channels] one after the other. */
    class Heard(val samples: ShortArray, val channels: Int) {
        val lengthMs get() = (samples.size / channels * 1000L / RATE).toInt()

        /** Null if it ends before. */
        fun part(fromMs: Int, lengthMs: Int): Heard? {
            val from = samplesIn(fromMs) * channels
            val to = minOf(samples.size, from + samplesIn(lengthMs) * channels)
            return if (from >= to) null else Heard(samples.copyOfRange(from, to), channels)
        }
    }

    /** What is still a sound, however loud it was made. */
    fun limited(sample: Float) = sample.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort()

    /** [over] with [under] beneath, [underPct] as loud as it is, which starts over every [everyMs] with what moves: 0 for never. */
    internal fun mixed(over: Heard, under: Heard, underPct: Int, everyMs: Int): Heard {
        val channels = maxOf(over.channels, under.channels)
        val count = over.samples.size / over.channels
        val own = under.samples.size / under.channels
        val round = if (everyMs > 0) samplesIn(everyMs) else count
        val result = ShortArray(count * channels)
        for (i in 0 until count) {
            val at = i % round
            // Where it is cut to start over, it would click.
            val gain = if (at >= own) 0f else underPct / 100f * minOf(1f, minOf(own - at, round - at) / FADE_SAMPLES)
            for (channel in 0 until channels) {
                val below = if (gain == 0f) 0f else under.samples[at * under.channels + channel % under.channels] * gain
                result[i * channels + channel] = limited(over.samples[i * over.channels + channel % over.channels] + below)
            }
        }
        return Heard(result, channels)
    }

    /** All that is heard of [sound] with what moves for [pictureMs], as [fit] says, and what that sounds like by itself [under] it. */
    fun whole(sound: Heard, fit: SoundFit, pictureMs: Int, stepMs: Int, under: Heard? = null): Heard {
        val alone = Heard(fit.fill(sound, fit.lastsMs(pictureMs, sound.lengthMs, stepMs)), sound.channels)
        return if (under == null) alone else mixed(alone, under, fit.ownPct, pictureMs)
    }

    /** [sound] by itself, as loud as [tune] says. */
    fun tuned(sound: Heard, tune: SoundTune) = Heard(SoundFit(tune = tune).fill(sound, sound.lengthMs), sound.channels)

    /** [picture] with [sound], both for as long as [fit] says, and what it sounds like by itself [under] it. */
    fun writeVideo(file: File, picture: MovingPicture, sound: Heard, fit: SoundFit, stepMs: Int = StickerClip.STEP_MS, under: Heard? = null) {
        val movie = StickerMovie(picture)
        val lastsMs = fit.lastsMs(picture.durationMs, sound.lengthMs, stepMs)
        val heard = whole(sound, fit, picture.durationMs, stepMs, under)
        writeMp4(
            file,
            encodeFrames(movie.width, movie.height, lastsMs / stepMs, stepMs) { movie.at(it * stepMs) },
            encodeSamples(heard.samples, heard.channels)
        )
    }

    fun write(file: File, sound: Heard) = writeMp4(file, encodeSamples(sound.samples, sound.channels))

    /** One after the other, each for as many milliseconds as come with it: silent without a source, or once that ends. */
    fun readInTurn(sources: List<Pair<AssetFileDescriptor?, Int>>): EncodedTrack = encodeSamples(join(sources.map { (source, lengthMs) ->
        val sound = if (source == null) null else MediaExtractor().use { extractor ->
            extractor.setDataSource(source)
            extractor.select("audio/")?.let { decode(extractor, it, 0, lengthMs * 1000L, speedPct = 100) }
        }
        Turn(sound?.first ?: ShortArray(0), sound?.second ?: 1, lengthMs)
    }), channels = 2)

    internal class Turn(val samples: ShortArray, val channels: Int, val lengthMs: Int)

    /** With two channels. */
    internal fun join(turns: List<Turn>): ShortArray {
        val whole = ShortArray((turns.sumOf { it.lengthMs.toLong() } * RATE / 1000).toInt() * 2)
        var fromMs = 0L
        for (turn in turns) {
            val start = (fromMs * RATE / 1000).toInt()
            fromMs += turn.lengthMs
            val count = minOf(turn.samples.size / turn.channels, (fromMs * RATE / 1000).toInt() - start)
            for (i in 0 until count) {
                // Cut in the middle of a sound, it would click.
                val fade = minOf(1f, (count - i) / FADE_SAMPLES)
                for (channel in 0..1) whole[(start + i) * 2 + channel] = (turn.samples[i * turn.channels + channel % turn.channels] * fade).toInt().toShort()
            }
        }
        return whole
    }

    /** The part of the sound of a song or a video that starts at [fromMs], as fast and in the order [clip] says; null if it has none. */
    fun read(source: AssetFileDescriptor, fromMs: Int, lengthMs: Int, clip: StickerClip = StickerClip()): Heard? = MediaExtractor().use { extractor ->
        extractor.setDataSource(source)
        val format = extractor.select("audio/") ?: return null
        extractor.seekTo(fromMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val (samples, channels) = decode(extractor, format, fromMs * 1000L, lengthMs * 1000L, clip.speedPct)
        if (samples.isEmpty()) return null
        Heard(inOrder(samples, channels, clip, lengthMs), channels)
    }

    /** [samples] of a part of the source that lasts [lengthMs], already as fast as [clip] says. */
    internal fun inOrder(samples: ShortArray, channels: Int, clip: StickerClip, lengthMs: Int): ShortArray {
        if (clip.order == StickerClip.Order.FORWARD) return samples
        fun sizeOf(ms: Long) = (ms * RATE / 1000).toInt() * channels
        // Where the sound ends before the pictures, backward it starts after them.
        val whole = samples.copyOf(maxOf(samples.size, sizeOf(lengthMs * 100L / clip.speedPct)))
        val backward = ShortArray(whole.size) { whole[whole.size - channels - it / channels * channels + it % channels] }
        if (clip.order == StickerClip.Order.BACKWARD) return backward
        // Without the pictures at the ends, as in the clip.
        val step = sizeOf(clip.stepMs.toLong())
        return if (backward.size <= 2 * step) whole else whole + backward.copyOfRange(step, backward.size - step)
    }

    /** All of a short sound, at [rate] and with one channel; null if it has none. */
    fun readSamples(source: AssetFileDescriptor, rate: Int): ShortArray? = MediaExtractor().use { extractor ->
        extractor.setDataSource(source)
        val format = extractor.select("audio/") ?: return null
        val (samples, channels) = decode(extractor, format, 0, MAX_MS * 1000L, speedPct = 100, rate)
        ShortArray(samples.size / channels) { samples[it * channels] }
    }

    /** At [toRate], with one or two channels, whose number comes with them. Faster it is higher too, as from a tape. */
    private fun decode(extractor: MediaExtractor, format: MediaFormat, fromUs: Long, lengthUs: Long, speedPct: Int, toRate: Int = RATE): Pair<ShortArray, Int> {
        val read = ArrayList<ShortArray>()
        var rate = 0
        var channels = 0
        val kind = format.getString(MediaFormat.KEY_MIME)!!
        // Of what is not compressed, it tells how it is and not how it is wanted.
        if (kind != MediaFormat.MIMETYPE_AUDIO_RAW) format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        MediaCodec.createDecoderByType(kind).use { codec ->
            codec.configure(format, null, null, 0)
            codec.runThrough({ codec.feedFrom(extractor, it) }) { output, info, _ ->
                val decoded = codec.getOutputFormat(output)
                rate = decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val encoding = decoded.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                val buffer = codec.getOutputBuffer(output)!!.apply {
                    position(info.offset)
                    limit(info.offset + info.size)
                }.slice().order(ByteOrder.nativeOrder())
                val count = buffer.remaining() / bytesOf(encoding)
                // It starts a little earlier than asked, and ends in the middle of a piece.
                fun shortsUntil(timeUs: Long) =
                    ((timeUs - info.presentationTimeUs) * rate / 1_000_000 * channels).coerceIn(0, count.toLong()).toInt()
                val start = shortsUntil(fromUs)
                val end = shortsUntil(fromUs + lengthUs)
                if (end > start) {
                    // In a video the sound may start later than the pictures.
                    val silentUs = info.presentationTimeUs - fromUs
                    if (read.isEmpty() && silentUs > 0) read += ShortArray((silentUs * rate / 1_000_000).toInt() * channels)
                    read += ShortArray(end - start) { buffer.sampleAt(start + it, encoding) }
                }
                info.presentationTimeUs < fromUs + lengthUs
            }
        }
        if (read.isEmpty()) return ShortArray(0) to 1
        val whole = ShortArray(read.sumOf { it.size })
        var at = 0
        for (piece in read) {
            piece.copyInto(whole, at)
            at += piece.size
        }
        return resample(whole, channels, rate * speedPct / 100, toRate) to minOf(channels, 2)
    }

    private fun bytesOf(encoding: Int) = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> 2
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
        AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 4
        else -> throw IOException("Sound not readable")
    }

    /** In 16 bits, the highest of those it has. */
    internal fun ByteBuffer.sampleAt(index: Int, encoding: Int): Short = when (encoding) {
        AudioFormat.ENCODING_PCM_FLOAT -> (getFloat(index * 4).coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        AudioFormat.ENCODING_PCM_32BIT -> getShort(index * 4 + 2)
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> getShort(index * 3 + 1)
        else -> getShort(index * 2)
    }

    /** To [toRate] and two [channels] at most. */
    internal fun resample(samples: ShortArray, channels: Int, rate: Int, toRate: Int = RATE): ShortArray {
        val kept = minOf(channels, 2)
        if (rate == toRate && kept == channels) return samples
        val count = samples.size / channels
        // Between the two in front, and where the voices of a film are.
        val hasMiddle = channels == 3 || channels >= 5
        fun at(i: Int, channel: Int): Float {
            val own = samples[i * channels + channel].toFloat()
            return if (hasMiddle) (own + samples[i * channels + 2] * MIDDLE) / (1 + MIDDLE) else own
        }
        val result = ShortArray((count.toLong() * toRate / rate).toInt() * kept)
        for (i in 0 until result.size / kept) {
            val at = i.toLong() * rate
            val before = (at / toRate).toInt()
            val part = (at % toRate).toInt() / toRate.toFloat()
            for (channel in 0 until kept) {
                val a = at(before, channel)
                val b = at(minOf(before + 1, count - 1), channel)
                result[i * kept + channel] = (a + (b - a) * part).toInt().toShort()
            }
        }
        return result
    }

    private fun encodeSamples(samples: ShortArray, channels: Int): EncodedTrack {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 64_000 * channels)
        }
        MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).use { codec ->
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            var at = 0
            return codec.encode { input ->
                val buffer = codec.getInputBuffer(input)!!
                val size = minOf(buffer.capacity() / 2 / channels * channels, samples.size - at)
                buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(samples, at, size)
                val timeUs = at / channels * 1_000_000L / RATE
                at += size
                val ended = at == samples.size
                codec.queueInputBuffer(input, 0, size * 2, timeUs, if (ended) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                !ended
            }
        }
    }

    private fun encodeFrames(width: Int, height: Int, count: Int, stepMs: Int, frameAt: (Int) -> IntArray): EncodedTrack {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, (width * height * 5).coerceIn(400_000, 2_000_000))
            setFloat(MediaFormat.KEY_FRAME_RATE, 1000f / stepMs)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // What the sums below turn the colors to.
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).use { codec ->
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            var step = 0
            return codec.encode { input ->
                val size = codec.getInputBuffer(input)!!.capacity()
                val image = codec.getInputImage(input) ?: throw IOException("No room for a frame")
                val pixels = frameAt(step)
                val (y, u, v) = image.planes
                for (row in 0 until height) for (column in 0 until width) {
                    val color = pixels[row * width + column]
                    val r = color shr 16 and 0xFF
                    val g = color shr 8 and 0xFF
                    val b = color and 0xFF
                    y.buffer.put(row * y.rowStride + column * y.pixelStride, ((66 * r + 129 * g + 25 * b + 4224) shr 8).toByte())
                    if (row and 1 == 0 && column and 1 == 0) {
                        u.buffer.put(row / 2 * u.rowStride + column / 2 * u.pixelStride, ((-38 * r - 74 * g + 112 * b + 32896) shr 8).toByte())
                        v.buffer.put(row / 2 * v.rowStride + column / 2 * v.pixelStride, ((112 * r - 94 * g - 18 * b + 32896) shr 8).toByte())
                    }
                }
                val ended = step == count - 1
                codec.queueInputBuffer(input, 0, size, step * stepMs * 1000L, if (ended) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                step++
                !ended
            }
        }
    }
}
