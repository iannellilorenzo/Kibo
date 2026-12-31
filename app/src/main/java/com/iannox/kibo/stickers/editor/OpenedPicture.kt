package com.iannox.kibo.stickers.editor

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.stickers.SoundTune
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
    /** Of nothing in it. */
    private val sound: StickerProjects.Sound?,
    private val design: StickerDesign?,
    private val clip: StickerClip?,
    /** Null while nothing tells. */
    private val isHeard: Boolean?,
    /** Of what a still one sounds like; the others have it in the [clip]. */
    private val tune: SoundTune?
) {
    val isRead get() = videoMs > 0 || collage != null || still != null

    fun putIn(draft: StickerDraft) {
        draft.sourceSound = hasSound
        draft.isSoundOfVideo = hasSound && videoMs > 0
        // One may have been given to it while this was read.
        if (sound != null) draft.added = sound
        draft.collage = collage
        design?.let { draft.design = it }
        val movesMs = collage?.durationMs ?: moving?.durationMs ?: 0
        if (movesMs > 0) {
            draft.motion = StickerDraft.Motion(movesMs, showsOrder = moving?.goesBack ?: true)
            draft.clip = clip ?: StickerClip(lengthMs = StickerClip.ALL_MS)
        } else if (videoMs > 0) {
            draft.motion = StickerDraft.Motion(videoMs, showsOrder = false)
            draft.clip = clip ?: StickerClip(lengthMs = minOf(StickerClip.DEFAULT_MS, videoMs), withSound = hasSound)
        } else if (isRead) {
            clip?.let(draft::moveStill)
        }
        if (isHeard != null) draft.clip = draft.clip.copy(withSound = isHeard)
        if (clip == null && tune != null) draft.clip = draft.clip.copy(tune = tune)
    }

    companion object {
        /** Not for the main thread. Of what the screen was opened [from]. */
        fun read(context: Context, source: Uri, from: MakerSource, openCollage: (Uri) -> Collage?): OpenedPicture {
            val isVideo = Stickers.isVideo(context, source)
            val project = from.project
            val before = from.edited?.let { StickerProjects.sound(context, it) }
            val sound = if (from.draft != null) from.draft.sound else before?.takeIf { it.isAdded && it.file != null }
            // A sound taken away from the sticker is no longer heard.
            val isTakenAway = from.draft == null && before != null && before.file == null
            val collage = orNull { openCollage(source)?.run { if (isTakenAway) hearing(-1) else this } }
            val still = if (isVideo || collage != null) null else orNull { Stickers.preview(context, source) }
            return OpenedPicture(
                videoMs = if (isVideo) durationMs(context, source, "video/") else 0,
                collage,
                still?.bitmap,
                moving = if (still?.movesAs == null) null else orNull { Stickers.moving(context, source) },
                hasSound = when {
                    isVideo -> durationMs(context, source, "audio/") > 0
                    before != null && !before.isAdded -> true
                    else -> Stickers.own(context, source)?.let(StickerSounds::of)?.exists() == true
                },
                sound?.let { StickerSounds.measured(context, it) },
                project?.design?.readable(),
                project?.clip,
                isHeard = when {
                    isTakenAway -> false
                    from.draft != null -> !from.draft.isSilent
                    // Given to the sticker once it was made, which its project does not tell.
                    sound != null && from.edited?.let { StickerSounds.of(Stickers.file(context, it)).exists() } == true -> true
                    else -> project?.clip?.withSound
                },
                tune = if (from.draft != null) from.draft.tune else before?.takeIf { !it.isAdded }?.fit?.tune
            )
        }
    }
}
