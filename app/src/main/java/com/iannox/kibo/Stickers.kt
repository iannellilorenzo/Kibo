package com.iannox.kibo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Size
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** The pictures the user made stickers of, copied where the keyboard can always read them. */
internal object Stickers {
    private const val WEBP = "image/webp"
    const val GIF = "image/gif"
    private const val PNG = "image/png"
    const val VIDEO = "video/mp4"

    /** How WhatsApp calls a picture it should show as a sticker and not as a photo. */
    private const val WHATSAPP = "image/webp.wasticker"

    // What WhatsApp asks of a sticker; the other apps take any.
    const val SIDE_PX = 512
    private const val PREVIEW_PX = 1024
    // A small part of a picture asks for more of it, up to this.
    private const val MAX_READ_PX = 2048f
    private const val MAX_BYTES = 100_000
    const val MAX_ANIMATED_BYTES = 8 * 1024 * 1024
    private const val STILL = ".webp"
    private const val ANIMATED = ".moving.webp"
    private const val MOVING_GIF = ".gif"
    /** After the name of a sticker, the video [StickerSound] made of it. */
    const val SOUND = ".mp4"
    // Tried in turn until the GIF is small enough.
    private val MOVING_SIDES_PX = listOf(400, 320, 240, 176)
    /** Drawn to be sent and not kept. */
    private const val DRAWN = ".drawn.webp"
    private const val DRAWN_KEPT_MS = 24 * 60 * 60 * 1000L

    fun folder(context: Context) =
        File(context.createDeviceProtectedStorageContext().filesDir, "stickers").apply { mkdirs() }

    /** Every one, without their sounds, the copies made by [toSend] and what [prepareDrawing] leaves. */
    fun files(context: Context): List<File> =
        folder(context).listFiles().orEmpty().filter { it.extension != "png" && !it.name.endsWith(SOUND) && !it.name.endsWith(DRAWN) }

    /** Those in one of the [StickerFolders], or all, in the order the user wants. */
    fun all(context: Context, folder: Int): List<String> {
        return StickerFolders.sorted(context, files(context).associate { it.name to it.lastModified() }, folder)
    }

    /** Those the text [before] the cursor offers, by their [StickerWords], in the same order. */
    fun calledBy(context: Context, before: String): List<String> {
        val files = StickerWords.calledBy(context, before).map { File(folder(context), it) }.filter(File::exists)
        return StickerFolders.sorted(context, files.associate { it.name to it.lastModified() }, StickerFolders.NONE)
    }

    /** If it moves and can be kept so, the first moment of it, and [movesAs] its kind. */
    class Picture(val bitmap: Bitmap, val movesAs: String?)

    /** For [StickerPreview], where any part of it may be brought closer. Not for the main thread. */
    fun preview(context: Context, picture: Uri, sidePx: Int = PREVIEW_PX) = read(context, picture, StickerDesign.PLAIN, sidePx)

    /** What moves, at any moment of it. Not for the main thread. */
    fun moving(context: Context, picture: Uri) = MovingPicture.open(readAnimated(context, picture))

    /** As large as it takes for the part [design] keeps to fill [sidePx]. */
    private fun read(context: Context, picture: Uri, design: StickerDesign, sidePx: Int): Picture {
        var movesAs: String? = null
        val bitmap = decode(ImageDecoder.createSource(context.contentResolver, picture), design, sidePx) { info ->
            movesAs = movesAs(info)
        }
        return Picture(bitmap, movesAs)
    }

