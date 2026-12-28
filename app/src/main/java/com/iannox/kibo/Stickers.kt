package com.iannox.kibo

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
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
    private const val THUMBNAIL_PX = 256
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

    fun file(context: Context, name: String) = File(folder(context), name)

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

    /** How it goes by itself; null if it does not move. Not for the main thread. */
    fun clipOf(context: Context, picture: Uri): StickerClip? = when {
        isVideo(context, picture) -> StickerClip()
        preview(context, picture, THUMBNAIL_PX).movesAs == null -> null
        else -> StickerClip(lengthMs = StickerClip.ALL_MS)
    }

    /** A small one, and whether it moves; null if it can not be read. Not for the main thread. */
    fun thumbnail(context: Context, picture: Uri): Pair<Bitmap, Boolean>? = try {
        if (isVideo(context, picture)) {
            MediaMetadataRetriever().use {
                it.setDataSource(context, picture)
                it.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, THUMBNAIL_PX, THUMBNAIL_PX)
            }?.let { it to true }
        } else {
            preview(context, picture, THUMBNAIL_PX).let { it.bitmap to (it.movesAs != null) }
        }
    } catch (_: Throwable) {
        // Adding it will say so.
        null
    }

    /** What moves, at any moment of it. Not for the main thread. */
    fun moving(context: Context, picture: Uri) = MovingPicture.open(readAnimated(context, picture))

    /** What goes over a sticker, moving if it does. Not for the main thread. */
    fun layerPicture(context: Context, picture: Uri): LayerPicture {
        val read = preview(context, picture, LayerPicture.MAX_PX.toInt())
        val moving = try {
            when (read.movesAs) {
                null -> null
                GIF -> readAnimated(context, picture)
                // A sticker may go backward, and a WebP would start over at each step.
                else -> MovingGif.of(moving(context, picture), StickerDesign.PLAIN, StickerClip(lengthMs = StickerClip.ALL_MS), MOVING_SIDES_PX).second
            }
        } catch (_: IOException) {
            // Too large, or not as it should be: its first moment is there all the same.
            null
        }
        return moving?.let(::LayerPicture)?.takeIf { it.canBeRead() } ?: LayerPicture(webp(read.bitmap)).also { it.at(0) }
    }

    /** The part of a video that goes over a sticker, without its sound. Not for the main thread. */
    fun layerVideo(context: Context, video: Uri, clip: StickerClip, onProgress: (Float) -> Unit) =
        LayerPicture(MovingGif.of(context, video, StickerDesign.PLAIN, clip, MOVING_SIDES_PX, onProgress = onProgress).second).also { it.at(0) }

    /** A file with the sound of the same part of it, if it has one. Not for the main thread. */
    fun layerSound(context: Context, video: Uri, clip: StickerClip): ByteArray? {
        val file = File.createTempFile("sound", null, context.cacheDir)
        return try {
            val length = clip.sourceLengthMs(clip.count(durationMs(context, video, "video/").toLong()))
            val sound = context.openMedia(video).use { StickerSound.read(it, clip.fromMs, length, clip) } ?: return null
            writeMp4(file, sound)
            file.readBytes()
        } catch (_: Throwable) {
            // Of a kind the phone can not read: the pictures do without it.
            null
        } finally {
            file.delete()
        }
    }

    /** The sounds of the pictures of [collage], each in its turn. False if one can not be read. */
    private fun writeInTurn(context: Context, collage: Collage, file: File): Boolean {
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
        } catch (_: Throwable) {
            // Of a kind the phone can not read, or it was the memory to end: the sticker does without it.
            false
        } finally {
            opened.forEach(AssetFileDescriptor::close)
            parts.forEach(File::delete)
        }
    }

    /** What the letters of a text are filled with: it does not move. Not for the main thread. */
    fun fillPicture(context: Context, picture: Uri) =
        LayerPicture(webp(preview(context, picture, LayerPicture.MAX_PX.toInt()).bitmap)).also { it.at(0) }

    fun webp(picture: Bitmap) = picture.toBytes(Bitmap.CompressFormat.WEBP_LOSSY, 90)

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
     * video is taken, but all of a picture that moves. With it, a still picture becomes a GIF too.
     * [edited] is the user's sticker being made anew, whose sound and [StickerProjects] it goes on with. False if it
     * had a sound that could not be kept. Not for the main thread.
     */
    fun add(
        context: Context,
        picture: Uri,
        folder: Int,
        design: StickerDesign = StickerDesign.PLAIN,
        words: List<String> = emptyList(),
        wanted: StickerClip? = null,
        edited: String? = null,
        onProgress: (Float) -> Unit = {}
    ): Boolean {
        val source = own(context, picture)
        // One made of another sticker has its texts in the picture.
        val before = if (source != null) StickerCaptions.of(context, source.name) else edited?.let { StickerProjects.read(context, it) }?.caption.orEmpty()
        val sound = edited?.let { StickerProjects.sound(context, it) }
            ?: source?.let(::soundOf)?.takeIf(File::exists)?.let { StickerProjects.Sound(it, isAdded = false) }
        var project: File? = null
        fun prepareProject(movesAs: String?, kept: StickerProjects.Sound? = sound) {
            project = StickerProjects.prepare(context, picture, movesAs, StickerProject(design, wanted, before), kept)
        }
        fun keep(ending: String, bytes: ByteArray): File {
            val name = addNew(context, ending, bytes, folder, words)
            project?.let { StickerProjects.keep(context, it, name) }
            StickerCaptions.set(context, mapOf(name to (listOf(before) + design.layers.mapNotNull { (it.content as? StickerText)?.written }).joinToString(" ")))
            return File(folder(context), name)
        }
        try {
            val clip = wanted ?: StickerClip(lengthMs = if (isVideo(context, picture)) StickerClip.DEFAULT_MS else StickerClip.ALL_MS)
            if (isVideo(context, picture)) {
                val length = clip.sourceLengthMs(clip.count(durationMs(context, picture, "video/").toLong()))
                // Already open: with the screen closed meanwhile, the right to read it is gone.
                return (if (clip.withSound && sound == null) context.openMedia(picture) else null).use { track ->
                    prepareProject(movesAs = null)
                    val (frames, gif) = MovingGif.of(context, picture, design, clip, MOVING_SIDES_PX, MAX_ANIMATED_BYTES, onProgress)
                    val sticker = keep(MOVING_GIF, gif)
                    if (track == null) withSound(context, sound, clip, sticker, 0)
                    else addSound(context, sticker, MovingPicture.of(frames), frames.stepMs) { StickerSound.read(track, clip.fromMs, length, clip) }
                }
            }
            fun toGif(moving: MovingPicture) = MovingGif.of(moving, design, clip, MOVING_SIDES_PX, MAX_ANIMATED_BYTES, onProgress).second
            Collage.open(context, picture)?.let { collage ->
                val moving = collage.picture()
                // That of one of its videos is in its own file.
                val added = sound?.takeIf { it.isAdded && it.file != null }
                prepareProject(movesAs = null, kept = added)
                val sticker = if (wanted == null && moving.still != null) keep(STILL, still(moving.still, design)) else keep(MOVING_GIF, toGif(moving))
                if (added != null) return withSound(context, added, clip, sticker, moving.durationMs)
                if (collage.heard.isEmpty()) return true
                val file = File.createTempFile("heard", null, context.cacheDir)
                try {
                    if (collage.inTurn && !writeInTurn(context, collage, file)) return false
                    if (!collage.inTurn) file.writeBytes(collage.heard.first().sound!!)
                    return withSound(context, StickerProjects.Sound(file, isAdded = false), clip, sticker, moving.durationMs)
                } finally {
                    file.delete()
                }
            }
            val read = read(context, picture, design, SIDE_PX)
            if (read.movesAs == null) {
                if (wanted != null || !design.changesNothing) prepareProject(movesAs = null)
                val sticker = if (wanted == null) keep(STILL, still(read.bitmap, design))
                else keep(MOVING_GIF, toGif(MovingPicture.of(read.bitmap)))
                return withSound(context, sound, clip, sticker, 0)
            }
            val bytes = readAnimated(context, picture)
            val moving = MovingPicture.open(bytes)
            val sticker = if (design.changesNothing && clip.keepsAll(moving.durationMs)) {
                keep(if (read.movesAs == GIF) MOVING_GIF else ANIMATED, bytes)
            } else {
                prepareProject(read.movesAs)
                keep(MOVING_GIF, toGif(moving))
            }
            return withSound(context, sound, clip, sticker, moving.durationMs)
        } finally {
            // By now it is with its sticker, if there is one.
            project?.deleteRecursively()
        }
    }

    fun isVideo(context: Context, source: Uri) = kindOf(context, source)?.startsWith("video/") == true

    /** As the app it is from tells. */
    private fun kindOf(context: Context, source: Uri): String? = context.contentResolver.getType(source)

    /** Whether it moves, as far as that can be told without reading it. */
    fun seemsMoving(context: Context, source: Uri) = kindOf(context, source)?.let { it == GIF || it.startsWith("video/") } == true

    /** Whether it now has its sound, or there was none. */
    private fun addSound(context: Context, sticker: File, moving: MovingPicture, stepMs: Int, read: () -> EncodedTrack?): Boolean = try {
        read()?.let { sound -> putSound(context, sticker) { StickerSound.writeVideo(it, moving, sound, stepMs) } }
        true
    } catch (_: Throwable) {
        // Without its sound it is a sticker all the same, even if it was the memory to end.
        false
    }

    /** A sticker made of another one of the user's goes on with the [sound] of that. */
    private fun withSound(context: Context, sound: StickerProjects.Sound?, clip: StickerClip, sticker: File, durationMs: Int): Boolean {
        val file = sound?.file?.takeIf { clip.withSound } ?: return true
        return addSound(context, sticker, MovingPicture.open(sticker.readBytes()), clip.stepMs) {
            val uri = Uri.fromFile(file)
            // Already as the user wants it.
            if (sound.isAdded) return@addSound context.openMedia(uri).use { StickerSound.read(it, 0, StickerSound.MAX_MS) }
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
        StickerProjects.soundChanged(context, sticker.name)
        return true
    }

    fun removeSound(context: Context, sticker: File) {
        soundOf(sticker).delete()
        StickerProjects.soundChanged(context, sticker.name)
    }

    /** What a [StickerArchive] has as the sound of a sticker, unless there is one here. */
    fun restoreSound(context: Context, name: String, video: ByteArray) {
        val sticker = File(folder(context), name)
        val isMp4 = video.size > 8 && String(video, 4, 4, Charsets.US_ASCII) == "ftyp"
        if (!isMp4 || soundOf(sticker).exists()) return
        putSound(context, sticker) { it.writeBytes(video) }
        StickerProjects.soundChanged(context, name)
    }

    /**
     * Only what is heard in the [video] a pack has as the sound of a sticker: what is seen in it might be anything, and
     * would be sent in place of the sticker.
     */
    fun takeSound(context: Context, name: String, video: ByteArray) {
        val received = File(context.createDeviceProtectedStorageContext().filesDir, "$name.received")
        try {
            received.writeBytes(video)
            setSound(context, File(folder(context), name), Uri.fromFile(received), 0, StickerSound.MAX_MS) { true }
        } catch (_: Throwable) {
            // Of a kind the phone can not read: the sticker does without it.
        } finally {
            received.delete()
        }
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
        StickerProjects.forget(context, names)
    }
}
