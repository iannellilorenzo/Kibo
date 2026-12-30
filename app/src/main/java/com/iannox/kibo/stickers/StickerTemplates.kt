package com.iannox.kibo.stickers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerText
import com.iannox.kibo.themes.KeyFonts
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream

/** What the user made of a picture, kept to make it of others: each a [StickerProject] without a picture. */
internal object StickerTemplates {
    const val MAX = 30
    private const val UNFINISHED = ".unfinished"

    private fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "sticker_templates")

    /** The last ones made first. */
    fun all(context: Context): List<String> =
        folder(context).list().orEmpty().filterNot { it.endsWith(UNFINISHED) }.sortedDescending()

    /** Null if it can not be read any more. Not for the main thread. */
    fun read(context: Context, id: String): StickerProject? =
        kept(context, id)?.run { StickerProject(design.readable(), clip, caption) }

    /** As it is kept, pictures that can not be shown included unless not [withPhotos]; null if it can not be read. Not for the main thread. */
    fun kept(context: Context, id: String, withPhotos: Boolean = true): StickerProject? =
        StickerProject.read(File(folder(context), id)) { StickerText.typeface(context, it) }?.let { if (withPhotos) it else it.withoutPhotos() }

    /** Not for the main thread. */
    @Synchronized
    fun add(context: Context, template: StickerProject) {
        // Left there if Android closed Kibo meanwhile.
        folder(context).listFiles { file -> file.name.endsWith(UNFINISHED) }?.forEach { it.deleteRecursively() }
        // Some at once would have the same.
        val id = "${maxOf(System.currentTimeMillis(), (all(context).firstOrNull()?.toLongOrNull() ?: 0) + 1)}"
        val unfinished = File(folder(context), id + UNFINISHED)
        try {
            if (!unfinished.mkdirs()) throw IOException("No folder")
            template.write(unfinished)
            if (!unfinished.renameTo(File(folder(context), id))) throw IOException("Not kept")
        } finally {
            unfinished.deleteRecursively()
        }
    }

    /** Not for the main thread. */
    fun delete(context: Context, id: String) = File(folder(context), id).deleteRecursively()

    /** What [design] makes of a [picture], or of a gray one, for the user to tell which it is. */
    fun sample(design: StickerDesign, picture: Bitmap?): Bitmap {
        val under = picture ?: Bitmap.createBitmap(SAMPLE_PX, SAMPLE_PX, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF9E9E9E.toInt()) }
        val (width, height) = design.size(under.width, under.height, SAMPLE_PX)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { design.draw(Canvas(it), width.toFloat(), height.toFloat(), under) }
    }

    /** The name in a [StickerArchive] of a [file] of its [n]th template. */
    fun entry(n: Int, file: String) = "templates/$n/$file"

    private val ENTRY = Regex("templates/(\\d{1,4})/(${Regex.escape(StickerProject.FILE)}|layer\\d)")

    /** What a [StickerArchive] has of them, apart until all of it is here. Not for the main thread. */
    class Received(private val context: Context) : Closeable {
        private val folder = File(context.createDeviceProtectedStorageContext().cacheDir, "templates${System.nanoTime()}")
        val count get() = folder.list().orEmpty().size

        /** False if [name] is not that of a part of one. */
        fun take(name: String, input: InputStream): Boolean {
            val (n, file) = ENTRY.matchEntire(name)?.destructured ?: return false
            val template = File(folder, n)
            // Without one of its files it will not be read.
            val bytes = if (template.exists() || count < MAX) input.readUpTo(Stickers.MAX_ANIMATED_BYTES) else null
            if (bytes != null) {
                template.mkdirs()
                File(template, file).writeBytes(bytes)
            }
            return true
        }

        /** Those that can be used, one at a time: each may have some large pictures. */
        fun read(): Sequence<StickerProject> = folder.listFiles().orEmpty().sortedBy { it.name.toInt() }.asSequence().mapNotNull { template ->
            StickerProject.read(template) { StickerText.typeface(context, it) }?.takeIf { it.isSound }
        }

        private fun printsHere() = all(context).mapNotNullTo(HashSet()) { kept(context, it)?.let(::print) }

        fun countNew(): Int = if (count == 0) 0 else printsHere().let { here -> read().count { print(it) !in here } }

        /** Adds those that are not here yet, and tells how many, until there are [MAX]. */
        fun keep(fromSomeoneElse: Boolean): Kept {
            val here = printsHere()
            var room = MAX - all(context).size
            var added = 0
            var alreadyHere = 0
            var leftOut = 0
            for (received in read()) {
                val template = if (fromSomeoneElse) received.withUsualFonts(context) else received
                when {
                    print(template) in here -> alreadyHere++
                    room == 0 -> leftOut++
                    else -> {
                        add(context, template)
                        here += print(template)
                        room--
                        added++
                    }
                }
            }
            return Kept(added, alreadyHere, leftOut)
        }

        override fun close() {
            folder.deleteRecursively()
        }
    }

    class Kept(val added: Int, val alreadyHere: Int, val leftOut: Int)

    /** The same for two that are the same. */
    private fun print(template: StickerProject): List<Any> = buildList {
        template.write { name, bytes -> add(Triple(name, bytes.size, bytes.contentHashCode())) }
    }

    /** The number of a font the user added is that of another one, or of none, on another phone. */
    private fun StickerProject.withUsualFonts(context: Context) = StickerProject(design.copy(layers = design.layers.map { layer ->
        val text = layer.content as? StickerText
        if (text == null || !KeyFonts.isOwn(text.look.font)) return@map layer
        layer.copy(content = text.copy(look = text.look.copy(font = StickerText.MEME_FONT, typeface = StickerText.typeface(context, StickerText.MEME_FONT))))
    }), clip, caption)

    private const val SAMPLE_PX = 280
}
