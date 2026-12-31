package com.iannox.kibo.stickers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.util.Size
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.media.MovingGif
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.media.openMedia
import com.iannox.kibo.stickers.design.LayerPicture
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.editor.StickerPreview
import com.iannox.kibo.ui.orNull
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
    const val STILL = ".webp"
    const val ANIMATED = ".moving.webp"
    const val MOVING_GIF = ".gif"
    // Tried in turn until the GIF is small enough.
    val MOVING_SIDES_PX = listOf(400, 320, 240, 176)
    /** Drawn to be sent and not kept. */
    private const val DRAWN = ".drawn.webp"
    private const val DRAWN_KEPT_MS = 24 * 60 * 60 * 1000L

    fun folder(context: Context) =
        File(context.createDeviceProtectedStorageContext().filesDir, "stickers").apply { mkdirs() }

    fun file(context: Context, name: String) = File(folder(context), name)

    /** Every one, without their sounds, the copies made by [toSend] and what [prepareDrawing] leaves. */
    fun files(context: Context): List<File> =
        folder(context).listFiles().orEmpty().filter { it.extension != "png" && !it.name.endsWith(StickerSounds.ENDING) && !it.name.endsWith(DRAWN) }

    /** Those in one of the [StickerFolders], or all, in the [order] the user wants or another. */
    fun all(context: Context, folder: Int, order: Int = StickerSettings.STICKER_ORDER.get(context)): List<String> =
        StickerFolders.sorted(context, files(context).associate { it.name to it.lastModified() }, folder, order)

    /** Those the text [before] the cursor offers, by their [StickerWords], in the same order. */
    fun calledBy(context: Context, before: String): List<String> = inOrder(context, StickerWords.calledBy(context, before))

    /** Those with one of the [StickerWords] that starts with [start]: first the ones it is a whole word of. */
    fun startingWith(context: Context, start: String): List<String> =
        (calledBy(context, start) + inOrder(context, StickerWords.startingWith(context, start))).distinct()

    /** Those of [names] still there, in the order the user wants. */
    private fun inOrder(context: Context, names: List<String>): List<String> {
        val files = names.map { File(folder(context), it) }.filter(File::exists)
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
    fun thumbnail(context: Context, picture: Uri): Pair<Bitmap, Boolean>? = orNull {
        // If it fails, adding it will say so.
        if (isVideo(context, picture)) {
            MediaMetadataRetriever().use {
                it.setDataSource(context, picture)
                it.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, THUMBNAIL_PX, THUMBNAIL_PX)
            }?.let { it to true }
        } else {
            preview(context, picture, THUMBNAIL_PX).let { it.bitmap to (it.movesAs != null) }
        }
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
            StickerSound.write(file, sound)
            file.readBytes()
        } catch (failure: Throwable) {
            // Of a kind the phone can not read: the pictures do without it.
            Log.w("Kibo", "No sound", failure)
            null
        } finally {
            file.delete()
        }
    }

    /** What the letters of a text are filled with: it does not move. Not for the main thread. */
    fun fillPicture(context: Context, picture: Uri) =
        LayerPicture(webp(preview(context, picture, LayerPicture.MAX_PX.toInt()).bitmap)).also { it.at(0) }

    fun webp(picture: Bitmap) = picture.toBytes(Bitmap.CompressFormat.WEBP_LOSSY, 90)

    /** As large as it takes for the part [design] keeps to fill [sidePx]. */
    fun read(context: Context, picture: Uri, design: StickerDesign, sidePx: Int): Picture {
        var movesAs: String? = null
        val bitmap = decode(ImageDecoder.createSource(context.contentResolver, picture), design, sidePx) { info ->
            movesAs = movesAs(info)
        }
        return Picture(bitmap, movesAs)
    }

    fun isVideo(context: Context, source: Uri) = kindOf(context, source)?.startsWith("video/") == true

    /** As the app it is from tells. */
    private fun kindOf(context: Context, source: Uri): String? = context.contentResolver.getType(source)

    /** Whether it moves, as far as that can be told without reading it. */
    fun seemsMoving(context: Context, source: Uri) = kindOf(context, source)?.let { it == GIF || it.startsWith("video/") } == true

    /** The user's sticker a picture is, if it is one. */
    fun own(context: Context, picture: Uri): File? =
        KiboClipboardProvider.stickerOf(context, picture)?.let { File(folder(context), it) }?.takeIf(File::exists)

    /** Puts one drawn by the user in [folder]. Not for the main thread. */
    fun addDrawing(context: Context, picture: Bitmap, folder: Int) = addNew(context, STILL, still(picture, StickerDesign.PLAIN), folder)

    /** Leaves a drawing where an app can be let in to read it, under the name it returns for [toSend]. Not for the main thread. */
    fun prepareDrawing(context: Context, picture: Bitmap): String {
        val old = System.currentTimeMillis() - DRAWN_KEPT_MS
        folder(context).listFiles { file -> DRAWN in file.name && file.lastModified() < old }?.forEach { it.delete() }
        return keep(context, DRAWN, still(picture, StickerDesign.PLAIN))
    }

    /** Puts what is in [bytes] in [folder], offered by [words], and tells its name. */
    fun addNew(context: Context, ending: String, bytes: ByteArray, folder: Int, words: List<String> = emptyList()): String {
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

    /** Puts [file] in place only once whole: the keyboard may be reading the folder, and half a picture would pass for a sticker. */
    fun write(context: Context, file: File, make: (File) -> Unit) {
        // Not in the cache folder: Android would go on counting it as cache.
        val unfinished = File(context.createDeviceProtectedStorageContext().filesDir, file.name)
        try {
            make(unfinished)
            if (!unfinished.renameTo(file)) throw IOException("Sticker not kept")
        } finally {
            unfinished.delete()
        }
    }

    fun still(picture: Bitmap, design: StickerDesign): ByteArray {
        val sticker = Bitmap.createBitmap(SIDE_PX, SIDE_PX, Bitmap.Config.ARGB_8888)
        design.draw(Canvas(sticker), SIDE_PX.toFloat(), SIDE_PX.toFloat(), picture)
        var quality = 90
        while (true) {
            val bytes = sticker.toBytes(Bitmap.CompressFormat.WEBP_LOSSY, quality)
            if (bytes.size <= MAX_BYTES || quality <= 10) return bytes
            quality -= 15
        }
    }

    fun Bitmap.toBytes(format: Bitmap.CompressFormat, quality: Int): ByteArray =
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
        StickerSounds.of(File(folder(context), name)).takeIf { StickerSettings.STICKER_SOUND.get(context) && it.exists() }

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
            StickerSounds.of(file).delete()
            file.delete()
        }
        StickerFolders.forget(context, names)
        StickerWords.forget(context, names)
        StickerCaptions.forget(context, names)
        StickerProjects.forget(context, names)
    }
}
