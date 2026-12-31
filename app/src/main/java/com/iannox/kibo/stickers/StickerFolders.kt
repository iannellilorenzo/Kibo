package com.iannox.kibo.stickers

import android.content.Context
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow

/** Some of the [Stickers] together, under an emoji: with the panel in place of the keys, no name can be written. */
internal data class StickerFolder(val id: Int, val emoji: String)

/** The folders of the [Stickers], which of them each one is in, and how much it is used. */
internal object StickerFolders {
    /** In no folder. As the one on show, all of them. */
    const val NONE = 0

    // Not in backups: the pictures are not either.
    private const val KEY_FOLDERS = "sticker_folders"
    private const val KEY_STICKERS = "sticker_uses"

    /** The backups that may go without some folders, each with where it is kept which. */
    enum class Backup(internal val key: String) {
        SETTINGS("sticker_folders_not_in_backup"),
        AUTOMATIC("sticker_folders_not_in_auto_backup")
    }

    /** After this long a use counts half. */
    private const val HALF_LIFE_MS = 14.0 * 24 * 60 * 60 * 1000

    /** The higher its [rank], the more a sticker is used; null if no use of it was ever counted. */
    class Place(val folder: Int, val rank: Double?)

    fun all(context: Context): List<StickerFolder> =
        KiboPrefs.prefs(context).getString(KEY_FOLDERS, null).orEmpty().split(ENTRY_SEP).mapNotNull { entry ->
            val fields = entry.split(SEP)
            val id = fields[0].toIntOrNull() ?: return@mapNotNull null
            StickerFolder(id, fields.getOrNull(1) ?: return@mapNotNull null)
        }

    fun find(context: Context, id: Int): StickerFolder? = all(context).find { it.id == id }

    // An import adds folders off the main thread, where the user may be changing others.
    @Synchronized
    fun add(context: Context, emoji: String): StickerFolder {
        val folders = all(context)
        return StickerFolder((folders.maxOfOrNull { it.id } ?: NONE) + 1, emoji).also { store(context, folders + it) }
    }

    @Synchronized
    fun rename(context: Context, id: Int, emoji: String) =
        store(context, all(context).map { if (it.id == id) it.copy(emoji = emoji) else it })

    /** Puts them in the [order] of their ids; one that is not there, made meanwhile, goes last. */
    @Synchronized
    fun arrange(context: Context, order: List<Int>) =
        store(context, all(context).sortedBy { folder -> order.indexOf(folder.id).takeIf { it != -1 } ?: order.size })

    /** Its stickers stay, in no folder. */
    @Synchronized
    fun delete(context: Context, id: Int) {
        store(context, all(context).filter { it.id != id })
        // Its number may go to the next one made.
        for (backup in Backup.entries) leaveOutOf(context, backup, leftOutOf(context, backup) - id)
        change(context) { entries -> entries.replaceAll { _, entry -> if (entry.folder == id) Place(NONE, entry.rank) else entry } }
    }

    /** The folders whose stickers a [backup] goes without, or [NONE] for those in none: a new one is in it. */
    fun leftOutOf(context: Context, backup: Backup): Set<Int> =
        KiboPrefs.prefs(context).getString(backup.key, null).orEmpty().split(',').mapNotNullTo(HashSet()) { it.toIntOrNull() }

    fun leaveOutOf(context: Context, backup: Backup, folders: Set<Int>) =
        KiboPrefs.prefs(context).edit().putString(backup.key, folders.joinToString(",")).apply()

    private fun store(context: Context, folders: List<StickerFolder>) =
        KiboPrefs.prefs(context).edit().putString(KEY_FOLDERS, folders.joinToString(ENTRY_SEP) { "${it.id}$SEP${it.emoji}" }).apply()

    /** Those of [stickers], file names with the time each was last used, that are in [folder], in the [order] the user wants or another. */
    fun sorted(context: Context, stickers: Map<String, Long>, folder: Int, order: Int = StickerSettings.STICKER_ORDER.get(context)): List<String> {
        val entries = entries(context)
        val shown = stickers.keys.filter { folder == NONE || entries[it]?.folder == folder }
        if (order == StickerSettings.STICKERS_LAST_USED) return shown.sortedByDescending(stickers::getValue)
        return shown.sortedByDescending { entries[it]?.rank ?: rankAfterUse(null, stickers.getValue(it)) }
    }

    fun move(context: Context, stickers: Collection<String>, folder: Int) = change(context) { entries ->
        // Deleted while pictures were being added to it, its number would go to the next one made.
        val existing = find(context, folder)?.id ?: NONE
        for (sticker in stickers) entries[sticker] = Place(existing, entries[sticker]?.rank)
    }

    fun recordUse(context: Context, sticker: String, nowMs: Long = System.currentTimeMillis()) = change(context) { entries ->
        val before = entries[sticker]
        entries[sticker] = Place(before?.folder ?: NONE, rankAfterUse(before?.rank, nowMs))
    }

    fun forget(context: Context, stickers: Collection<String>) = change(context) { it.keys.removeAll(stickers.toSet()) }

    /**
     * The logarithm of the uses so far, each halved every [HALF_LIFE_MS]. Counted from a fixed day and not
     * from today, so that two stickers keep their order until one of them is used, and none has to be updated.
     */
    private fun rankAfterUse(before: Double?, nowMs: Long): Double {
        val now = nowMs / HALF_LIFE_MS
        // From the larger one: from a clock gone back to 1970 the power would be infinite, and stay so.
        return if (before == null) now else maxOf(before, now) + log2(1 + 2.0.pow(-abs(before - now)))
    }

    /** Where each sticker is, by its file name. */
    fun places(context: Context): Map<String, Place> = entries(context)

    /** What a sticker already has stays: it only gets the folder or the rank it is without. */
    fun place(context: Context, stickers: Map<String, Place>) = change(context) { entries ->
        for ((sticker, place) in stickers) {
            val before = entries[sticker]
            entries[sticker] = Place(before?.folder?.takeIf { it != NONE } ?: place.folder, before?.rank ?: place.rank)
        }
    }

    private fun entries(context: Context): MutableMap<String, Place> =
        KiboPrefs.prefs(context).getString(KEY_STICKERS, null).orEmpty().split(ENTRY_SEP).mapNotNull { entry ->
            val fields = entry.split(SEP)
            if (fields.size != 3) return@mapNotNull null
            fields[0] to Place(fields[1].toIntOrNull() ?: NONE, fields[2].toDoubleOrNull())
        }.toMap(LinkedHashMap())

    // Pictures are added off the main thread, which may be moving others.
    @Synchronized
    private fun change(context: Context, edit: (MutableMap<String, Place>) -> Unit) {
        val entries = entries(context).also(edit)
        KiboPrefs.prefs(context).edit()
            .putString(KEY_STICKERS, entries.entries.joinToString(ENTRY_SEP) { (name, entry) -> "$name$SEP${entry.folder}$SEP${entry.rank ?: ""}" })
            .apply()
    }
}
