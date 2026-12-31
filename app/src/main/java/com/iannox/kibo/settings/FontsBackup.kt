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

    /** Those the user did not [leave out][leftOut]. */
    private fun wanted(context: Context, leftOut: Set<String>) = KeyFonts.own(context).filter { "$it" !in leftOut }

    /** The small ones first, for as many as possible to have room. */
    private fun withRoom(context: Context, leftOut: Set<String>): Set<Int> {
        var total = 0L
        return wanted(context, leftOut).map { it to KeyFonts.bytesOf(context, it) }.sortedBy { (_, bytes) -> bytes }
            .takeWhile { (_, bytes) -> total += bytes; total <= MAX_BYTES }
            .mapTo(HashSet()) { (font, _) -> font }
    }

    /** Null if there are none. */
    fun export(context: Context, leftOut: Set<String> = emptySet()): JSONArray? {
        val fonts = KeyFonts.own(context).intersect(withRoom(context, leftOut))
            .mapNotNull { number -> KeyFonts.export(context, number)?.let { ThemeFile.write(it).put(NUMBER, number) } }
        return if (fonts.isEmpty()) null else JSONArray(fonts)
    }

    /** The names of those a backup goes without. */
    fun withoutRoom(context: Context, leftOut: Set<String> = emptySet()): List<String> =
        (wanted(context, leftOut) - withRoom(context, leftOut)).mapNotNull { KeyFonts.nameOf(context, it) }

    /** Also those there is no room for, which there may be with others left out. */
    fun itemsHere(context: Context): List<BackupItem> =
        KeyFonts.own(context).mapNotNull { font -> KeyFonts.nameOf(context, font)?.let { BackupItem("$font", it) } }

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
