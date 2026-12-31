package com.iannox.kibo.stickers.whatsapp

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import com.iannox.kibo.stickers.StickerSounds
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.ui.orNull
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/** Stickers the user put together for WhatsApp, as they were then. */
internal data class WhatsAppPack(
    val id: String,
    val name: String,
    /** WhatsApp reads it again once this is another. */
    val version: Int,
    val moves: Boolean,
    /** The one of the [folders][com.iannox.kibo.stickers.StickerFolder] it was made of, or none. */
    val folder: Int,
    val items: List<Item>
) {
    /** One made of the [sticker] with this name, whose sound was of [soundAt], 0 for none. */
    data class Item(val sticker: String, val emoji: String, val soundAt: Long, val hasSound: Boolean) {
        private val stem get() = sticker.substringBefore('.')
        val picture get() = "$stem.webp"
        val sound get() = "$stem.m4a"
    }

    fun write(): String = JSONObject().put("name", name).put("version", version).put("moves", moves).put("folder", folder)
        .put("items", JSONArray(items.map {
            JSONObject().put("sticker", it.sticker).put("emoji", it.emoji).put("soundAt", it.soundAt).put("hasSound", it.hasSound)
        })).toString()

    companion object {
        /** What [write] made; null for what does not make sense. */
        fun read(id: String, written: String): WhatsAppPack? = orNull {
            val json = JSONObject(written)
            val items = json.getJSONArray("items")
            WhatsAppPack(id, json.getString("name"), json.getInt("version"), json.getBoolean("moves"), json.getInt("folder"), List(items.length()) { i ->
                items.getJSONObject(i).run { Item(getString("sticker"), getString("emoji"), getLong("soundAt"), getBoolean("hasSound")) }
            })
        }
    }
}

/**
 * The [packs][WhatsAppPack] with all their files, which WhatsApp reads from Kibo for as long as it has them. They stay as
 * they are whatever happens to the stickers they were made of.
 */
internal object WhatsAppPacks {
    /** What WhatsApp allows. */
    val SIZES = 3..30
    const val MOST = 10
    const val MAX_NAME = 128

    const val TRAY = "tray.png"
    private const val PACK = "pack.json"
    private const val UNFINISHED = ".new"

    /** The usual WhatsApp and the one for shops. */
    val APPS = listOf("com.whatsapp", "com.whatsapp.w4b")

