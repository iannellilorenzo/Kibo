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

/** The [Stickers], their sounds, folders and words as one ZIP to take to another phone, or to open and take the pictures from. */
internal object StickerArchive {
    const val MIME = "application/zip"
    private const val INDEX = "stickers.json"
    private const val FORMAT = "kibo-stickers"

    // More than anyone has: a file made to keep the phone busy stops there.
    private const val MAX_ENTRIES = 5000

    class Result(val added: Int, val alreadyHere: Int)

    fun write(context: Context, output: OutputStream) = ZipOutputStream(output).use { zip ->
        val files = Stickers.files(context)
        zip.putNextEntry(ZipEntry(INDEX))
        zip.write(index(context, files.map { it.name }).toString().toByteArray())
        zip.closeEntry()
        // Pictures are as small as they get.
        zip.setLevel(0)
        for (file in files) {
            zip.putNextEntry(ZipEntry(file.name).setLastModifiedTime(FileTime.fromMillis(file.lastModified())))
            file.inputStream().use { it.copyTo(zip) }
            val sound = Stickers.soundOf(file)
            // Right after its sticker, for the reader to know whose it is.
            if (sound.exists()) {
                zip.putNextEntry(ZipEntry(sound.name))
                sound.inputStream().use { it.copyTo(zip) }
            }
        }
    }

    private fun index(context: Context, names: List<String>): JSONObject {
        val places = StickerFolders.places(context)
        val captions = StickerCaptions.all(context)
        return JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("folders", JSONArray(StickerFolders.all(context).map { JSONObject().put("id", it.id).put("emoji", it.emoji) }))
            .put("stickers", JSONArray(names.map { name ->
                JSONObject().put("file", name).put("folder", places[name]?.folder).put("rank", places[name]?.rank)
                    .put("words", JSONArray(StickerWords.of(context, name))).put("caption", captions[name])
            }))
    }

    /**
     * Adds what is in a file [write] made to what is here, or the pictures of any other ZIP. [keep] makes a
     * sticker of a picture and tells its name, or null if it is not one.
     */
    fun read(context: Context, input: InputStream, keep: (ByteArray) -> String? = { Stickers.restore(context, it) }): Result {
        val here = Stickers.files(context).groupByTo(HashMap()) { it.length() }
        val names = HashMap<String, String>()
        var index: JSONObject? = null
        var added = 0
        var alreadyHere = 0
        try {
            // Names not marked as UTF-8 may be in any alphabet, and as UTF-8 they would end the reading.
            ZipInputStream(input, Charsets.ISO_8859_1).use { zip ->
                repeat(MAX_ENTRIES) {
                    val entry = zip.nextEntry ?: return@use
                    val bytes = if (entry.isDirectory) null else zip.readUpTo(Stickers.MAX_ANIMATED_BYTES)
                    val same = bytes?.let { here[it.size.toLong()] }?.find { it.readBytes().contentEquals(bytes) }
                    when {
                        bytes == null -> Unit
                        entry.name == INDEX -> index = parse(bytes)
                        entry.name.endsWith(Stickers.SOUND) ->
                            names[entry.name.removeSuffix(Stickers.SOUND)]?.let { Stickers.restoreSound(context, it, bytes) }
                        same != null -> {
                            alreadyHere++
                            names[entry.name] = same.name
                        }
                        else -> keep(bytes)?.let { name ->
                            added++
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
        index?.let { place(context, it, names) }
        return Result(added, alreadyHere)
    }

    private fun parse(bytes: ByteArray): JSONObject? = try {
        JSONObject(bytes.toString(Charsets.UTF_8)).takeIf { it.optString("format") == FORMAT }
    } catch (_: JSONException) {
        null
    }

    /** Puts the stickers in the folders they were in: those with the same emoji. [names] has their names here by those in the file. */
    private fun place(context: Context, index: JSONObject, names: Map<String, String>) {
        val folders = HashMap<Int, Int>()
        for (folder in index.objects("folders")) {
            val emoji = KiboPrefs.cleanEntryField(folder.optString("emoji")).take(MAX_EMOJI)
            if (emoji.isEmpty()) continue
            val here = StickerFolders.all(context).find { it.emoji == emoji } ?: StickerFolders.add(context, emoji)
            folders[folder.optInt("id")] = here.id
        }
        val stickers = index.objects("stickers").mapNotNull { sticker -> names[sticker.optString("file")]?.let { it to sticker } }
        StickerFolders.place(context, stickers.associate { (name, sticker) ->
            val rank = sticker.optDouble("rank").takeIf { it.isFinite() }
            name to StickerFolders.Place(folders[sticker.optInt("folder")] ?: StickerFolders.NONE, rank)
        })
        StickerWords.set(context, stickers.mapNotNull { (name, sticker) ->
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
