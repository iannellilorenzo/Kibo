package com.iannox.kibo.settings

import android.content.Context
import com.iannox.kibo.fonts.FontReader
import com.iannox.kibo.themes.KeyFonts
import com.iannox.kibo.themes.ThemeFile
import org.json.JSONArray
import org.json.JSONObject

/** The fonts the user added in a backup, under the numbers the settings and the themes know them by. */
internal object FontsBackup {
    private const val NUMBER = "number"

    // All of the backup is in the memory at once, a few times over: more so behind a password.
    private const val MAX_BYTES = 10 * 1024 * 1024L

    /** The small ones first, for as many as possible to have room. */
    private fun withRoom(context: Context): Set<Int> {
        var total = 0L
        return KeyFonts.own(context).map { it to KeyFonts.bytesOf(context, it) }.sortedBy { (_, bytes) -> bytes }
            .takeWhile { (_, bytes) -> total += bytes; total <= MAX_BYTES }
            .mapTo(HashSet()) { (font, _) -> font }
    }

    /** Null if there are none. */
    fun export(context: Context): JSONArray? {
        val fonts = KeyFonts.own(context).intersect(withRoom(context))
            .mapNotNull { number -> KeyFonts.export(context, number)?.let { ThemeFile.write(it).put(NUMBER, number) } }
        return if (fonts.isEmpty()) null else JSONArray(fonts)
    }

    /** The names of those a backup goes without. */
    fun withoutRoom(context: Context): List<String> =
        (KeyFonts.own(context) - withRoom(context)).mapNotNull { KeyFonts.nameOf(context, it) }

    /** Those not here yet. */
    fun newOf(context: Context, fonts: JSONArray): List<BackupItem> {
        val here = KeyFonts.own(context)
        return (0 until fonts.length()).mapNotNull(fonts::optJSONObject).filter { it.optInt(NUMBER) !in here }.map { BackupItem(idOf(it), it.optString("name")) }
    }

    fun idOf(font: JSONObject): String = font.optString(NUMBER)

    /** Has each one handed to [keep], which tells whether it was not here yet. Returns how many. */
    fun import(fonts: JSONArray, keep: (Int, FontReader.Family) -> Boolean): Int =
        (0 until fonts.length()).mapNotNull(fonts::optJSONObject).count { entry ->
            val number = entry.optInt(NUMBER)
            KeyFonts.isOwn(number) && ThemeFile.readFont(entry)?.let { keep(number, it) } == true
        }
}
