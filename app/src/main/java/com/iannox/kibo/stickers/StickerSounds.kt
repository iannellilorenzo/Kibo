package com.iannox.kibo.stickers

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.util.Log
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.media.openMedia
import com.iannox.kibo.media.writeMp4
import com.iannox.kibo.stickers.StickerProjects.Sound
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.ui.orNull
import java.io.File
import java.io.IOException

/** The sounds of the user's [Stickers]. Each is in a video beside its sticker, made by [StickerSound]. */
internal object StickerSounds {
    /** After the name of a sticker. */
    const val ENDING = ".mp4"
    private const val CUT_KEPT_MS = 24 * 60 * 60 * 1000L

    /** The video with the sound of a sticker, if it has one. */
    fun of(sticker: File) = File(sticker.parentFile, sticker.name + ENDING)

    /** The stickers that have one, in the order the user wants. */
    fun stickers(context: Context): List<String> {
        val files = Stickers.folder(context).list().orEmpty().toHashSet()
        return Stickers.all(context, StickerFolders.NONE).filter { it + ENDING in files }
    }

    /** Those cut and not yet given to a sticker. The phone may delete them when it needs the room. */
    fun cut(context: Context, name: String) = File(File(context.cacheDir, "sounds"), File(name).name)

    /** Puts a [sound] apart until it is given to a sticker. Not for the main thread. */
    fun cut(context: Context, sound: StickerSound.Heard): Sound {
        val file = cut(context, "${System.nanoTime()}.m4a")
        val folder = file.parentFile!!
        val old = System.currentTimeMillis() - CUT_KEPT_MS
        folder.listFiles { cut -> cut.lastModified() < old }?.forEach(File::delete)
        folder.mkdirs()
        StickerSound.write(file, sound)
        return Sound(file, isAdded = true, lengthMs = sound.lengthMs)
    }

    /** With how long it lasts. Not for the main thread. */
    fun measured(context: Context, sound: Sound) = sound.copy(lengthMs = sound.file?.let { durationMs(context, Uri.fromFile(it), "audio/") } ?: 0)

    /**
     * Gives a sticker a [sound], unless once ready it is no longer [isWanted], and [keeps] it to change how loud it is.
     * False if it can not be read. Not for the main thread.
     */
    fun set(context: Context, sticker: File, sound: File, fit: SoundFit = SoundFit(), keeps: Boolean = false, isWanted: () -> Boolean = { true }): Boolean {
        val heard = readWhole(context, sound) ?: return false
        put(context, sticker) {
            StickerSound.writeVideo(it, MovingPicture.open(sticker.readBytes()), heard, fit)
            if (!isWanted()) throw IOException("Given up")
        }
        StickerProjects.soundChanged(context, sticker.name, sound, fit, keeps)
        return true
    }

    fun readWhole(context: Context, sound: File): StickerSound.Heard? = context.openMedia(Uri.fromFile(sound)).use { StickerSound.read(it, 0, StickerSound.MAX_MS) }

    fun remove(context: Context, sticker: File) {
        of(sticker).delete()
        StickerProjects.soundChanged(context, sticker.name)
    }

    /** What a [StickerArchive] has as the sound of a sticker, unless there is one here. */
    fun restore(context: Context, name: String, video: ByteArray) {
        val sticker = Stickers.file(context, name)
        val isMp4 = video.size > 8 && String(video, 4, 4, Charsets.US_ASCII) == "ftyp"
        if (!isMp4 || of(sticker).exists()) return
        put(context, sticker) { it.writeBytes(video) }
        StickerProjects.soundChanged(context, name)
    }

    /**
     * Only what is heard in the [video] a pack has as the sound of a sticker: what is seen in it might be anything, and
     * would be sent in place of the sticker.
     */
    fun take(context: Context, name: String, video: ByteArray) {
        val received = File(context.createDeviceProtectedStorageContext().filesDir, "$name.received")
        try {
            received.writeBytes(video)
            set(context, Stickers.file(context, name), received)
        } catch (failure: Throwable) {
            // Of a kind the phone can not read: the sticker does without it.
            Log.w("Kibo", "No sound", failure)
        } finally {
            received.delete()
        }
    }

