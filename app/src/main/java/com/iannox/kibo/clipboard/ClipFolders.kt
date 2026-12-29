package com.iannox.kibo.clipboard

import android.content.Context
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP

/** Some of the pinned clips together. Those of a folder that [keepsForever] stay until the user deletes them. */
internal data class ClipFolder(val id: Int, val name: String, val color: Int, val keepsForever: Boolean = false)

/** The folders of the [ClipboardHistory]; which one a clip is in, the clip itself tells. */
internal object ClipFolders {
    /** In no folder. */
    const val NONE = 0
    const val MAX_NAME = 24

    // In backups only with the clips chosen for them, see [ClipBackup].
    const val KEY = "clipboard_folders"
    private const val KEY_LAST = "clipboard_last_folder"

    fun all(context: Context): List<ClipFolder> =
        KiboPrefs.prefs(context).getString(KEY, null).orEmpty().split(ENTRY_SEP).mapNotNull { entry ->
            val fields = entry.split(SEP)
            if (fields.size != 4) return@mapNotNull null
            ClipFolder(fields[0].toIntOrNull() ?: return@mapNotNull null, fields[3], fields[1].toIntOrNull() ?: 0, fields[2] == "1")
        }

    fun find(context: Context, id: Int): ClipFolder? = all(context).find { it.id == id }

    /** Those whose clips no timer takes away. */
    fun forever(context: Context): Set<Int> = all(context).filter { it.keepsForever }.mapTo(HashSet()) { it.id }

    /** A new one if its id is [NONE]. */
    fun save(context: Context, folder: ClipFolder): ClipFolder {
        val folders = all(context)
        val named = folder.copy(name = folder.name.filterNot(Char::isISOControl).trim().take(MAX_NAME))
        if (folder.id == NONE) {
            return named.copy(id = (folders.maxOfOrNull { it.id } ?: NONE) + 1).also { store(context, folders + it) }
        }
        // Before the folder changes: the timers of what it kept have long run out.
        if (!named.keepsForever && folder.id in forever(context)) ClipboardHistory.restartTimers(context, folder.id)
        store(context, folders.map { if (it.id == folder.id) named else it })
        return named
    }

    /** Puts those with these [ids] in this order; any other follows them. */
    fun arrange(context: Context, ids: List<Int>) {
        val folders = all(context)
        val placed = ids.mapNotNull { id -> folders.find { it.id == id } }
        store(context, placed + (folders - placed.toSet()))
    }

    /** The one the clipboard opens on, as [ClipboardSettings.CLIP_OPENS] says. */
    fun first(context: Context): Int = when (ClipboardSettings.CLIP_OPENS.get(context)) {
        ClipboardSettings.OPENS_FIRST_FOLDER -> all(context).firstOrNull()?.id
        ClipboardSettings.OPENS_LAST -> KiboPrefs.prefs(context).getInt(KEY_LAST, NONE).takeIf { find(context, it) != null }
        else -> null
    } ?: NONE

    fun onOpened(context: Context, id: Int) = KiboPrefs.prefs(context).edit().putInt(KEY_LAST, id).apply()

    /** Its clips stay pinned, in no folder. */
    fun delete(context: Context, id: Int) {
        ClipboardHistory.restartTimers(context, id, into = NONE)
        store(context, all(context).filter { it.id != id })
    }

    private fun store(context: Context, folders: List<ClipFolder>) = KiboPrefs.prefs(context).edit()
        .putString(KEY, folders.joinToString(ENTRY_SEP) { "${it.id}$SEP${it.color}$SEP${if (it.keepsForever) 1 else 0}$SEP${it.name}" })
        .apply()
}
