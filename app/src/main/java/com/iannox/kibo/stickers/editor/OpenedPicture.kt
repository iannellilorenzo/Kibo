package com.iannox.kibo.stickers.editor

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.stickers.StickerProject
import com.iannox.kibo.stickers.StickerProjects
import com.iannox.kibo.stickers.StickerSounds
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.ui.orNull

/** A picture, a video or a collage as the sticker maker first shows it. */
internal class OpenedPicture private constructor(
    /** How long the video goes on: 0 for none, or for one that can not be read. */
    private val videoMs: Int,
    val collage: Collage?,
    val still: Bitmap?,
    /** Null for what does not move. */
    val moving: MovingPicture?,
    private val hasSound: Boolean,
    /** What it was made with, if it is one of the user's stickers and that was kept. */
    private val sound: StickerProjects.Sound?,
    private val design: StickerDesign?,
    private val clip: StickerClip?
) {
    val isRead get() = videoMs > 0 || collage != null || still != null

    /** Whether a video is not what the sticker sounds like. */
    val soundAdded get() = sound?.isAdded == true

    fun putIn(draft: StickerDraft) {
        draft.soundAdded = soundAdded && sound?.file != null
        draft.collage = collage
        design?.let { draft.design = it }
        val movesMs = collage?.durationMs ?: moving?.durationMs ?: 0
        if (movesMs > 0) {
            draft.motion = StickerDraft.Motion(movesMs, hasSound || collage?.heard?.isNotEmpty() == true, showsOrder = moving?.goesBack ?: true)
            draft.clip = clip ?: StickerClip(lengthMs = StickerClip.ALL_MS)
        } else if (videoMs > 0) {
            draft.motion = StickerDraft.Motion(videoMs, hasSound, showsOrder = false)
            draft.clip = clip ?: StickerClip(lengthMs = minOf(StickerClip.DEFAULT_MS, videoMs), withSound = hasSound)
        } else if (isRead) {
            clip?.let(draft::moveStill)
        }
    }

    companion object {
        /** Not for the main thread. [edited] is the user's sticker it is the source of, made as in [project]. */
        fun read(context: Context, source: Uri, edited: String?, project: StickerProject?, openCollage: (Uri) -> Collage?): OpenedPicture {
            val isVideo = Stickers.isVideo(context, source)
            val sound = edited?.let { StickerProjects.sound(context, it) }
            // A sound taken away from the sticker is no longer heard.
            val collage = orNull { openCollage(source)?.run { if (sound != null && sound.file == null) hearing(-1) else this } }
            val still = if (isVideo || collage != null) null else orNull { Stickers.preview(context, source) }
            return OpenedPicture(
                videoMs = if (isVideo) durationMs(context, source, "video/") else 0,
                collage,
                still?.bitmap,
                moving = if (still?.movesAs == null) null else orNull { Stickers.moving(context, source) },
                hasSound = when {
                    sound != null -> sound.file != null
                    isVideo -> durationMs(context, source, "audio/") > 0
                    else -> Stickers.own(context, source)?.let(StickerSounds::of)?.exists() == true
                },
                sound,
                project?.design?.readable(),
                project?.clip
            )
        }
    }
}
