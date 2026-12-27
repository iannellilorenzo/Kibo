package com.iannox.kibo

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.attribute.FileTime
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The [Stickers], their sounds, folders and words as one ZIP to take to another phone, or to open and take the pictures
 * from. Those of a single folder are a pack, for someone else.
 */
internal object StickerArchive {
    const val MIME = "application/zip"
    private const val INDEX = "stickers.json"
    private const val FORMAT = "kibo-stickers"

    // More than anyone has: a file made to keep the phone busy stops there.
    private const val MAX_ENTRIES = 5000
    private const val MAX_PACK_BYTES = 500L * 1024 * 1024

    /** Ends, as if cut short, past what a pack may take: also what is skipped has to be unpacked. */
    private class PackStream(input: InputStream) : ZipInputStream(input, Charsets.ISO_8859_1) {
        private var left = MAX_PACK_BYTES

        override fun read(into: ByteArray, from: Int, length: Int): Int {
            val count = super.read(into, from, length)
            left -= maxOf(count, 0)
            if (left < 0) throw IOException("Too large")
            return count
        }
    }

    class Result(val added: Int, val alreadyHere: Int)

    /** What a pack has, for the user to tell whether to add it. */
    class Contents(val emoji: String, val stickers: Int, val hasSounds: Boolean, val hasWords: Boolean, val pictures: List<ByteArray>)

    fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "shared_stickers")

    /** Leaves the pack of a folder where another app can be let in to read it; null without stickers in it. Not for the main thread. */
    fun prepare(context: Context, folder: StickerFolder, withWords: Boolean, withSounds: Boolean): File? {
        if (Stickers.all(context, folder.id).isEmpty()) return null
        val pack = File(folder(context).readyToShare(), "Kibo ${folder.emoji}.zip")
        // An app may still be reading the one shared before.
        val unfinished = File(pack.path + ".unfinished")
        unfinished.outputStream().use { write(context, it, folder, withWords, withSounds) }
        return pack.takeIf(unfinished::renameTo)
    }

    /** All of them, or a pack of one [folder]: that does not tell when and how much each is used. */
    fun write(
        context: Context,
        output: OutputStream,
        folder: StickerFolder? = null,
        withWords: Boolean = true,
        withSounds: Boolean = true
    ) = ZipOutputStream(output).use { zip ->
        val now = System.currentTimeMillis()
        val files = if (folder == null) Stickers.files(context) else Stickers.all(context, folder.id).map { File(Stickers.folder(context), it) }
        zip.putNextEntry(ZipEntry(INDEX))
        zip.write(index(context, files.map { it.name }, folder, withWords).toString().toByteArray())
        zip.closeEntry()
        // Pictures are as small as they get.
        zip.setLevel(0)
        for ((i, file) in files.withIndex()) {
            // In a pack only their order is left, a whole second apart as ZIP files count them.
            val usedAt = if (folder == null) file.lastModified() else now - i * 1000L
            zip.putNextEntry(ZipEntry(file.name).setLastModifiedTime(FileTime.fromMillis(usedAt)))
            file.inputStream().use { it.copyTo(zip) }
            val sound = Stickers.soundOf(file)
            // Right after its sticker, for the reader to know whose it is.
            if (withSounds && sound.exists()) {
                zip.putNextEntry(ZipEntry(sound.name))
                sound.inputStream().use { it.copyTo(zip) }
            }
        }
    }

    private fun index(context: Context, names: List<String>, only: StickerFolder?, withWords: Boolean): JSONObject {
        val places = StickerFolders.places(context)
        val captions = StickerCaptions.all(context)
        return JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("folders", JSONArray((if (only == null) StickerFolders.all(context) else listOf(only)).map { JSONObject().put("id", it.id).put("emoji", it.emoji) }))
            .put("stickers", JSONArray(names.map { name ->
                JSONObject().put("file", name).put("folder", places[name]?.folder).put("rank", places[name]?.rank.takeIf { only == null })
                    .put("words", if (withWords) JSONArray(StickerWords.of(context, name)) else null).put("caption", captions[name])
            }))
    }

    /**
     * Adds what is in a file [write] made to what is here, or the pictures of any other ZIP. [keep] makes a
     * sticker of a picture and tells its name, or null if it is not one. From a pack, made by someone
     * else, only what is heard is taken of the sounds. Without [withWords], none of them is offered by what is written.
     */
    fun read(
        context: Context,
        input: InputStream,
        isPack: Boolean = false,
        withWords: Boolean = true,
        keep: (ByteArray) -> String? = { Stickers.restore(context, it) }
    ): Result {
        val here = Stickers.files(context).groupByTo(HashMap()) { it.length() }
        val names = HashMap<String, String>()
        var index: JSONObject? = null
        val new = HashSet<String>()
        var alreadyHere = 0
        try {
            // Names not marked as UTF-8 may be in any alphabet, and as UTF-8 they would end the reading.
            (if (isPack) PackStream(input) else ZipInputStream(input, Charsets.ISO_8859_1)).use { zip ->
                repeat(MAX_ENTRIES) {
                    val entry = zip.nextEntry ?: return@use
                    val bytes = if (entry.isDirectory) null else zip.readUpTo(Stickers.MAX_ANIMATED_BYTES)
                    val same = bytes?.let { here[it.size.toLong()] }?.find { it.readBytes().contentEquals(bytes) }
                    when {
                        bytes == null -> Unit
                        entry.name == INDEX -> index = parse(bytes)
                        entry.name.endsWith(Stickers.SOUND) ->
                            names[entry.name.removeSuffix(Stickers.SOUND)]?.let {
                                if (!isPack) Stickers.restoreSound(context, it, bytes) else if (it in new) Stickers.takeSound(context, it, bytes)
                            }
                        same != null -> {
                            alreadyHere++
                            names[entry.name] = same.name
                        }
                        else -> keep(bytes)?.let { name ->
                            new += name
                            names[entry.name] = name
                            val file = File(Stickers.folder(context), name)
                            // From a wrong clock it may be before 1970, which files refuse, or in the future, first for years.
                            entry.lastModifiedTime?.let { file.setLastModified(it.toMillis().coerceIn(0, System.currentTimeMillis())) }
                            here.getOrPut(file.length()) { ArrayList() } += file
                        }
                    }
                }
            }
        } catch (_: IOException) {
            // Cut short or broken: what came before is still good.
        }
        index?.let { place(context, it, names, isPack, withWords) }
        return Result(new.size, alreadyHere)
    }

    /** Null if [input] is not a file [write] made. Of its pictures, the first [shown]. */
    fun peek(input: InputStream, shown: Int): Contents? {
        var index: JSONObject? = null
        var stickers = 0
        var hasSounds = false
        val pictures = ArrayList<ByteArray>()
        try {
            PackStream(input).use { zip ->
                repeat(MAX_ENTRIES) {
                    val entry = zip.nextEntry ?: return@use
                    val bytes = zip.readUpTo(Stickers.MAX_ANIMATED_BYTES) ?: return@repeat
                    when {
                        entry.name == INDEX -> index = parse(bytes)
                        // It comes first: this may be any ZIP, of any size.
                        index == null -> return null
                        entry.name.endsWith(Stickers.SOUND) -> hasSounds = true
                        else -> {
                            stickers++
                            if (pictures.size < shown) pictures += bytes
                        }
                    }
                }
            }
        } catch (_: IOException) {
            // What came before can still be added.
        }
        val found = index?.takeIf { stickers > 0 } ?: return null
        return Contents(
            emoji = found.objects("folders").singleOrNull()?.let(::emojiOf).orEmpty(),
            stickers, hasSounds,
            hasWords = found.objects("stickers").any { (it.optJSONArray("words")?.length() ?: 0) > 0 },
            pictures
        )
    }

    /** Empty if it is anything else: a file someone made may have words there, or a path. */
    private fun emojiOf(folder: JSONObject) = KiboPrefs.cleanEntryField(folder.optString("emoji")).take(MAX_EMOJI)
        .takeIf { emoji -> emoji.none { it == '/' || it.isWhitespace() || it.isLetter() && it != 'ℹ' } }.orEmpty()

    private fun parse(bytes: ByteArray): JSONObject? = try {
        JSONObject(bytes.toString(Charsets.UTF_8)).takeIf { it.optString("format") == FORMAT }
    } catch (_: JSONException) {
        null
    }

    /** Puts the stickers in the folders they were in: those with the same emoji. [names] has their names here by those in the file. */
    private fun place(context: Context, index: JSONObject, names: Map<String, String>, isPack: Boolean, withWords: Boolean) {
        val folders = HashMap<Int, Int>()
        val stickers = index.objects("stickers").mapNotNull { sticker -> names[sticker.optString("file")]?.let { it to sticker } }
        val used = stickers.map { (_, sticker) -> sticker.optInt("folder") }.toSet()
        for (folder in index.objects("folders")) {
            if (isPack && folder.optInt("id") !in used) continue
            val emoji = emojiOf(folder)
            if (emoji.isEmpty()) continue
            val here = StickerFolders.all(context).find { it.emoji == emoji } ?: StickerFolders.add(context, emoji)
            folders[folder.optInt("id")] = here.id
        }
        StickerFolders.place(context, stickers.associate { (name, sticker) ->
            val rank = sticker.optDouble("rank").takeIf { it.isFinite() }
            name to StickerFolders.Place(folders[sticker.optInt("folder")] ?: StickerFolders.NONE, rank)
        })
        if (withWords) StickerWords.set(context, stickers.mapNotNull { (name, sticker) ->
            val words = sticker.optJSONArray("words") ?: return@mapNotNull null
            // The words it already has here stay.
            if (StickerWords.of(context, name).isNotEmpty()) return@mapNotNull null
            name to StickerWords.parse((0 until words.length()).joinToString(",", transform = words::optString))
        }.toMap())
        val captions = StickerCaptions.all(context)
        StickerCaptions.set(context, stickers.filter { (name) -> name !in captions }.associate { (name, sticker) ->
            name to sticker.optString("caption").take(MAX_CAPTION)
        })
    }

    private fun JSONObject.objects(name: String): List<JSONObject> =
        optJSONArray(name)?.let { array -> (0 until minOf(array.length(), MAX_ENTRIES)).mapNotNull(array::optJSONObject) }.orEmpty()

    // The longest are families: seven characters joined, most of them two units long.
    private const val MAX_EMOJI = 32
    private const val MAX_CAPTION = 1500
}

/** All that is left, or null past [maxBytes]. Read in pieces: Android 12 has no readNBytes, and there may be any amount. */
internal fun InputStream.readUpTo(maxBytes: Int): ByteArray? {
    val read = ByteArrayOutputStream()
    val chunk = ByteArray(64 * 1024)
    var count = read(chunk)
    while (count != -1) {
        if (read.size() + count > maxBytes) return null
        read.write(chunk, 0, count)
        count = read(chunk)
    }
    return read.toByteArray()
}
