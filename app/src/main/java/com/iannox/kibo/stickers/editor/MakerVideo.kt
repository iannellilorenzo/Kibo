package com.iannox.kibo.stickers.editor

import com.iannox.kibo.stickers.HeardPlayer
import com.iannox.kibo.stickers.SoundTune
import com.iannox.kibo.stickers.StickerSound
import com.iannox.kibo.stickers.design.StickerClip

/** Plays the video a sticker is made of the way [draft] has it. What a part of it sounds like is for [read] to find, off the main thread. */
internal class MakerVideo(
    private val player: ClipPlayer,
    private val draft: StickerDraft,
    private val canPlay: () -> Boolean,
    private val read: (StickerClip) -> StickerSound.Heard?
) {
    private var played: StickerClip? = null
    /** How loud it is changes as it plays. */
    private val asked get() = draft.clip.copy(tune = SoundTune())

    /** In place of the player once louder than that goes. */
    private val loud = HeardPlayer()
    private var isLoud = false
    private var loudTune: SoundTune? = null
    private var heard: Pair<StickerClip, StickerSound.Heard?>? = null

    // On the way back it is played forward again, as the pictures are.
    private val rounds get() = if (draft.clip.order == StickerClip.Order.BOTH_WAYS) 2 else 1

    init {
        player.onRound = { if (isLoud && player.laps % rounds == 0) loud.play(repeats = false) }
    }

    fun play() {
        val length = draft.motion?.durationMs ?: return
        if (!canPlay()) return
        val clip = draft.clip
        played = asked
        hush()
        player.loudness = ::loudness
        player.play(clip.fromMs, clip.sourceLengthMs(clip.count(length.toLong())), clip.speedPct)
        followTune()
    }

    fun pause() {
        hush()
        player.pause()
    }

    fun release() {
        loud.release()
        player.release()
    }

    private fun hush() {
        isLoud = false
        loudTune = null
        loud.pause()
    }

    private fun followTune() {
        val clip = draft.clip
        if (!clip.withSound || draft.added != null || clip.tune.volumePct <= SoundTune.USUAL_PCT) return hush()
        if (clip.tune == loudTune) return
        loudTune = clip.tune
        val part = asked
        loud.prepare({
            val sound = (heard?.takeIf { it.first == part } ?: (part to read(part)).also { heard = it }).second
            sound?.let { StickerSound.tuned(it, clip.tune) }
        }) { isThere ->
            if (!isThere || isLoud) return@prepare
            isLoud = true
            player.resume()
        }
    }

    private fun loudness(playedMs: Int): Float {
        val clip = draft.clip
        val added = draft.added
        if (!clip.withSound || isLoud) return 0f
        if (added != null) return added.fit.ownPct / 100f
        val roundMs = clip.count((draft.motion?.durationMs ?: 0).toLong()) * clip.stepMs
        val ms = player.laps % rounds * roundMs + playedMs
        return clip.tune.gainAt(ms.toFloat(), (rounds * roundMs - ms).toFloat())
    }

    /** After a change of [draft]. */
    fun follow() {
        if (asked != played) play() else if (canPlay()) followTune()
    }
}
