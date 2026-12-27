package com.iannox.kibo

import android.content.Context
import java.io.File
import java.io.IOException

/** What the user made of a picture, kept to make it of others: each a [StickerProject] without a picture. */
internal object StickerTemplates {
    const val MAX = 30
    private const val UNFINISHED = ".unfinished"

    private fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "sticker_templates")

    /** The last ones made first. */
    fun all(context: Context): List<String> =
        folder(context).list().orEmpty().filterNot { it.endsWith(UNFINISHED) }.sortedDescending()

    /** Null if it can not be read any more. Not for the main thread. */
    fun read(context: Context, id: String): StickerProject? =
        StickerProject.read(File(folder(context), id)) { StickerText.typeface(context, it) }?.run { StickerProject(design.readable(), clip, caption) }

    /** Not for the main thread. */
    @Synchronized
    fun add(context: Context, template: StickerProject) {
        // Left there if Android closed Kibo meanwhile.
        folder(context).listFiles { file -> file.name.endsWith(UNFINISHED) }?.forEach { it.deleteRecursively() }
        val id = "${System.currentTimeMillis()}"
        val unfinished = File(folder(context), id + UNFINISHED)
        try {
            if (!unfinished.mkdirs()) throw IOException("No folder")
            template.write(unfinished)
            if (!unfinished.renameTo(File(folder(context), id))) throw IOException("Not kept")
        } finally {
            unfinished.deleteRecursively()
        }
    }

    /** Not for the main thread. */
    fun delete(context: Context, id: String) = File(folder(context), id).deleteRecursively()
}
