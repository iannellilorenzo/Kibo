package com.iannox.kibo.stickers.whatsapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.settings.StickersBackup
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.StickersHere
import com.iannox.kibo.stickers.readUpTo
import com.iannox.kibo.ui.orNull

/**
 * The stickers WhatsApp keeps, sent and received, in a folder of its own. Android lets Kibo read it, and nothing else of
 * WhatsApp's, once the user has picked it among the files.
 */
internal object WhatsAppStickers {
    /** One in the folder, by the [id] Android knows it by. */
    class Found(val id: String, val bytes: Long, val at: Long)

    private const val KEY_FOLDER = "whatsapp_stickers_folder"

    /** Those that could not be kept as they were, each with the sticker made of it: that is no longer the same. */
    private const val KEY_REDRAWN = "whatsapp_stickers_redrawn"

    /** Until when the user knows of those in the folder: 0 before they were ever looked for. */
    private const val KEY_SEEN = "whatsapp_stickers_seen"
    private const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION
    private const val STORAGE = "com.android.externalstorage.documents"

    // Past the folder itself, for who picks the one it is in.
    private const val DEPTH = 2
    private const val MOST = 5000

    /** Asks for the folder of [app], one of [WhatsAppPacks.APPS], from the folder itself: there is only to say yes. */
    fun ask(app: String): Intent {
        val name = if (app == WhatsAppPacks.APPS[0]) "WhatsApp" else "WhatsApp Business"
        val folder = DocumentsContract.buildDocumentUri(STORAGE, "primary:Android/media/$app/$name/Media/$name Stickers")
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder)
    }

    /** The one the user picked, as long as Android still lets Kibo in. */
    fun folder(context: Context): Uri? {
        val picked = KiboPrefs.prefs(context).getString(KEY_FOLDER, null)?.let(Uri::parse) ?: return null
        return picked.takeIf { context.contentResolver.persistedUriPermissions.any { it.uri == picked && it.isReadPermission } }
    }

    fun keep(context: Context, folder: Uri) {
        val before = folder(context)
        context.contentResolver.takePersistableUriPermission(folder, READ)
        KiboPrefs.prefs(context).edit().putString(KEY_FOLDER, folder.toString()).apply()
        if (before != null && before != folder) orNull { context.contentResolver.releasePersistableUriPermission(before, READ) }
    }

    /** The last ones first; null if the [folder] can not be read. Not for the main thread. */
    fun all(context: Context, folder: Uri): List<Found>? {
        val found = ArrayList<Found>()
        var level = listOf(DocumentsContract.getTreeDocumentId(folder))
        for (depth in 0..DEPTH) {
            val within = level.map { orNull { list(context, folder, it, found) } }
            if (depth == 0 && within[0] == null) return null
            level = within.filterNotNull().flatten()
        }
        return found.sortedByDescending { it.at }.take(MOST)
    }

    /** Adds to [found] the stickers in a folder and returns the folders in it. */
    private fun list(context: Context, tree: Uri, id: String, found: MutableList<Found>): List<String>? {
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED
        )
        return context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)?.use { row ->
            val folders = ArrayList<String>()
            while (row.moveToNext()) {
                if (row.getString(1) == Document.MIME_TYPE_DIR) folders += row.getString(0)
                else if (row.getString(2).orEmpty().endsWith(Stickers.STILL, ignoreCase = true) && row.getLong(3) in 1..Stickers.MAX_ANIMATED_BYTES) {
                    found += Found(row.getString(0), row.getLong(3), row.getLong(4))
                }
            }
            folders
        }
    }

    fun read(context: Context, folder: Uri, id: String): ByteArray? = orNull {
        context.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(folder, id))?.use { it.readUpTo(Stickers.MAX_ANIMATED_BYTES) }
    }

    /** Those of [found] the user does not have yet. Not for the main thread. */
    fun new(context: Context, folder: Uri, found: List<Found>): List<Found> {
        val here = StickersHere(context)
        val redrawn = redrawn(context)
        val sizes = redrawn.keys.mapTo(HashSet()) { it.substringBefore(':') }
        return found.filterNot { one ->
            (here.mayHave(one.bytes) || "${one.bytes}" in sizes) && read(context, folder, one.id)?.let { here.same(it) != null || StickersBackup.idOf(it) in redrawn } == true
        }
    }

    /** Those that came since the user last knew of them, and are not here yet. Not for the main thread. */
    fun news(context: Context): List<Found> {
        val folder = folder(context) ?: return emptyList()
        val seen = seenUntil(context)
        if (seen == 0L) {
            // All were on show as some were picked, before Kibo took note of it.
            markSeen(context)
            return emptyList()
        }
        return new(context, folder, all(context, folder).orEmpty().filter { it.at > seen })
    }

    fun seenUntil(context: Context) = KiboPrefs.prefs(context).getLong(KEY_SEEN, 0)

    /** The user knows of all those there were [until] then. */
    fun markSeen(context: Context, until: Long = System.currentTimeMillis()) = KiboPrefs.prefs(context).edit().putLong(KEY_SEEN, until).apply()

    /** The names of the stickers still here, by what they were in WhatsApp. */
    private fun redrawn(context: Context): Map<String, String> =
        KiboPrefs.prefs(context).getString(KEY_REDRAWN, null).orEmpty().split(ENTRY_SEP).filter { SEP in it }
            .associate { it.substringBefore(SEP) to it.substringAfter(SEP) }.filterValues { Stickers.file(context, it).exists() }

    /**
     * Makes them the user's, in the sticker folder [into], for as long as it [isWanted]. Returns how many that was.
     * Not for the main thread.
     */
    fun add(context: Context, folder: Uri, stickers: List<Found>, into: Int, isWanted: () -> Boolean, onProgress: (Float) -> Unit): Int {
        val here = StickersHere(context)
        val added = ArrayList<String>()
        val redrawn = HashMap(redrawn(context))
        for ((i, sticker) in stickers.withIndex()) {
            if (!isWanted()) break
            // WhatsApp may have the same one twice.
            val bytes = read(context, folder, sticker.id)?.takeIf { here.same(it) == null && StickersBackup.idOf(it) !in redrawn }
            val name = bytes?.let { Stickers.restore(context, it) }
            if (name != null) {
                val file = Stickers.file(context, name)
                // In the order they have in WhatsApp, after those just used.
                file.setLastModified(sticker.at.coerceIn(0, System.currentTimeMillis()))
                if (file.length() == bytes.size.toLong()) here += file else redrawn[StickersBackup.idOf(bytes)] = name
                added += name
            }
            onProgress((i + 1f) / stickers.size)
        }
        StickerFolders.move(context, added, into)
        KiboPrefs.prefs(context).edit().putString(KEY_REDRAWN, redrawn.entries.joinToString(ENTRY_SEP) { (id, name) -> "$id$SEP$name" }).apply()
        return added.size
    }
}