    /**
     * Gives a new [sticker], which looks as [moving], what [read] finds, and maybe what [own] does beneath it. Whether it
     * now has its sound, or there was none.
     */
    fun give(
        context: Context, sticker: File, moving: MovingPicture, stepMs: Int, fit: SoundFit = SoundFit(), own: () -> StickerSound.Heard? = { null },
        read: () -> StickerSound.Heard?
    ): Boolean = orNull {
        // Without its sound it is a sticker all the same, even if it was the memory to end.
        read()?.let { sound ->
            val under = if (fit.ownPct > 0) orNull(own) else null
            put(context, sticker) { StickerSound.writeVideo(it, moving, sound, fit, stepMs, under) }
        }
        true
    } ?: false

    /**
     * A [sticker] made of another one of the user's, which lasted [durationMs], goes on with the [sound] of that. One added
     * goes over what [own] finds.
     */
    fun carryOver(
        context: Context, sound: Sound?, clip: StickerClip, sticker: File, durationMs: Int, own: () -> StickerSound.Heard? = { null }
    ): Boolean {
        val file = sound?.file?.takeIf { clip.withSound } ?: return true
        val fit = if (sound.isAdded) sound.fit else SoundFit(tune = clip.tune)
        return give(context, sticker, MovingPicture.open(sticker.readBytes()), clip.stepMs, fit, own) {
            if (sound.isAdded) readWhole(context, file) else readOwn(context, file, clip, durationMs)
        }
    }

    /** What is heard of the part of a [video] that [clip] takes; null without a sound. */
    fun readPart(context: Context, video: Uri, clip: StickerClip): StickerSound.Heard? {
        val length = clip.sourceLengthMs(clip.count(durationMs(context, video, "video/").toLong()))
        return context.openMedia(video).use { StickerSound.read(it, clip.fromMs, length, clip) }
    }

    /** The part [clip] takes of the sound in [file], which goes with what lasts [durationMs]. */
    fun readOwn(context: Context, file: File, clip: StickerClip, durationMs: Int): StickerSound.Heard? {
        val uri = Uri.fromFile(file)
        val soundMs = durationMs(context, uri, "audio/")
        // One added later may be longer than what moves, which goes on under it: that is not cut.
        val isItsOwn = durationMs > 0 && soundMs <= durationMs + 2 * StickerClip.STEP_MS
        val from = if (isItsOwn) clip.fromMs else 0
        val length = if (isItsOwn) clip.sourceLengthMs(clip.count(durationMs.toLong())) else minOf(soundMs, clip.sourceLasting(StickerSound.MAX_MS))
        return context.openMedia(uri).use { StickerSound.read(it, from, length, clip) }
    }

    /** The sounds of the pictures of [collage], each in its turn. False if one can not be read. */
    fun writeInTurn(context: Context, collage: Collage, file: File): Boolean {
        val parts = ArrayList<File>()
        val opened = ArrayList<AssetFileDescriptor>()
        return try {
            writeMp4(file, StickerSound.readInTurn(collage.cells.map { cell ->
                val sound = cell.sound?.takeIf { cell.isHeard }?.let { bytes ->
                    val part = File.createTempFile("part", null, context.cacheDir).also(parts::add)
                    part.writeBytes(bytes)
                    context.openMedia(Uri.fromFile(part)).also(opened::add)
                }
                sound to cell.lastsMs
            }))
            true
        } catch (failure: Throwable) {
            // Of a kind the phone can not read, or it was the memory to end: the sticker does without it.
            Log.w("Kibo", "No sound", failure)
            false
        } finally {
            opened.forEach(AssetFileDescriptor::close)
            parts.forEach(File::delete)
        }
    }

    /** What [make] writes becomes the video of a sticker. */
    fun put(context: Context, sticker: File, make: (File) -> Unit) {
        Stickers.write(context, of(sticker), make)
        // Deleted from the keyboard while its sound was being made.
        if (!sticker.exists()) of(sticker).delete()
    }
}