    /**
     * Makes [picture] into [design] and puts it in one of the [StickerFolders], or in none, offered by [words]. What
     * moves goes as [wanted] says, and becomes a GIF unless nothing about it changes: without it, only the start of a
     * video is taken, but all of a picture that moves. False if it had a sound that could not be kept. Not for
     * the main thread.
     */
    fun add(
        context: Context,
        picture: Uri,
        folder: Int,
        design: StickerDesign = StickerDesign.PLAIN,
        words: List<String> = emptyList(),
        wanted: StickerClip? = null,
        onProgress: (Float) -> Unit = {}
    ): Boolean {
        fun keep(ending: String, bytes: ByteArray): File {
            val name = addNew(context, ending, bytes, folder, words)
            // One made of another sticker has its texts in the picture.
            val before = own(context, picture)?.let { StickerCaptions.of(context, it.name) }.orEmpty()
            StickerCaptions.set(context, mapOf(name to (listOf(before) + design.layers.mapNotNull { (it.content as? StickerText)?.written }).joinToString(" ")))
            return File(folder(context), name)
        }
        val clip = wanted ?: StickerClip(lengthMs = if (isVideo(context, picture)) StickerClip.DEFAULT_MS else StickerClip.ALL_MS)
        fun toGif() = MovingGif.of(context, picture, design, clip, MOVING_SIDES_PX, MAX_ANIMATED_BYTES, onProgress)
        if (isVideo(context, picture)) {
            val length = clip.sourceLengthMs(clip.count(durationMs(context, picture, "video/").toLong()))
            // Already open: with the screen closed meanwhile, the right to read it is gone.
            return (if (clip.withSound) context.openMedia(picture) else null).use { source ->
                val (frames, gif) = toGif()
                val sticker = keep(MOVING_GIF, gif)
                source == null || addSound(context, sticker, MovingPicture.of(frames), frames.stepMs) { StickerSound.read(source, clip.fromMs, length, clip) }
            }
        }
        val read = read(context, picture, design, SIDE_PX)
        if (read.movesAs == null) return withSoundOf(context, picture, clip, keep(STILL, still(read.bitmap, design)), 0)
        val bytes = readAnimated(context, picture)
        val moving = MovingPicture.open(bytes)
        val sticker = if (design.changesNothing && clip.keepsAll(moving.durationMs)) {
            keep(if (read.movesAs == GIF) MOVING_GIF else ANIMATED, bytes)
        } else {
            keep(MOVING_GIF, toGif().second)
        }
        return withSoundOf(context, picture, clip, sticker, moving.durationMs)
    }

    fun isVideo(context: Context, source: Uri) = context.contentResolver.getType(source)?.startsWith("video/") == true

    /** Whether it now has its sound, or there was none. */
    private fun addSound(context: Context, sticker: File, moving: MovingPicture, stepMs: Int, read: () -> EncodedTrack?): Boolean = try {
        read()?.let { sound -> putSound(context, sticker) { StickerSound.writeVideo(it, moving, sound, stepMs) } }
        true
    } catch (_: Throwable) {
        // Without its sound it is a sticker all the same, even if it was the memory to end.
        false
    }

    /** A sticker made of another one of the user's goes on with the sound of that. */
    private fun withSoundOf(context: Context, source: Uri, clip: StickerClip, sticker: File, durationMs: Int): Boolean {
        val sound = own(context, source)?.let(::soundOf)?.takeIf { it.exists() && clip.withSound } ?: return true
        return addSound(context, sticker, MovingPicture.open(sticker.readBytes()), clip.stepMs) {
            val uri = Uri.fromFile(sound)
            val soundMs = durationMs(context, uri, "audio/")
            // One added later may be longer than what moves, which goes on under it: that is not cut.
            val isItsOwn = durationMs > 0 && soundMs <= durationMs + 2 * StickerClip.STEP_MS
            val from = if (isItsOwn) clip.fromMs else 0
            val length = if (isItsOwn) clip.sourceLengthMs(clip.count(durationMs.toLong())) else minOf(soundMs, clip.sourceLasting(StickerSound.MAX_MS))
            context.openMedia(uri).use { StickerSound.read(it, from, length, clip) }
        }
    }

    /** The user's sticker a picture is, if it is one. */
    fun own(context: Context, picture: Uri): File? =
        KiboClipboardProvider.stickerOf(context, picture)?.let { File(folder(context), it) }?.takeIf(File::exists)

    /** The video with the sound of a sticker, if it has one. */
    fun soundOf(sticker: File) = File(sticker.parentFile, sticker.name + SOUND)

