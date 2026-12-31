package com.iannox.kibo.stickers

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.iannox.kibo.media.MovingGif
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.media.openMedia
import com.iannox.kibo.stickers.StickerProjects.Sound
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerText
import java.io.File

/**
 * Makes [picture] into [design] and puts it in one of the [StickerFolders], or in none, offered by [words]. What
 * moves goes as [wanted] says, and becomes a GIF unless nothing about it changes: without it, only the start of a
 * video is taken, but all of a picture that moves. With it, a still picture becomes a GIF too.
 * [edited] is the user's sticker being made anew, whose [StickerProjects] it goes on with. It sounds like the picture,
 * or the sticker it is of, unless another sound is [added] or it [isSilent].
 */
internal class StickerMaking(
    private val context: Context,
    private val picture: Uri,
    private val folder: Int,
    private val design: StickerDesign = StickerDesign.PLAIN,
    private val words: List<String> = emptyList(),
    private val wanted: StickerClip? = null,
    edited: String? = null,
    private val added: Sound? = null,
    isSilent: Boolean = false,
    private val onProgress: (Float) -> Unit = {}
) {
    private val isVideo = Stickers.isVideo(context, picture)
    private val clip = (wanted ?: StickerClip(lengthMs = if (isVideo) StickerClip.DEFAULT_MS else StickerClip.ALL_MS)).run { copy(withSound = withSound && !isSilent) }
    private val source = Stickers.own(context, picture)
    // One made of another sticker has its texts in the picture.
    private val captionBefore =
        if (source != null) StickerCaptions.of(context, source.name) else edited?.let { StickerProjects.read(context, it) }?.caption.orEmpty()
    // Nothing else would tell, the next time, that a still one is to be silent.
    private val sound = if (isSilent && wanted == null) null else added
        ?: edited?.let { StickerProjects.sound(context, it) }?.takeIf { !it.isAdded }
        ?: source?.let(StickerSounds::of)?.takeIf(File::exists)?.let { Sound(it, isAdded = false) }
    private var project: File? = null

    /** False if it had a sound that could not be kept. Once only, and not for the main thread. */
    fun make(): Boolean = try {
        if (isVideo) ofVideo() else Collage.open(context, picture)?.let(::ofCollage) ?: ofPicture()
    } finally {
        // By now it is with its sticker, if there is one.
        project?.deleteRecursively()
    }

    private fun ofVideo(): Boolean {
        val length = clip.sourceLengthMs(clip.count(durationMs(context, picture, "video/").toLong()))
        // Already open: with the screen closed meanwhile, the right to read it is gone.
        return (if (clip.withSound && sound == null) context.openMedia(picture) else null).use { track ->
            prepareProject(movesAs = null)
            val (frames, gif) =
                MovingGif.of(context, picture, design, clip, Stickers.MOVING_SIDES_PX, Stickers.MAX_ANIMATED_BYTES, onProgress)
            val sticker = keep(Stickers.MOVING_GIF, gif)
            if (track == null) StickerSounds.carryOver(context, sound, clip, sticker, 0)
            else StickerSounds.give(context, sticker, MovingPicture.of(frames), frames.stepMs) { StickerSound.read(track, clip.fromMs, length, clip) }
        }
    }

    private fun ofCollage(collage: Collage): Boolean {
        val moving = collage.picture()
        // That of one of its videos is in its own file.
        prepareProject(movesAs = null, kept = added)
        val still = moving.still
        val sticker = if (wanted == null && still != null) keepStill(still) else keepMoving(moving)
        if (added != null) return StickerSounds.carryOver(context, added, clip, sticker, moving.durationMs)
        if (collage.heard.isEmpty()) return true
        val file = File.createTempFile("heard", null, context.cacheDir)
        return try {
            if (!collage.inTurn) file.writeBytes(collage.heard.first().sound!!)
            else if (!StickerSounds.writeInTurn(context, collage, file)) return false
            StickerSounds.carryOver(context, Sound(file, isAdded = false), clip, sticker, moving.durationMs)
        } finally {
            file.delete()
        }
    }

    private fun ofPicture(): Boolean {
        val read = Stickers.read(context, picture, design, Stickers.SIDE_PX)
        return if (read.movesAs == null) ofStill(read.bitmap) else ofMoving(read.movesAs)
    }

    private fun ofStill(bitmap: Bitmap): Boolean {
        if (wanted != null || !design.changesNothing || added != null) prepareProject(movesAs = null)
        val sticker = if (wanted == null) keepStill(bitmap) else keepMoving(MovingPicture.of(bitmap))
        return StickerSounds.carryOver(context, sound, clip, sticker, 0)
    }

    private fun ofMoving(movesAs: String): Boolean {
        val bytes = Stickers.readAnimated(context, picture)
        val moving = MovingPicture.open(bytes)
        val isAsItWas = design.changesNothing && clip.keepsAll(moving.durationMs)
        if (!isAsItWas || added != null) prepareProject(movesAs)
        val sticker = if (isAsItWas) {
            keep(if (movesAs == Stickers.GIF) Stickers.MOVING_GIF else Stickers.ANIMATED, bytes)
        } else {
            keepMoving(moving)
        }
        return StickerSounds.carryOver(context, sound, clip, sticker, moving.durationMs)
    }

    private fun prepareProject(movesAs: String?, kept: Sound? = sound) {
        project = StickerProjects.prepare(context, picture, movesAs, StickerProject(design, wanted, captionBefore), kept)
    }

    private fun keepStill(bitmap: Bitmap) = keep(Stickers.STILL, Stickers.still(bitmap, design))

    private fun keepMoving(moving: MovingPicture) =
        keep(Stickers.MOVING_GIF, MovingGif.of(moving, design, clip, Stickers.MOVING_SIDES_PX, Stickers.MAX_ANIMATED_BYTES, onProgress).second)

    private fun keep(ending: String, bytes: ByteArray): File {
        val name = Stickers.addNew(context, ending, bytes, folder, words)
        project?.let { StickerProjects.keep(context, it, name) }
        val written = design.layers.mapNotNull { (it.content as? StickerText)?.written }
        StickerCaptions.set(context, mapOf(name to (listOf(captionBefore) + written).joinToString(" ")))
        return Stickers.file(context, name)
    }
}
