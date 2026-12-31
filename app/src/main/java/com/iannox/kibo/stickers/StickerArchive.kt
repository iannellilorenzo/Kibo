package com.iannox.kibo.stickers

import android.content.Context
import com.iannox.kibo.R
import com.iannox.kibo.prefs.cleanEntryField
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.themes.readyToShare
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
 * from. Those of a single folder are a pack, for someone else; it may also have [StickerTemplates], or only one of them.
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

    class Result(val added: Int, val alreadyHere: Int, val templates: StickerTemplates.Kept) {
        val isEmpty get() = added + alreadyHere + templates.run { added + alreadyHere + leftOut } == 0
        val addsNothing get() = added + templates.added == 0

        /** What came of a file that is not empty. */
        fun tell(context: Context): String = with(context.resources) {
            listOfNotNull(
                if (added > 0) getQuantityString(R.plurals.stickers_imported, added, added) else null,
                if (templates.added > 0) getQuantityString(R.plurals.templates_imported, templates.added, templates.added) else null,
                if (templates.leftOut > 0) getString(R.string.templates_left_out, StickerTemplates.MAX) else null
            ).ifEmpty { listOf(getString(if (alreadyHere > 0) R.string.stickers_all_here else R.string.templates_all_here)) }.joinToString(". ")
        }
    }

    /** What a pack has, for the user to tell whether to add it. */
    class Contents(
        val emoji: String,
        val stickers: Int,
        val hasSounds: Boolean,
        val hasWords: Boolean,
        val pictures: List<ByteArray>,
        val templates: Int,
        /** Of some of them. */
        val designs: List<StickerDesign>
    )

    fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "shared_stickers")

    /** Leaves the pack of a folder where another app can be let in to read it; null without stickers in it. Not for the main thread. */
    fun prepare(context: Context, folder: StickerFolder, withWords: Boolean, withSounds: Boolean): File? {
        if (Stickers.all(context, folder.id).isEmpty()) return null
        return prepare(context, folder.emoji) { write(context, it, folder, withWords, withSounds) }
    }

    /** The same with a single [template], called [name], and no stickers. */
    fun prepare(context: Context, name: String, template: StickerProject): File? =
        prepare(context, name) { output ->
            ZipOutputStream(output).use {
                it.putIndex(JSONObject())
                it.putTemplate(0, template)
            }
        }

    private fun prepare(context: Context, name: String, write: (OutputStream) -> Unit): File? {
        val pack = File(folder(context).readyToShare(), "Kibo $name.zip")
        // An app may still be reading the one shared before.
        val unfinished = File(pack.path + ".unfinished")
        unfinished.outputStream().use(write)
        return pack.takeIf(unfinished::renameTo)
    }

    private fun ZipOutputStream.putIndex(index: JSONObject) {
        putNextEntry(ZipEntry(INDEX))
        write(index.put("format", FORMAT).put("version", 1).toString().toByteArray())
        closeEntry()
        // Pictures are as small as they get.
        setLevel(0)
    }

    private fun ZipOutputStream.putTemplate(n: Int, template: StickerProject) = template.write { name, bytes ->
        putNextEntry(ZipEntry(StickerTemplates.entry(n, name)))
        write(bytes)
    }

    /**
     * All of them, or a pack of one [folder]: that does not tell when and how much each is used. Also the [templates]
     * the user wants, by their ids, maybe not [withPhotos] of theirs, and not what is in the folders [without], nor the
     * stickers [leftOut] by the names of their files.
     * Returns how many stickers and templates it wrote.
     */
    fun write(
        context: Context,
        output: OutputStream,
        folder: StickerFolder? = null,
        withWords: Boolean = true,
        withSounds: Boolean = true,
        templates: List<String> = emptyList(),
        withPhotos: Boolean = true,
        without: Set<Int> = emptySet(),
        leftOut: Set<String> = emptySet()
    ): Pair<Int, Int> = ZipOutputStream(output).use { zip ->
        val now = System.currentTimeMillis()
        val files: List<File>
        val folders: List<StickerFolder>
        if (folder == null) {
            val places = StickerFolders.places(context)
            files = Stickers.files(context).filter { it.name !in leftOut && isIn(it, places, without) }
            folders = StickerFolders.all(context).filter { it.id !in without }
        } else {
            files = Stickers.all(context, folder.id).map { File(Stickers.folder(context), it) }
            folders = listOf(folder)
        }
        zip.putIndex(index(context, files.map { it.name }, folders, isPack = folder != null, withWords))
        for ((i, file) in files.withIndex()) {
            // In a pack only their order is left, a whole second apart as ZIP files count them.
            val usedAt = if (folder == null) file.lastModified() else now - i * 1000L
            zip.putNextEntry(ZipEntry(file.name).setLastModifiedTime(FileTime.fromMillis(usedAt)))
            file.inputStream().use { it.copyTo(zip) }
            val sound = StickerSounds.of(file)
            // Right after its sticker, for the reader to know whose it is.
            if (withSounds && sound.exists()) {
                zip.putNextEntry(ZipEntry(sound.name))
                sound.inputStream().use { it.copyTo(zip) }
            }
        }
        val templatesWritten = templates.withIndex().count { (n, id) ->
            // One made only of photos has nothing left without them.
            val template = StickerTemplates.kept(context, id, withPhotos)?.takeUnless { it.isEmpty } ?: return@count false
            zip.putTemplate(n, template)
            true
        }
        files.size to templatesWritten
    }

    /** Whether the [sticker] is in none of the folders [without]. */
    fun isIn(sticker: File, places: Map<String, StickerFolders.Place>, without: Set<Int>) =
        (places[sticker.name]?.folder ?: StickerFolders.NONE) !in without

    // The last ones made come first, also where they are added one by one.
    private fun exportedTemplates(context: Context) =
        if (StickerSettings.BACKUP_TEMPLATES.get(context)) StickerTemplates.all(context).asReversed() else emptyList()

    /**
     * All of them but those in the folders [without] and those [leftOut], with what the user wants of the templates.
     * Returns how many stickers and templates that was.
     */
    fun writeAll(
        context: Context, output: OutputStream, without: Set<Int> = emptySet(), leftOut: Set<String> = emptySet(), withTemplates: Boolean = true
    ) = write(
        context, output, templates = if (withTemplates) exportedTemplates(context) else emptyList(),
        withPhotos = StickerSettings.BACKUP_TEMPLATE_PHOTOS.get(context), without = without, leftOut = leftOut
    )

    /** How many templates [writeAll] would write. */
    fun templatesCount(context: Context): Int {
        val withPhotos = StickerSettings.BACKUP_TEMPLATE_PHOTOS.get(context)
        return exportedTemplates(context).count { StickerTemplates.kept(context, it, withPhotos)?.isEmpty == false }
    }

    /**
     * About how much a file of [bytes] takes in the ZIP, with what is said of it there: rather more than less, for a
     * limit not to come as a surprise. Even as they are, files are cut in blocks of 32 KB or so, each with a few bytes more.
     */
    fun sizeInZip(bytes: Long): Long = bytes + bytes / 4096 + 512

    /** How many bytes the templates take in [writeAll]. */
    fun templatesSize(context: Context): Long {
        val withPhotos = StickerSettings.BACKUP_TEMPLATE_PHOTOS.get(context)
        var total = 0L
        for (id in exportedTemplates(context)) {
            StickerTemplates.kept(context, id, withPhotos)?.takeUnless { it.isEmpty }?.write { _, bytes -> total += sizeInZip(bytes.size.toLong()) }
        }
        return total
    }

    /**
     * Another text whenever [writeAll] has something else to write, but for when and how much each is used: that
     * changes with every one sent. Null if there is nothing.
     */
    fun state(context: Context, without: Set<Int> = emptySet(), leftOut: Set<String> = emptySet(), withTemplates: Boolean = true): String? {
        val places = StickerFolders.places(context)
        val files = Stickers.files(context).filter { it.name !in leftOut && isIn(it, places, without) }.sortedBy { it.name }
        val templates = if (withTemplates) exportedTemplates(context) else emptyList()
        if (files.isEmpty() && templates.isEmpty()) return null
        val captions = StickerCaptions.all(context)
        val stickers = files.map {
            val sound = StickerSounds.of(it)
            listOf(it.name, it.length(), sound.length(), sound.lastModified(), places[it.name]?.folder ?: StickerFolders.NONE, StickerWords.of(context, it.name), captions[it.name])
        }
        val folders = StickerFolders.all(context).filter { it.id !in without }
        return listOf(stickers, folders, templates, StickerSettings.BACKUP_TEMPLATE_PHOTOS.get(context)).toString()
    }

    private fun index(context: Context, names: List<String>, folders: List<StickerFolder>, isPack: Boolean, withWords: Boolean): JSONObject {
        val places = StickerFolders.places(context)
        val captions = StickerCaptions.all(context)
        return JSONObject()
            .put("folders", JSONArray(folders.map { JSONObject().put("id", it.id).put("emoji", it.emoji) }))
            .put("stickers", JSONArray(names.map { name ->
                JSONObject().put("file", name).put("folder", places[name]?.folder).put("rank", places[name]?.rank.takeUnless { isPack })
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
        withTemplates: Boolean = true,
        keep: (ByteArray) -> String? = { Stickers.restore(context, it) }
    ): Result = StickerTemplates.Received(context).use { read(context, input, isPack, withWords, withTemplates, it, keep) }

    private fun read(
        context: Context,
        input: InputStream,
        isPack: Boolean,
        withWords: Boolean,
        withTemplates: Boolean,
        templates: StickerTemplates.Received,
        keep: (ByteArray) -> String?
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
                    if (templates.take(entry.name, zip)) return@repeat
                    val bytes = if (entry.isDirectory) null else zip.readUpTo(Stickers.MAX_ANIMATED_BYTES)
                    val same = bytes?.let { here[it.size.toLong()] }?.find { it.readBytes().contentEquals(bytes) }
                    when {
                        bytes == null -> Unit
                        entry.name == INDEX -> index = parse(bytes)
                        entry.name.endsWith(StickerSounds.ENDING) ->
                            names[entry.name.removeSuffix(StickerSounds.ENDING)]?.let {
                                if (!isPack) StickerSounds.restore(context, it, bytes) else if (it in new) StickerSounds.take(context, it, bytes)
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
        return Result(new.size, alreadyHere, if (withTemplates) templates.keep(fromSomeoneElse = isPack) else StickerTemplates.Kept(0, 0, 0))
    }

    /** Hands [onNew] each sticker of a file [writeAll] made that is not here yet. Returns how many of them there are, and of the templates. */
    fun findNew(context: Context, input: InputStream, onNew: (ByteArray) -> Unit): Pair<Int, Int> = StickerTemplates.Received(context).use { templates ->
        val here = Stickers.files(context).groupBy { it.length() }
        var stickers = 0
        ZipInputStream(input, Charsets.ISO_8859_1).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                if (name == INDEX || name.endsWith(StickerSounds.ENDING) || templates.take(name, zip)) continue
                val bytes = zip.readUpTo(Stickers.MAX_ANIMATED_BYTES) ?: continue
                if (here[bytes.size.toLong()].orEmpty().none { it.readBytes().contentEquals(bytes) }) {
                    stickers++
                    onNew(bytes)
                }
            }
        }
        stickers to templates.countNew()
    }

    /** Null if [input] is not a file [write] made. Of its pictures, and of its templates, the first [shown]. */
    fun peek(context: Context, input: InputStream, shown: Int): Contents? = StickerTemplates.Received(context).use { peek(input, shown, it) }

    private fun peek(input: InputStream, shown: Int, templates: StickerTemplates.Received): Contents? {
        var index: JSONObject? = null
        var stickers = 0
        var hasSounds = false
        val pictures = ArrayList<ByteArray>()
        try {
            PackStream(input).use { zip ->
                repeat(MAX_ENTRIES) {
                    val entry = zip.nextEntry ?: return@use
                    if (index != null && templates.take(entry.name, zip)) return@repeat
                    val bytes = zip.readUpTo(Stickers.MAX_ANIMATED_BYTES) ?: return@repeat
                    when {
                        entry.name == INDEX -> index = parse(bytes)
                        // It comes first: this may be any ZIP, of any size.
                        index == null -> return null
                        entry.name.endsWith(StickerSounds.ENDING) -> hasSounds = true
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
        val found = index ?: return null
        val designs = templates.read().take(shown).map { it.design.readable() }.toList()
        if (stickers == 0 && designs.isEmpty()) return null
        return Contents(
            emoji = found.objects("folders").singleOrNull()?.let(::emojiOf).orEmpty(),
            stickers, hasSounds,
            hasWords = found.objects("stickers").any { (it.optJSONArray("words")?.length() ?: 0) > 0 },
            pictures, templates.count, designs
        )
    }

    /** Empty if it is anything else: a file someone made may have words there, or a path. */
    private fun emojiOf(folder: JSONObject) = cleanEntryField(folder.optString("emoji")).take(MAX_EMOJI)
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
        val filled = index.objects("stickers").map { it.optInt("folder") }.toSet()
        for (folder in index.objects("folders")) {
            val id = folder.optInt("id")
            // One that was empty comes along, but not one whose stickers were all left out.
            if (id !in used && (isPack || id in filled)) continue
            val emoji = emojiOf(folder)
            if (emoji.isEmpty()) continue
            val here = StickerFolders.all(context).find { it.emoji == emoji } ?: StickerFolders.add(context, emoji)
            folders[id] = here.id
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
