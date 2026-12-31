package com.iannox.kibo.stickers

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.stickers.design.StickerText
import com.iannox.kibo.ui.orNull
import java.io.File
import java.io.IOException
import org.json.JSONObject

/**
 * Stickers left halfway, each in a folder with all that goes on with it: the right to read its picture ends with the
 * screen it was being made on. They never leave the phone.
 */
internal object StickerDrafts {
    private const val FILE = "draft.json"
    private const val FACE = "face"
    private const val SOUND = "sound.m4a"
    private const val UNFINISHED = ".unfinished"

    /** One that goes on: what to make it of, and the choices that are not in its [project]. */
    class Draft(
        val project: StickerProject,
        val folder: Int,
        val words: String,
        /** The user's sticker it changes, if any, and whether it takes its place. */
        val edited: String?,
        val replaces: Boolean,
        /** The one added to it. */
        val sound: StickerProjects.Sound? = null,
        val isSilent: Boolean = false,
        /** Of what it sounds like by itself. */
        val tune: SoundTune = SoundTune()
    )

    fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "sticker_drafts")

    fun newId() = "${System.currentTimeMillis()}"

    /** The last one left first. */
    fun all(context: Context): List<String> =
        folder(context).listFiles { draft -> !draft.name.endsWith(UNFINISHED) }.orEmpty().sortedByDescending(File::lastModified).map(File::getName)

    /** How it looks, inside [folder]; null if it can not be told. */
    fun face(context: Context, id: String): String? =
        File(folder(context), id).list()?.find { it.startsWith(FACE) }?.let { "$id/$it" }

    /** Leaves out those the user has no room for, the first ones left. Not for the main thread. */
    @Synchronized
    fun keep(context: Context, id: String, draft: Draft, picture: Uri, face: Bitmap) {
        val folder = folder(context)
        folder.listFiles { file -> file.name.endsWith(UNFINISHED) }?.forEach(File::deleteRecursively)
        val unfinished = File(folder, id + UNFINISHED)
        val kept = File(folder, id)
        try {
            if (!unfinished.mkdirs()) throw IOException("No folder")
            StickerProjects.copySource(context, picture, movesAs(context, picture), unfinished)
            draft.project.write(unfinished)
            draft.sound?.file?.takeIf(File::exists)?.copyTo(File(unfinished, SOUND))
            // Of another name each time, or the one shown before would be shown again.
            File(unfinished, "$FACE${System.nanoTime()}.webp").writeBytes(Stickers.webp(face))
            val more = JSONObject().put("folder", draft.folder).put("words", draft.words).put("edited", draft.edited)
                .put("replaces", draft.replaces).put("sticker", Stickers.own(context, picture)?.name)
                .put("soundFit", draft.sound?.fit?.write().orEmpty()).put("isSilent", draft.isSilent).put("tune", draft.tune.write())
            File(unfinished, FILE).writeText(more.toString())
            // The picture it goes on with may be the one in there: by now it is in the new one too.
            kept.deleteRecursively()
            if (!unfinished.renameTo(kept)) throw IOException("Not kept")
        } finally {
            unfinished.deleteRecursively()
        }
        all(context).drop(StickerSettings.STICKER_DRAFTS.get(context)).forEach { delete(context, it) }
    }

    private fun movesAs(context: Context, picture: Uri) =
        if (Stickers.seemsMoving(context, picture) && !Stickers.isVideo(context, picture)) Stickers.GIF
        else orNull { Stickers.preview(context, picture, SMALL_PX).movesAs }

    /** With what to make it of; null if it is not all there. */
    fun read(context: Context, id: String): Pair<Draft, Uri>? = orNull {
        // Another app may be asking, by any name.
        if (id !in all(context)) return null
        val folder = File(folder(context), id)
        val more = JSONObject(File(folder, FILE).readText())
        val project = StickerProject.read(folder) { StickerText.typeface(context, it) } ?: return null
        fun sticker(name: String) = more.optString(name).takeIf { it.isNotEmpty() && Stickers.file(context, it).exists() }
        val edited = sticker("edited")
        // Its sound and what is written on it go by the sticker itself, as long as it is there.
        val picture = sticker("sticker")?.let { KiboClipboardProvider.getUriForSticker(context, File(it)) }
            ?: KiboClipboardProvider.getUriForDraft(context, StickerProjects.sourceIn(folder) ?: return null)
        val before = if (more.has("soundFit")) null else edited?.let { StickerProjects.sound(context, it) }?.takeIf { it.isAdded }
        val sound = if (more.has("soundFit")) {
            File(folder, SOUND).takeIf(File::exists)?.let { StickerProjects.Sound(it, isAdded = true, SoundFit.read(more.getString("soundFit"))) }
        } else {
            // One left before Kibo kept it here goes on with that of its sticker.
            before?.takeIf { it.file != null }
        }
        Draft(
            project, more.getInt("folder"), more.getString("words"), edited, more.getBoolean("replaces") && edited != null, sound,
            more.optBoolean("isSilent", before != null && before.file == null), SoundTune.read(more.optString("tune"))
        ) to picture
    }

    fun delete(context: Context, id: String) = File(folder(context), id).deleteRecursively()

    private const val SMALL_PX = 64
}
