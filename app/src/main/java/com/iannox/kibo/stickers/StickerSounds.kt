package com.iannox.kibo.stickers

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.util.Log
import com.iannox.kibo.media.EncodedTrack
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.media.openMedia
import com.iannox.kibo.media.writeMp4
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

    /** The video with the sound of a sticker, if it has one. */
    fun of(sticker: File) = File(sticker.parentFile, sticker.name + ENDING)

    /**
     * Gives a sticker a part of the sound of a song or a video, unless once ready it is no longer [isWanted]. False
     * if there is none. Not for the main thread.
     */
    fun set(context: Context, sticker: File, source: Uri, fromMs: Int, lengthMs: Int, isWanted: () -> Boolean): Boolean {
        val sound = context.openMedia(source).use { StickerSound.read(it, fromMs, lengthMs) } ?: return false
        put(context, sticker) {
            StickerSound.writeVideo(it, MovingPicture.open(sticker.readBytes()), sound)
            if (!isWanted()) throw IOException("Given up")
        }
        StickerProjects.soundChanged(context, sticker.name)
        return true
    }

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
            set(context, Stickers.file(context, name), Uri.fromFile(received), 0, StickerSound.MAX_MS) { true }
        } catch (failure: Throwable) {
            // Of a kind the phone can not read: the sticker does without it.
            Log.w("Kibo", "No sound", failure)
        } finally {
            received.delete()
        }
    }

    /** Gives a new [sticker], which looks as [moving], what [read] finds. Whether it now has its sound, or there was none. */
    fun give(context: Context, sticker: File, moving: MovingPicture, stepMs: Int, read: () -> EncodedTrack?): Boolean = orNull {
        // Without its sound it is a sticker all the same, even if it was the memory to end.
        read()?.let { sound -> put(context, sticker) { StickerSound.writeVideo(it, moving, sound, stepMs) } }
        true
    } ?: false

    /** A [sticker] made of another one of the user's, which lasted [durationMs], goes on with the [sound] of that. */
    fun carryOver(context: Context, sound: StickerProjects.Sound?, clip: StickerClip, sticker: File, durationMs: Int): Boolean {
        val file = sound?.file?.takeIf { clip.withSound } ?: return true
        return give(context, sticker, MovingPicture.open(sticker.readBytes()), clip.stepMs) {
            val uri = Uri.fromFile(file)
            // Already as the user wants it.
            if (sound.isAdded) return@give context.openMedia(uri).use { StickerSound.read(it, 0, StickerSound.MAX_MS) }
            val soundMs = durationMs(context, uri, "audio/")
            // One added later may be longer than what moves, which goes on under it: that is not cut.
            val isItsOwn = durationMs > 0 && soundMs <= durationMs + 2 * StickerClip.STEP_MS
            val from = if (isItsOwn) clip.fromMs else 0
            val length = if (isItsOwn) clip.sourceLengthMs(clip.count(durationMs.toLong())) else minOf(soundMs, clip.sourceLasting(StickerSound.MAX_MS))
            context.openMedia(uri).use { StickerSound.read(it, from, length, clip) }
        }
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

    private fun put(context: Context, sticker: File, make: (File) -> Unit) {
        Stickers.write(context, of(sticker), make)
        // Deleted from the keyboard while its sound was being made.
        if (!sticker.exists()) of(sticker).delete()
    }
}