    /**
     * Gives a sticker a part of the sound of a song or a video, unless once ready it is no longer [isWanted]. False
     * if there is none. Not for the main thread.
     */
    fun setSound(context: Context, sticker: File, source: Uri, fromMs: Int, lengthMs: Int, isWanted: () -> Boolean): Boolean {
        val sound = context.openMedia(source).use { StickerSound.read(it, fromMs, lengthMs) } ?: return false
        putSound(context, sticker) {
            StickerSound.writeVideo(it, MovingPicture.open(sticker.readBytes()), sound)
            if (!isWanted()) throw IOException("Given up")
        }
        return true
    }

    /** What a [StickerArchive] has as the sound of a sticker, unless there is one here. */
    fun restoreSound(context: Context, name: String, video: ByteArray) {
        val sticker = File(folder(context), name)
        val isMp4 = video.size > 8 && String(video, 4, 4, Charsets.US_ASCII) == "ftyp"
        if (isMp4 && !soundOf(sticker).exists()) putSound(context, sticker) { it.writeBytes(video) }
    }

    /** Puts one drawn by the user in [folder]. Not for the main thread. */
    fun addDrawing(context: Context, picture: Bitmap, folder: Int) = addNew(context, STILL, still(picture, StickerDesign.PLAIN), folder)

    /** Leaves a drawing where an app can be let in to read it, under the name it returns for [toSend]. Not for the main thread. */
    fun prepareDrawing(context: Context, picture: Bitmap): String {
        val old = System.currentTimeMillis() - DRAWN_KEPT_MS
        folder(context).listFiles { file -> DRAWN in file.name && file.lastModified() < old }?.forEach { it.delete() }
        return keep(context, DRAWN, still(picture, StickerDesign.PLAIN))
    }

    private fun addNew(context: Context, ending: String, bytes: ByteArray, folder: Int, words: List<String> = emptyList()): String {
        val name = keep(context, ending, bytes)
        // Adding one counts as a use.
        StickerFolders.recordUse(context, name)
        StickerFolders.move(context, listOf(name), folder)
        if (words.isNotEmpty()) StickerWords.set(context, mapOf(name to words))
        return name
    }

    /** Makes a sticker of a picture from a [StickerArchive] and tells its name; null if it is not one. */
    fun restore(context: Context, picture: ByteArray): String? = try {
        lateinit var found: ImageDecoder.ImageInfo
        // Decoded in any case: half a picture would show up as an empty sticker.
        val bitmap = decode(ImageDecoder.createSource(ByteBuffer.wrap(picture))) { found = it }
        val isSticker = found.mimeType == WEBP && found.size == Size(SIDE_PX, SIDE_PX) && picture.size <= MAX_BYTES
        when {
            movesAs(found) == GIF -> keep(context, MOVING_GIF, picture)
            movesAs(found) == WEBP -> keep(context, ANIMATED, picture)
            // As it is: it would lose some quality each time it is saved.
            isSticker -> keep(context, STILL, picture)
            else -> keep(context, STILL, still(bitmap, StickerDesign.PLAIN))
        }
    } catch (_: IOException) {
        null
    } catch (_: OutOfMemoryError) {
        // One picture too large even for the memory: the others may not be.
        null
    }

    private fun keep(context: Context, ending: String, bytes: ByteArray): String =
        "${System.nanoTime()}$ending".also { write(context, File(folder(context), it)) { file -> file.writeBytes(bytes) } }

    /** The kind of what moves and can be kept so. */
    fun movesAs(info: ImageDecoder.ImageInfo) = info.mimeType.takeIf { info.isAnimated && (it == GIF || it == WEBP) }

