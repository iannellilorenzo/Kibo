package com.iannox.kibo.stickers

import android.content.Context
import android.net.Uri
import com.iannox.kibo.stickers.StickerSound.Heard
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * What a sticker sounds like before it is made as loud as its [tune] says, to make it louder or quieter again: what was
 * so loud that it distorts could not be made clean from the sticker itself.
 */
internal class TunableSound private constructor(
    private val context: Context,
    private val sticker: File,
    private val picture: MovingPicture,
    private val sound: Heard,
    /** With what the sticker has now. */
    private val fit: SoundFit,
    private val stepMs: Int = StickerClip.STEP_MS,
    private val under: Heard? = null,
    /** Tells the [StickerProjects] of the new one. */
    private val keep: (SoundFit) -> Unit
) {
    val tune get() = fit.tune

    /** How loud it has to be to go with the others. */
    val evenPct = evenPct(sound)

    /** As the sticker would have it with another [tune]. */
    fun heard(tune: SoundTune) = StickerSound.whole(sound, fit.copy(tune = tune), picture.durationMs, stepMs, under)

    /** For another sticker, with the tune it has. One mixed with what is beneath it goes as it is heard. */
    fun copied(): Pair<Heard, SoundTune> = if (under == null) sound to tune else heard(tune) to SoundTune()

    /** Throws if once ready it is no longer [isWanted]. Not for the main thread. */
    fun save(tune: SoundTune, isWanted: () -> Boolean) {
        val fit = fit.copy(tune = tune)
        StickerSounds.put(context, sticker) {
            StickerSound.writeVideo(it, picture, sound, fit, stepMs, under)
            if (!isWanted()) throw IOException("Given up")
        }
        keep(fit)
    }

    companion object {
        // Of the loudest there can be.
        private const val EVEN = 0.16
        private const val SILENCE = 0.003
        /** How many of the loudest moments may distort a little: a single click says nothing of the rest. */
        private const val SPARED = 0.001

        /** Null if it can not be read. Not for the main thread. */
        fun of(context: Context, sticker: File): TunableSound? {
            val name = sticker.name
            val picture = MovingPicture.open(sticker.readBytes())
            val given = StickerProjects.sound(context, name)
            val source = StickerProjects.source(context, name)?.takeIf { it.extension != Collage.ENDING }
            val clip = source?.let { StickerProjects.read(context, name) }?.clip
            val stepMs = clip?.stepMs ?: StickerClip.STEP_MS
            val video = source?.takeIf { it.extension == "mp4" }
            fun ofVideo() = if (video == null || clip == null) null else StickerSounds.readPart(context, Uri.fromFile(video), clip)

            val added = given?.takeIf { it.isAdded }?.file?.takeIf { it != StickerSounds.of(sticker) }
            if (added != null && (given.fit.ownPct == 0 || video != null)) {
                val sound = StickerSounds.readWhole(context, added) ?: return null
                val under = if (given.fit.ownPct > 0) ofVideo() else null
                return TunableSound(context, sticker, picture, sound, given.fit, stepMs, under) {
                    StickerProjects.soundRefit(context, name, it)
                }
            }
            if (source != null && given?.isAdded != true) {
                val own = if (given == null) ofVideo() else {
                    val movesMs = MovingPicture.open(source.readBytes()).durationMs
                    StickerSounds.readOwn(context, given.file!!, clip ?: StickerClip(lengthMs = StickerClip.ALL_MS), movesMs)
                }
                val tune = clip?.tune ?: given?.fit?.tune
                if (own != null && tune != null) {
                    return TunableSound(context, sticker, picture, own, SoundFit(tune = tune), stepMs) {
                        StickerProjects.soundTuned(context, name, it.tune)
                    }
                }
            }
            return asItIs(context, sticker, picture)
        }

        /** With nothing kept of how it was made, from now on it starts from how it is. */
        private fun asItIs(context: Context, sticker: File, picture: MovingPicture): TunableSound? {
            val sound = StickerSounds.readWhole(context, StickerSounds.of(sticker)) ?: return null
            return TunableSound(context, sticker, picture, sound, SoundFit()) { StickerProjects.soundKept(context, sticker.name, sound, it) }
        }

        internal fun evenPct(sound: Heard): Int {
            val window = StickerSound.samplesIn(100) * sound.channels
            val powers = sound.samples.asSequence().chunked(window) { part -> part.sumOf { (it / FULL) * (it / FULL) } / part.size }
            val heard = powers.filter { it > SILENCE * SILENCE }.toList().ifEmpty { return SoundTune.USUAL_PCT }
            // By how loud they are: sorted, a sound of 15 seconds would be over a million numbers.
            val counts = IntArray(129)
            for (sample in sound.samples) counts[abs(sample.toInt()) shr 8]++
            var left = (sound.samples.size * SPARED).toInt()
            val peak = counts.indices.reversed().first { i -> left -= counts[i]; left < 0 } + 1
            val wanted = minOf(EVEN / sqrt(heard.average()), 128.0 / peak) * 100
            return SoundTune.LEVELS_PCT.last { it <= maxOf(wanted, SoundTune.LEVELS_PCT[0].toDouble()) }
        }

        private const val FULL = 32768.0
    }
}
