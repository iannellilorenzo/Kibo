package com.iannox.kibo.clipboard

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.os.Build
import android.provider.MediaStore.Images.Media
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.ui.orNull

/** Puts new screenshots in the [ClipboardHistory] by themselves, as Gboard does, with no "Copy" to tap. */
internal object Screenshots {
    private const val KEY_LAST_SEEN_ID = "clipboard_last_seen_media_id"
    /** The first time, older ones are history and not news. */
    private const val FIRST_TIME_MS = 15_000L
    private const val RECENT_MS = 120_000L

    val readPermission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun canRead(context: Context): Boolean =
        context.checkSelfPermission(readPermission) == PackageManager.PERMISSION_GRANTED

    /** Whether they are wanted, and only Android's permission is missing. */
    fun needAccess(context: Context): Boolean = ClipboardSettings.CLIPBOARD_SCREENSHOTS.get(context) && !canRead(context)

    /** Whether it brought any in. Not for the main thread. */
    fun sync(context: Context): Boolean {
        if (!ClipboardSettings.CLIPBOARD_SCREENSHOTS.get(context) || !canRead(context) || Incognito.untilMs(context) == Long.MAX_VALUE) return false
        return orNull {
            val lastSeen = KiboPrefs.prefs(context).getLong(KEY_LAST_SEEN_ID, -1L).takeIf { it >= 0 }
                ?: lastBefore(context, System.currentTimeMillis() - FIRST_TIME_MS).also { remember(context, it) }
            importAfter(context, lastSeen)
        } ?: false
    }

    private fun remember(context: Context, id: Long) = KiboPrefs.prefs(context).edit().putLong(KEY_LAST_SEEN_ID, id).apply()

    /** The last picture added before [timeMs], 0 if there is none. */
    private fun lastBefore(context: Context, timeMs: Long): Long =
        query(context, arrayOf(Media._ID), "${Media.DATE_ADDED} < ?", arrayOf(timeMs / 1000L), "${Media._ID} DESC") {
            if (it.moveToFirst()) it.getLong(0) else 0L
        } ?: 0L

    private fun importAfter(context: Context, lastSeen: Long): Boolean {
        // MediaStore counts in whole seconds: the one incognito ended in is left out with it.
        val since = maxOf((System.currentTimeMillis() - RECENT_MS) / 1000L, Incognito.untilMs(context) / 1000L + 1)
        var importedAny = false
        var seen = lastSeen
        query(
            context,
            arrayOf(Media._ID, Media.RELATIVE_PATH, Media.DISPLAY_NAME, Media.IS_PENDING),
            "${Media._ID} > ? AND ${Media.DATE_ADDED} >= ?", arrayOf(lastSeen, since),
            "${Media._ID} ASC"
        ) { found ->
            while (found.moveToNext()) {
                // Still being written by SystemUI: it is told of again once done.
                if (found.getInt(3) != 0) break
                seen = found.getLong(0)
                if (!isScreenshot(path = found.getString(1).orEmpty(), name = found.getString(2).orEmpty())) continue
                val picture = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, seen)
                if (ClipboardHistory.recordImage(context, picture) == ClipboardHistory.Picture.SAVED) importedAny = true
            }
        }
        if (seen > lastSeen) remember(context, seen)
        return importedAny
    }

    private fun isScreenshot(path: String, name: String) =
        path.contains("screenshot", ignoreCase = true) || name.startsWith("Screenshot", ignoreCase = true)

    private fun <T> query(
        context: Context, columns: Array<String>, where: String, args: Array<Long>, order: String, read: (Cursor) -> T
    ): T? = context.contentResolver
        .query(Media.EXTERNAL_CONTENT_URI, columns, where, Array(args.size) { args[it].toString() }, order)
        ?.use(read)
}