    private fun decode(
        source: ImageDecoder.Source,
        design: StickerDesign = StickerDesign.PLAIN,
        sidePx: Int = SIDE_PX,
        onInfo: (ImageDecoder.ImageInfo) -> Unit = {}
    ): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            onInfo(info)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            val longer = maxOf(size.width, size.height)
            val scale = minOf(design.sourceSide(size.width, size.height, sidePx).toFloat(), MAX_READ_PX) / longer
            decoder.setTargetSize((size.width * scale).toInt().coerceAtLeast(1), (size.height * scale).toInt().coerceAtLeast(1))
        }

    fun readAnimated(context: Context, picture: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(picture) ?: throw IOException("No longer there")
        return input.use { it.readUpTo(MAX_ANIMATED_BYTES) } ?: throw IOException("Too large")
    }

    private fun putSound(context: Context, sticker: File, make: (File) -> Unit) {
        write(context, soundOf(sticker), make)
        // Deleted from the keyboard while its sound was being made.
        if (!sticker.exists()) soundOf(sticker).delete()
    }

    /** Puts [file] in place only once whole: the keyboard may be reading the folder, and half a picture would pass for a sticker. */
    private fun write(context: Context, file: File, make: (File) -> Unit) {
        // Not in the cache folder: Android would go on counting it as cache.
        val unfinished = File(context.createDeviceProtectedStorageContext().filesDir, file.name)
        try {
            make(unfinished)
            if (!unfinished.renameTo(file)) throw IOException("Sticker not kept")
        } finally {
            unfinished.delete()
        }
    }

    private fun still(picture: Bitmap, design: StickerDesign): ByteArray {
        val sticker = Bitmap.createBitmap(SIDE_PX, SIDE_PX, Bitmap.Config.ARGB_8888)
        design.draw(Canvas(sticker), SIDE_PX.toFloat(), SIDE_PX.toFloat(), picture)
        var quality = 90
        while (true) {
            val bytes = sticker.toBytes(Bitmap.CompressFormat.WEBP_LOSSY, quality)
            if (bytes.size <= MAX_BYTES || quality <= 10) return bytes
            quality -= 15
        }
    }

    private fun Bitmap.toBytes(format: Bitmap.CompressFormat, quality: Int) =
        ByteArrayOutputStream().also { compress(format, quality, it) }.toByteArray()

    /** The file to send, and as what, to an app that takes [accepted] kinds of pictures; null if there is none it can take. */
    fun toSend(context: Context, name: String, accepted: List<String>): Pair<File, String>? {
        val file = File(folder(context), name)
        if (!file.exists()) return null
        val sound = soundToSend(context, name)
        if (sound != null && takesVideo(accepted)) {
            recordUse(context, name)
            return sound to VIDEO
        }
        val kind = kindToSend(name, accepted) ?: return null
        if (!name.endsWith(DRAWN)) recordUse(context, name)
        if (kind != PNG) return file to kind
        val png = pngOf(file)
        if (!png.exists()) {
            try {
                write(context, png) { it.writeBytes(decode(ImageDecoder.createSource(file)).toBytes(Bitmap.CompressFormat.PNG, 100)) }
            } catch (_: IOException) {
                return null
            }
        }
        return png to kind
    }

    fun takesVideo(accepted: List<String>) = accepted.any { it.covers(VIDEO) }

    /** Null for a sticker without a sound, or if they are to be sent silent. */
    fun soundToSend(context: Context, name: String): File? =
        soundOf(File(folder(context), name)).takeIf { KiboPrefs.STICKER_SOUND.get(context) && it.exists() }

    fun recordUse(context: Context, name: String) {
        File(folder(context), name).setLastModified(System.currentTimeMillis())
        StickerFolders.recordUse(context, name)
    }

    internal fun kindToSend(name: String, accepted: List<String>): String? {
        val own = typeOf(name)
        return when {
            WHATSAPP in accepted && own == WEBP && !name.endsWith(ANIMATED) -> WHATSAPP
            accepted.any { it.covers(own) } -> own
            accepted.any { it.covers(PNG) } -> PNG
            else -> null
        }
    }

    /** Whether a kind, maybe "image/" and a star, is or includes [kind]. */
    private fun String.covers(kind: String) = this == kind || this == "*/*" || endsWith("/*") && kind.startsWith(dropLast(1))

    fun typeOf(name: String) = when (name.substringAfterLast('.')) {
        "gif" -> GIF
        "png" -> PNG
        "mp4" -> VIDEO
        else -> WEBP
    }

    private fun pngOf(file: File) = File(file.parentFile, file.name + ".png")

    fun delete(context: Context, names: Collection<String>) {
        for (name in names) {
            val file = File(folder(context), name)
            pngOf(file).delete()
            soundOf(file).delete()
            file.delete()
        }
        StickerFolders.forget(context, names)
        StickerWords.forget(context, names)
        StickerCaptions.forget(context, names)
    }
}
