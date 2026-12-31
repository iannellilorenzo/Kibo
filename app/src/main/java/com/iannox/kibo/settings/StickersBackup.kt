package com.iannox.kibo.settings

import android.content.Context
import com.iannox.kibo.stickers.StickerArchive
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.StickerSounds
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.ui.orNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import org.json.JSONObject

/** The stickers in the backup of the settings: the ZIP of a [StickerArchive], with how many it has for who opens the backup. */
internal object StickersBackup {
    const val STICKERS = "stickers"
    const val TEMPLATES = "templates"
    private const val ZIP = "zip"

    // All of the backup is in the memory at once, a few times over: the backup of the stickers alone is not.
    const val MAX_BYTES = 12 * 1024 * 1024

    private class Limited : ByteArrayOutputStream() {
        override fun write(from: ByteArray, at: Int, length: Int) {
            if (count + length > MAX_BYTES) throw IOException("Too many stickers")
            super.write(from, at, length)
        }
    }

    /** The stickers in a [folder], or in [StickerFolders.NONE], each with how much it takes. */
    class Group(val folder: Int, val sizes: Map<String, Long>) {
        val stickers get() = sizes.size
        val bytes get() = sizes.values.sum()
    }

    class Sizes(val groups: List<Group>, val templates: Long)

    /** Not for the main thread. */
    fun sizes(context: Context): Sizes {
        val places = StickerFolders.places(context)
        val byFolder = Stickers.files(context).groupBy { places[it.name]?.folder ?: StickerFolders.NONE }
        val groups = (StickerFolders.all(context).map { it.id } + StickerFolders.NONE).mapNotNull { folder ->
            byFolder[folder]?.let { files -> Group(folder, files.associate { it.name to StickerArchive.sizeInZip(it.length() + StickerSounds.of(it).length()) }) }
        }
        return Sizes(groups, StickerArchive.templatesSize(context))
    }

    /** Four for every three bytes, and one of 64 is a slash, which takes two. */
    fun charactersOf(bytes: Long): Int = (bytes * 4 / 3 * 65 / 64).toInt()

    /** Null if there are none, or too many. Those [leftOut] are as [itemsHere] knows them. */
    fun export(context: Context, leftOut: Set<String> = emptySet()): JSONObject? {
        val zip = Limited()
        val folders = StickerFolders.leftOutOf(context, StickerFolders.Backup.SETTINGS)
        val (stickers, templates) = orNull { StickerArchive.writeAll(context, zip, folders, leftOut, withTemplates = TEMPLATES_ID !in leftOut) } ?: return null
        if (stickers + templates == 0) return null
        return JSONObject().put(STICKERS, stickers).put(TEMPLATES, templates).put(ZIP, Base64.getEncoder().encodeToString(zip.toByteArray()))
    }

    /** For the templates, which are taken or left all together. */
    const val TEMPLATES_ID = "templates"

    /** All but what is in the folders [without], the last used first. */
    fun itemsHere(context: Context, without: Set<Int>): List<BackupItem> {
        val places = StickerFolders.places(context)
        val stickers = Stickers.files(context).filter { StickerArchive.isIn(it, places, without) }.sortedByDescending { it.lastModified() }
            .map { BackupItem(it.name, "", picture = it::readBytes) }
        val templates = StickerArchive.templatesCount(context)
        return if (templates == 0) stickers else stickers + BackupItem(TEMPLATES_ID, "", templates)
    }

    fun idOf(sticker: ByteArray) = "${sticker.size}:${sticker.contentHashCode()}"

    /** Adds those that are not here yet, but for the ones [leftOut]; [keep] is that of [StickerArchive.read]. Null for a broken one. */
    fun import(context: Context, saved: JSONObject, leftOut: Set<String>, keep: (ByteArray) -> String?): StickerArchive.Result? = orNull {
        StickerArchive.read(context, zipOf(saved), withTemplates = TEMPLATES_ID !in leftOut) { if (idOf(it) in leftOut) null else keep(it) }
    }

    /** See [StickerArchive.findNew]; null if they can not be read. */
    fun findNew(context: Context, saved: JSONObject, onNew: (ByteArray) -> Unit = {}): Pair<Int, Int>? =
        orNull { StickerArchive.findNew(context, zipOf(saved), onNew) }

    private fun zipOf(saved: JSONObject) = Base64.getDecoder().decode(saved.getString(ZIP)).inputStream()
}
