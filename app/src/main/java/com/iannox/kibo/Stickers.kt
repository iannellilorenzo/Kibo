package com.iannox.kibo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** The pictures the user made stickers of, copied where the keyboard can always read them. */
internal object Stickers {
    private const val WEBP = "image/webp"
    const val GIF = "image/gif"
    private const val PNG = "image/png"

    /** How WhatsApp calls a picture it should show as a sticker and not as a photo. */
    private const val WHATSAPP = "image/webp.wasticker"

    // What WhatsApp asks of a sticker; the other apps take any.
    private const val SIDE_PX = 512
    private const val PREVIEW_PX = 1024
    // A small part of a picture asks for more of it, up to this.
    private const val MAX_READ_PX = 2048f
    private const val MAX_BYTES = 100_000
    private const val MAX_ANIMATED_BYTES = 8 * 1024 * 1024
    private const val STILL = ".webp"
    private const val ANIMATED = ".moving.webp"

    fun folder(context: Context) =
        File(context.createDeviceProtectedStorageContext().filesDir, "stickers").apply { mkdirs() }

    /** Those in one of the [StickerFolders], or all, in the order the user wants. */
    fun all(context: Context, folder: Int): List<String> {
        // Not the copies made by [toSend].
        val files = folder(context).listFiles().orEmpty().filter { it.extension != "png" }
        return StickerFolders.sorted(context, files.associate { it.name to it.lastModified() }, folder)
    }

    /** If it moves and can be kept so, the first moment of it, and [movesAs] its kind. */
    class Picture(val bitmap: Bitmap, val movesAs: String?)

    /** For [StickerPreview], where any part of it may be brought closer. Not for the main thread. */
    fun preview(context: Context, picture: Uri) = read(context, picture, StickerCut.Whole, PREVIEW_PX)

    /** As large as it takes for the part [cut] keeps to fill [sidePx]. */
    private fun read(context: Context, picture: Uri, cut: StickerCut, sidePx: Int): Picture {
        var movesAs: String? = null
        val bitmap = decode(ImageDecoder.createSource(context.contentResolver, picture), cut, sidePx) { info ->
            if (info.isAnimated && (info.mimeType == GIF || info.mimeType == WEBP)) movesAs = info.mimeType
        }
        return Picture(bitmap, movesAs)
    }

    /** Puts [picture] in one of the [StickerFolders], or in none, made into [design] if it does not move. Not for the main thread. */
    fun add(context: Context, picture: Uri, folder: Int, design: StickerDesign = StickerDesign()) {
        val read = read(context, picture, design.cut, SIDE_PX)
        val (ending, bytes) = when (read.movesAs) {
            GIF -> ".gif" to readAnimated(context, picture)
            WEBP -> ANIMATED to readAnimated(context, picture)
            else -> STILL to still(read.bitmap, design)
        }
        val name = "${System.nanoTime()}$ending"
        write(File(folder(context), name), bytes)
        // Adding one counts as a use.
        StickerFolders.recordUse(context, name)
        StickerFolders.move(context, listOf(name), folder)
    }

    private fun decode(
        source: ImageDecoder.Source,
        cut: StickerCut = StickerCut.Whole,
        sidePx: Int = SIDE_PX,
        onInfo: (ImageDecoder.ImageInfo) -> Unit = {}
    ): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            onInfo(info)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            val scale = minOf(sidePx / cut.area(size.width, size.height).side, MAX_READ_PX / maxOf(size.width, size.height))
            decoder.setTargetSize((size.width * scale).toInt().coerceAtLeast(1), (size.height * scale).toInt().coerceAtLeast(1))
        }

    /** Read in pieces: Android 12 has no readNBytes, and the picture may be of any size. */
    private fun readAnimated(context: Context, picture: Uri): ByteArray {
        val read = ByteArrayOutputStream()
        val input = context.contentResolver.openInputStream(picture) ?: throw IOException("No longer there")
        input.use {
            val chunk = ByteArray(64 * 1024)
            var count = it.read(chunk)
            while (count != -1) {
                if (read.size() + count > MAX_ANIMATED_BYTES) throw IOException("Too large")
                read.write(chunk, 0, count)
                count = it.read(chunk)
            }
        }
        return read.toByteArray()
    }

    /** Leaves nothing behind if it fails: half a picture on a full phone would pass for a sticker. */
    private fun write(file: File, bytes: ByteArray) {
        try {
            file.writeBytes(bytes)
        } catch (e: IOException) {
            file.delete()
            throw e
        }
    }

    private fun still(picture: Bitmap, design: StickerDesign): ByteArray {
        val sticker = Bitmap.createBitmap(SIDE_PX, SIDE_PX, Bitmap.Config.ARGB_8888)
        design.draw(Canvas(sticker), SIDE_PX.toFloat(), picture)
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
        val kind = kindToSend(name, accepted) ?: return null
        file.setLastModified(System.currentTimeMillis())
        StickerFolders.recordUse(context, name)
        if (kind != PNG) return file to kind
        val png = pngOf(file)
        if (!png.exists()) {
            try {
                write(png, decode(ImageDecoder.createSource(file)).toBytes(Bitmap.CompressFormat.PNG, 100))
            } catch (_: IOException) {
                return null
            }
        }
        return png to kind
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
        else -> WEBP
    }

    private fun pngOf(file: File) = File(file.parentFile, file.name + ".png")

    fun delete(context: Context, names: Collection<String>) {
        for (name in names) {
            val file = File(folder(context), name)
            pngOf(file).delete()
            file.delete()
        }
        StickerFolders.forget(context, names)
    }
}
