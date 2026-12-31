package com.iannox.kibo.stickers

import kotlin.math.abs

/** What gives way when a sound added to a sticker does not last as long as what moves in it. */
internal data class SoundFit(
    /** Instead of the sticker starting over until it ends. */
    val cutsLonger: Boolean = false,
    /** Instead of silence once it ends. */
    val repeatsShorter: Boolean = false
) {
    /** How long a video of them goes on, in whole steps of [stepMs]: 0 as [pictureMs] is of a picture that does not move. */
    fun lastsMs(pictureMs: Int, soundMs: Int, stepMs: Int): Int {
        val soundGoesOn = soundMs > pictureMs && differ(pictureMs, soundMs) && !cutsLonger
        val lasts = if (pictureMs == 0 || soundGoesOn) soundMs else pictureMs
        return (lasts.coerceIn(MIN_MS, StickerSound.MAX_MS) + stepMs - 1) / stepMs * stepMs
    }

    /** [sound] for as long as the video goes on, silent where there is nothing to hear: some apps stop at the end of the shortest of the two. */
    fun fill(sound: StickerSound.Heard, lastsMs: Int): ShortArray {
        val count = StickerSound.samplesIn(lastsMs)
        val own = sound.samples.size / sound.channels
        val whole = ShortArray(count * sound.channels)
        val rounds = if (repeatsShorter && differ(sound.lengthMs, lastsMs)) (count + own - 1) / own else 1
        for (round in 0 until rounds) {
            val start = round * own
            // A last bit of it would be only a click.
            if (round > 0 && count - start < StickerSound.samplesIn(CLOSE_MS)) break
            val heard = minOf(own, count - start)
            for (i in 0 until heard) {
                val fade = minOf(1f, (heard - i) / StickerSound.FADE_SAMPLES)
                for (channel in 0 until sound.channels) {
                    whole[(start + i) * sound.channels + channel] = (sound.samples[i * sound.channels + channel] * fade).toInt().toShort()
                }
            }
        }
        return whole
    }

    /** For [read]. */
    fun write() = listOfNotNull(CUT.takeIf { cutsLonger }, REPEAT.takeIf { repeatsShorter }).joinToString(" ")

    companion object {
        /** Shorter videos are refused by some apps. */
        private const val MIN_MS = 1_000
        /** A step of the sticker, and what encoding adds at the ends of a sound. */
        private const val CLOSE_MS = 130
        private const val CUT = "cut"
        private const val REPEAT = "repeat"

        /** Whether one ends well before the other. */
        fun differ(pictureMs: Int, soundMs: Int) = pictureMs > 0 && abs(pictureMs - soundMs) > CLOSE_MS

        fun read(written: String) = written.split(' ').let { SoundFit(cutsLonger = CUT in it, repeatsShorter = REPEAT in it) }
    }
}
