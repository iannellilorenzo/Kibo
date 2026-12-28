package com.iannox.kibo.stickers

import android.content.Context
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.prefs.cleanEntryField

/** What is written on each of the [Stickers], to search them by. Unlike [StickerWords], it does not offer them. */
internal object StickerCaptions {
    private const val KEY = "sticker_captions"

    fun of(context: Context, sticker: String): String = all(context)[sticker].orEmpty()

    @Synchronized
    fun set(context: Context, captions: Map<String, String>) =
        store(context, all(context) + captions.mapValues { (_, caption) -> cleanEntryField(caption.replace(SPACES, " ")).trim() })

    @Synchronized
    fun forget(context: Context, stickers: Collection<String>) = store(context, all(context) - stickers.toSet())

    fun all(context: Context): Map<String, String> = KiboPrefs.prefs(context).getString(KEY, null).orEmpty().split(ENTRY_SEP).mapNotNull { entry ->
        val fields = entry.split(SEP)
        if (fields.size < 2) null else fields[0] to fields[1]
    }.toMap()

    private fun store(context: Context, captions: Map<String, String>) = KiboPrefs.prefs(context).edit()
        .putString(KEY, captions.filterValues { it.isNotEmpty() }.entries.joinToString(ENTRY_SEP) { (sticker, caption) -> sticker + SEP + caption })
        .apply()

    private val SPACES = Regex("\\s+")
}
