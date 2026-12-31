package com.iannox.kibo.stickers.editor

import com.iannox.kibo.stickers.SoundTune
import com.iannox.kibo.stickers.design.StickerClip

/** Plays the video a sticker is made of the way [draft] has it. */
internal class MakerVideo(private val player: ClipPlayer, private val draft: StickerDraft, private val canPlay: () -> Boolean) {
    private var played: StickerClip? = null
    /** How loud it is changes as it plays. */
    private val asked get() = draft.clip.copy(tune = SoundTune())

    fun play() {
        val length = draft.motion?.durationMs ?: return
        if (!canPlay()) return
        val clip = draft.clip
        played = asked
        player.loudness = ::loudness
        player.play(clip.fromMs, clip.sourceLengthMs(clip.count(length.toLong())), clip.speedPct)
    }

    private fun loudness(playedMs: Int): Float {
        val clip = draft.clip
        val added = draft.added
        if (!clip.withSound) return 0f
        if (added != null) return added.fit.ownPct / 100f
        // On the way back it is played forward again, as the pictures are.
        val rounds = if (clip.order == StickerClip.Order.BOTH_WAYS) 2 else 1
        val roundMs = clip.count((draft.motion?.durationMs ?: 0).toLong()) * clip.stepMs
        val ms = player.laps % rounds * roundMs + playedMs
        return clip.tune.gainAt(ms.toFloat(), (rounds * roundMs - ms).toFloat())
    }

    /** After a change of [draft]. */
    fun follow() {
        if (asked != played) play()
    }
}