    private fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "whatsapp_packs")
    private fun place(context: Context, id: String) = File(folder(context), id)

    /** A file of a pack; null for what is not in one. */
    fun file(context: Context, id: String, name: String): File? {
        val pack = find(context, id) ?: return null
        val isOfIt = name == TRAY || pack.items.any { name == it.picture || it.hasSound && name == it.sound }
        return File(place(context, pack.id), name).takeIf { isOfIt && it.exists() }
    }

    /** In the order they were made. */
    fun all(context: Context): List<WhatsAppPack> =
        folder(context).list().orEmpty().filterNot { it.endsWith(UNFINISHED) }.sorted().mapNotNull { read(context, it) }

    fun find(context: Context, id: String): WhatsAppPack? = all(context).find { it.id == id }

    private fun read(context: Context, id: String) = File(place(context, id), PACK).takeIf(File::exists)?.let { WhatsAppPack.read(id, it.readText()) }

    /** The one made of [folder], which has the [stickers]: without any of them, its number is of another one now. */
    fun of(context: Context, folder: Int, stickers: Collection<String>): WhatsAppPack? =
        all(context).find { pack -> pack.folder == folder && pack.items.any { it.sticker in stickers } }

    /**
     * Makes a pack of the [stickers], in place of [old] if there is one, with an [emoji] each: WhatsApp wants it. Those that
     * can not be read are left out; null if too few remain, or it is not [isWanted] any more. Not for the main thread.
     */
    @Synchronized
    fun make(
        context: Context, old: WhatsAppPack?, name: String, folder: Int, stickers: List<String>, emoji: String, withSounds: Boolean,
        isWanted: () -> Boolean = { true }, onProgress: (Float) -> Unit = {}
    ): WhatsAppPack? {
        val id = old?.id ?: "kibo${System.currentTimeMillis()}"
        val place = place(context, id)
        val unfinished = place(context, id + UNFINISHED)
        unfinished.deleteRecursively()
        if (!unfinished.mkdirs()) throw IOException("No folder")
        try {
            val moves = stickers.any(::moves)
            val items = stickers.mapIndexedNotNull { i, sticker ->
                if (!isWanted()) return null
                val before = old?.items?.find { it.sticker == sticker && (moves(sticker) || old.moves == moves) }
                orNull { make(context, sticker, emoji, moves, withSounds, before, place, unfinished) }.also { onProgress((i + 1f) / stickers.size) }
            }
            if (items.size < SIZES.first || !isWanted()) return null
            File(unfinished, TRAY).writeBytes(WhatsAppFiles.tray(Stickers.file(context, items.first().sticker)))
            val pack = WhatsAppPack(id, name.trim().take(MAX_NAME), (old?.version ?: 0) + 1, moves, folder, items)
            File(unfinished, PACK).writeText(pack.write())
            // Aside until the new one is there: WhatsApp would lose it.
            val before = place(context, "$id.old$UNFINISHED")
            before.deleteRecursively()
            place.renameTo(before)
            if (!unfinished.renameTo(place)) {
                before.renameTo(place)
                throw IOException("Not kept")
            }
            before.deleteRecursively()
            offer(context)
            return pack
        } finally {
            unfinished.deleteRecursively()
        }
    }

    /** As it was [before], if nothing about it changed: a sticker is never written again, its sound may be. */
    private fun make(
        context: Context, sticker: String, emoji: String, amongMoving: Boolean, withSounds: Boolean, before: WhatsAppPack.Item?, oldPlace: File, place: File
    ): WhatsAppPack.Item {
        val file = Stickers.file(context, sticker)
        val video = StickerSounds.of(file)
        val soundAt = if (withSounds) video.lastModified() else 0
        val item = WhatsAppPack.Item(sticker, emoji, soundAt, hasSound = soundAt != 0L)
        val kept = before?.takeIf { it.soundAt == soundAt }
        if (kept != null) {
            File(oldPlace, kept.picture).copyTo(File(place, kept.picture))
            if (kept.hasSound) File(oldPlace, kept.sound).copyTo(File(place, kept.sound))
            return item.copy(hasSound = kept.hasSound)
        }
        File(place, item.picture).writeBytes(WhatsAppFiles.picture(context, file, amongMoving, item.hasSound))
        // Without its sound it is a sticker all the same.
        val hasSound = item.hasSound && orNull { WhatsAppFiles.writeSound(context, video, File(place, item.sound)) } == true
        return item.copy(hasSound = hasSound)
    }

    fun moves(sticker: String) = sticker.endsWith(Stickers.MOVING_GIF) || sticker.endsWith(Stickers.ANIMATED)

    /** Waits for one being made: not for the main thread. */
    @Synchronized
    fun delete(context: Context, id: String) {
        place(context, id).deleteRecursively()
        offer(context)
    }

    /** The other apps see that there is something to ask Kibo for only while there is. */
    private fun offer(context: Context) {
        val state = if (all(context).isEmpty()) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        context.packageManager.setComponentEnabledSetting(ComponentName(context, WhatsAppPackProvider::class.java), state, PackageManager.DONT_KILL_APP)
    }

    fun installed(context: Context): List<String> = APPS.filter { app ->
        try {
            context.packageManager.getApplicationInfo(app, 0).enabled
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    /** Whether the user has it in a WhatsApp, as that tells. Not for the main thread. */
    fun isAdded(context: Context, pack: WhatsAppPack): Boolean = installed(context).any { app ->
        val asked = Uri.parse("content://$app.provider.sticker_whitelist_check/is_whitelisted").buildUpon()
            .appendQueryParameter("authority", WhatsAppPackProvider.authority(context)).appendQueryParameter("identifier", pack.id).build()
        orNull {
            context.contentResolver.query(asked, null, null, null, null)?.use { it.moveToFirst() && it.getInt(it.getColumnIndexOrThrow("result")) == 1 }
        } == true
    }
}
