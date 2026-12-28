package com.iannox.kibo.stickers.editor

import com.iannox.kibo.stickers.design.StickerClip

/** Plays the video a sticker is made of the way [draft] has it. */
internal class MakerVideo(private val player: ClipPlayer, private val draft: StickerDraft, private val canPlay: () -> Boolean) {
    /** Whether the sticker sounds like something else. */
    var isSilenced = false
    private var played: StickerClip? = null

    fun play() {
        val length = draft.motion?.durationMs ?: return
        if (!canPlay()) return
        val clip = draft.clip
        played = clip
        player.setSound(clip.withSound && !isSilenced)
        player.play(clip.fromMs, clip.sourceLengthMs(clip.count(length.toLong())), clip.speedPct)
    }

    /** After a change of [draft]. */
    fun follow() {
        if (draft.clip != played) play()
    }
}
