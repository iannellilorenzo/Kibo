package com.iannox.kibo.stickers.editor

import com.iannox.kibo.stickers.design.StickerClip

/** Plays the video a sticker is made of the way [draft] has it. */
internal class MakerVideo(private val player: ClipPlayer, private val draft: StickerDraft, private val canPlay: () -> Boolean) {
    private var played: Pair<StickerClip, Boolean>? = null
    /** Its own sound is not heard under another one. */
    private val asked get() = draft.clip to (draft.added == null)

    fun play() {
        val length = draft.motion?.durationMs ?: return
        if (!canPlay()) return
        val clip = draft.clip
        played = asked
        player.setSound(clip.withSound && draft.added == null)
        player.play(clip.fromMs, clip.sourceLengthMs(clip.count(length.toLong())), clip.speedPct)
    }

    /** After a change of [draft]. */
    fun follow() {
        if (asked != played) play()
    }
}
