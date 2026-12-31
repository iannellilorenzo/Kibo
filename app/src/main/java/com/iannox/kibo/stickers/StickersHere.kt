package com.iannox.kibo.stickers

import android.content.Context
import java.io.File

/** The user's stickers, to tell whether a picture is one of them: only those of the same size are read. */
internal class StickersHere(context: Context) {
    private val bySize = Stickers.files(context).groupByTo(HashMap()) { it.length() }

    /** Whether one of [bytes] may be there, as far as that can be told without reading it. */
    fun mayHave(bytes: Long) = bytes in bySize

    fun same(picture: ByteArray): File? = bySize[picture.size.toLong()]?.find { it.readBytes().contentEquals(picture) }

    operator fun plusAssign(sticker: File) {
        bySize.getOrPut(sticker.length()) { ArrayList() } += sticker
    }
}
